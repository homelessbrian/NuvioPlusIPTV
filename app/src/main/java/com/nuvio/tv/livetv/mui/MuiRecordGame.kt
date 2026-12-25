@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.nuvio.tv.livetv.mui

import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Remove
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nuvio.tv.livetv.record.LiveTvNotice
import com.nuvio.tv.livetv.sports.ChannelMatch
import com.nuvio.tv.livetv.sports.SportsEvent
import com.nuvio.tv.livetv.sports.SportsViewModel
import com.nuvio.tv.livetv.sports.recordChoices
import kotlinx.coroutines.delay

private const val MIN_STEP = 15
private const val MIN_LENGTH = 30
private const val MAX_LENGTH = 480

/** "2 h 30 min" for a recording length. */
internal fun muiLengthLabel(minutes: Int): String {
    val h = minutes / 60
    val m = minutes % 60
    return when {
        h == 0 -> "$m min"
        m == 0 -> "$h h"
        else -> "$h h $m min"
    }
}

/**
 * "Record this game": the channels that show it (a radio list, tagged SHOWING IT when the match is sure and MAYBE when
 * it is a guess), a "Record for" stepper, and Record / Cancel. Record uses the same call as the old Record button, so
 * the recording is made exactly as before, only with the channel and the length you picked.
 */
@Composable
internal fun MuiRecordGameDialog(
    vm: SportsViewModel,
    ev: SportsEvent,
    matches: List<ChannelMatch>,
    defaultMinutes: Int,
    onClose: () -> Unit,
    onRecorded: () -> Unit = {},
) {
    // The channel itself, not its place in the list: a better one found meanwhile moves the places.
    var picked by remember { mutableStateOf(matches.firstOrNull()) }
    val list = remember(matches, picked) { recordChoices(matches, picked) }
    val chosen = list.firstOrNull { it.channel.key == picked?.channel?.key } ?: list.firstOrNull()
    var minutes by remember { mutableStateOf(defaultMinutes.coerceIn(MIN_LENGTH, MAX_LENGTH)) }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { muiTakeFocus(first) }
    MuiDialogFrame(title = stringResource(R.string.iptv_calendar_record_this_game), subtitle = ev.title, onClose = onClose, width = 560.dp) {
        MuiText(stringResource(R.string.iptv_sports_record_channel_heading), size = 13, weight = FontWeight.Bold, color = Mui.Dim, modifier = Modifier.padding(bottom = 8.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            list.forEachIndexed { i, m -> key(m.channel.key) {
                val on = m === chosen
                MuiFocusBox(
                    Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), scale = 1f, ring = false,
                    requester = if (i == 0) first else null, fill = Mui.Focus, onClick = { picked = m },
                ) { _ ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Mui.Raised.copy(alpha = 0.6f))
                            .padding(horizontal = 14.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier.size(22.dp).clip(CircleShape).border(2.dp, if (on) Mui.accent else Mui.Dim, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) { if (on) Box(Modifier.size(11.dp).clip(CircleShape).background(Mui.accent)) }
                        Spacer(Modifier.width(14.dp))
                        MuiLogo(m.channel.logo, 40.dp, name = m.channel.name)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            MuiText(m.channel.name, size = 18, weight = FontWeight.Bold)
                            if (m.quality != null) MuiText(m.quality, size = 13, color = Mui.Dim)
                        }
                        val sure = m.sure
                        Box(
                            Modifier.clip(RoundedCornerShape(50))
                                .background(if (sure) Color(0x331FBF6B) else Color(0x33F5B041))
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            MuiText(stringResource(if (sure) R.string.iptv_sports_showing_it else R.string.iptv_sports_maybe_badge), size = 12, weight = FontWeight.Black,
                                color = if (sure) Color(0xFF3DDC84) else Mui.Star)
                        }
                    }
                }
            } }
        }
        Spacer(Modifier.height(18.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            MuiText(stringResource(R.string.iptv_sports_record_for), size = 18, weight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            MuiRoundButton(Icons.Filled.Remove, stringResource(R.string.mui_shorter_recording), size = 44.dp, onClick = { minutes = (minutes - MIN_STEP).coerceAtLeast(MIN_LENGTH) })
            MuiText(muiLengthLabel(minutes), size = 19, weight = FontWeight.Bold, modifier = Modifier.width(120.dp), align = androidx.compose.ui.text.style.TextAlign.Center)
            MuiRoundButton(Icons.Filled.Add, stringResource(R.string.mui_longer_recording), size = 44.dp, onClick = { minutes = (minutes + MIN_STEP).coerceAtMost(MAX_LENGTH) })
        }
        Spacer(Modifier.height(22.dp))
        MuiDialogButtons {
            MuiPill(stringResource(R.string.livetv_backups_record), selected = true, vector = Icons.Filled.FiberManualRecord, onClick = {
                chosen?.let { LiveTvNotice.show(vm.record(ev, it, minutes)) }
                onClose()
                onRecorded()
            })
            MuiPill(stringResource(R.string.action_cancel), selected = false, onClick = onClose)
        }
    }
}
