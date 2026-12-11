package com.nuvio.tv.livetv.mui

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.nuvio.tv.R
import com.nuvio.tv.livetv.model.Reminder
import kotlinx.coroutines.delay
import java.util.Date

/**
 * The Modern Interface's "Remind me" message, shown a minute before a show starts: what it is,
 * on which channel, a live countdown, and Watch / Dismiss. Back dismisses. A click in the first
 * moments is ignored, so a press meant for whatever was on screen can't tune the channel by accident.
 */
@Composable
internal fun MuiReminderPopup(
    reminder: Reminder,
    logo: String?,
    onWatch: () -> Unit,
    onDismiss: () -> Unit,
) {
    val armedAt = remember { android.os.SystemClock.uptimeMillis() }
    fun armed() = android.os.SystemClock.uptimeMillis() - armedAt > 700
    val first = remember { FocusRequester() }
    LaunchedEffect(reminder) { delay(80); runCatching { first.requestFocus() } }
    // One tick a second on a tiny label; stops by itself when the popup goes away.
    val left by produceState(reminder.startMs - System.currentTimeMillis(), reminder) {
        while (true) { value = reminder.startMs - System.currentTimeMillis(); delay(1000) }
    }
    val ctx = LocalContext.current
    val time = remember(reminder.startMs) { android.text.format.DateFormat.getTimeFormat(ctx).format(Date(reminder.startMs)) }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        MuiScale {
            Box(Modifier.fillMaxSize().muiSideKeysInside(), contentAlignment = Alignment.Center) {
                Column(
                    Modifier.width(560.dp).muiCard(26.dp).padding(28.dp).focusGroup(),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        MuiLogo(logo, 68.dp, name = reminder.channelName)
                        Spacer(Modifier.width(18.dp))
                        Column(Modifier.weight(1f)) {
                            Row(
                                Modifier.clip(RoundedCornerShape(50)).background(Mui.accent.copy(alpha = 0.18f))
                                    .padding(start = 10.dp, end = 14.dp, top = 5.dp, bottom = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Filled.NotificationsActive, null, tint = Mui.accent, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                MuiText(
                                    if (left > 1000) stringResource(R.string.mui7_reminder_soon, countdown(left)) else stringResource(R.string.mui7_reminder_now),
                                    size = 16, weight = FontWeight.SemiBold,
                                )
                            }
                            MuiText(reminder.title, size = 26, weight = FontWeight.Bold, maxLines = 2, modifier = Modifier.padding(top = 8.dp))
                            MuiText("$time · ${reminder.channelName}", size = 17, color = Mui.Dim, modifier = Modifier.padding(top = 2.dp))
                        }
                    }
                    Spacer(Modifier.height(20.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        MuiPill(
                            stringResource(R.string.mui7_reminder_watch), true, requester = first,
                            vector = Icons.Filled.PlayArrow, height = 48.dp,
                            onClick = { if (armed()) onWatch() },
                        )
                        MuiPill(
                            stringResource(R.string.mui7_reminder_dismiss), false, off = Mui.Raised,
                            vector = Icons.Filled.Close, height = 48.dp,
                            onClick = { if (armed()) onDismiss() },
                        )
                    }
                }
            }
        }
    }
}

private fun countdown(ms: Long): String {
    val s = ((ms + 999) / 1000).coerceAtLeast(1)
    return "%d:%02d".format(s / 60, s % 60)
}
