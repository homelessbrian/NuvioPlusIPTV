@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.nuvio.tv.livetv.mui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.record.LiveTvNotice
import com.nuvio.tv.livetv.record.RepeatRule
import com.nuvio.tv.livetv.ui.LiveTvViewModel
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay

private val REPEAT_NAMES = listOf("Never", "Every day", "Weekdays", "Weekends", "Custom")
/** Calendar day numbers (Sunday = 1) in the order they are shown, Monday first. */
private val WEEK = listOf(2, 3, 4, 5, 6, 7, 1)

/** One setting: its name on the left; the value between two arrows on the right. Left / Right change it, OK steps forward. */
@Composable
private fun StepRow(label: String, value: String, requester: FocusRequester? = null, onStep: (Int) -> Unit) {
    MuiFocusBox(
        Modifier.fillMaxWidth().onKeyEvent { e ->
            if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
            when (e.key) {
                Key.DirectionLeft -> { onStep(-1); true }
                Key.DirectionRight -> { onStep(1); true }
                else -> false
            }
        },
        shape = RoundedCornerShape(14.dp), scale = 1f, ring = false, requester = requester, fill = Mui.Focus,
        onClick = { onStep(1) },
    ) { _ ->
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Mui.Raised.copy(alpha = 0.6f)).padding(horizontal = 18.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MuiText(label, size = 17, color = Mui.Dim, weight = FontWeight.SemiBold, modifier = Modifier.width(150.dp))
            Icon(Icons.Filled.ChevronLeft, null, tint = Mui.Dim)
            MuiText(value, size = 19, weight = FontWeight.Bold, modifier = Modifier.weight(1f), align = TextAlign.Center)
            Icon(Icons.Filled.ChevronRight, null, tint = Mui.Dim)
        }
    }
}

/**
 * "Schedule a recording": record [channel] at a time you choose, once or on repeat. It makes the recording with the
 * same call the classic dialog uses (`scheduler.addManual`), so repeats, Start Early / Keep Recording After and the
 * Recordings list all behave as before.
 */
@Composable
internal fun MuiScheduleRecording(vm: LiveTvViewModel, channel: LiveChannel, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val use24h = remember { android.text.format.DateFormat.is24HourFormat(ctx) }
    val now = remember { System.currentTimeMillis() }
    val startCal = remember {
        Calendar.getInstance().apply {
            timeInMillis = now
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            add(Calendar.MINUTE, 15 - get(Calendar.MINUTE) % 15)
        }
    }
    var dayOffset by remember { mutableIntStateOf(0) }
    var minuteOfDay by remember { mutableIntStateOf(startCal.get(Calendar.HOUR_OF_DAY) * 60 + startCal.get(Calendar.MINUTE)) }
    LaunchedEffect(Unit) {
        // The next quarter hour can already be after midnight.
        val today = Calendar.getInstance().apply { timeInMillis = now }
        if (startCal.get(Calendar.DAY_OF_YEAR) != today.get(Calendar.DAY_OF_YEAR)) dayOffset = 1
    }
    var lengthMin by remember { mutableIntStateOf(120) }
    var repeat by remember { mutableIntStateOf(0) }
    var customDays by remember { mutableStateOf(setOf<Int>()) }
    var customName by remember { mutableStateOf<String?>(null) }
    var naming by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }

    fun repeatDays(): Set<Int> = when (REPEAT_NAMES[repeat]) {
        "Every day" -> (1..7).toSet()
        "Weekdays" -> setOf(2, 3, 4, 5, 6)
        "Weekends" -> setOf(1, 7)
        "Custom" -> customDays
        else -> emptySet()
    }
    fun startMs(): Long = Calendar.getInstance().apply {
        timeInMillis = now
        add(Calendar.DAY_OF_YEAR, dayOffset)
        set(Calendar.HOUR_OF_DAY, minuteOfDay / 60); set(Calendar.MINUTE, minuteOfDay % 60)
        set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis
    fun nextAiring(days: Set<Int>): Long {
        for (ahead in 0..7) {
            val c = Calendar.getInstance().apply {
                timeInMillis = now
                add(Calendar.DAY_OF_YEAR, ahead)
                set(Calendar.HOUR_OF_DAY, minuteOfDay / 60); set(Calendar.MINUTE, minuteOfDay % 60)
                set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            }
            if (c.get(Calendar.DAY_OF_WEEK) in days && c.timeInMillis > now) return c.timeInMillis
        }
        return now
    }

    val timeFmt = remember(use24h) { SimpleDateFormat(if (use24h) "HH:mm" else "h:mm a", Locale.getDefault()) }
    val dayFmt = remember { SimpleDateFormat("EEE d MMM", Locale.getDefault()) }
    val shortDays = remember { java.text.DateFormatSymbols.getInstance().shortWeekdays }
    val defaultName = "${channel.name} — " + (if (repeat == 0) SimpleDateFormat("EEE", Locale.getDefault()).format(Date(startMs())) + " " else "") +
        timeFmt.format(Date(startMs()))
    val name = customName?.takeIf { it.isNotBlank() } ?: defaultName

    if (naming) {
        MuiNameDialog(
            title = "Recording name", initial = name, confirmLabel = "OK",
            onDone = { customName = it.trim().ifBlank { null }; naming = false },
            onClose = { naming = false },
        )
        return
    }

    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(60); runCatching { first.requestFocus() } }
    MuiDialogFrame(title = "Schedule a recording", subtitle = "Left / Right change a value", onClose = onClose, width = 620.dp) {
        Column3(Modifier) {
            StepRow("Channel", channel.name, requester = first) { }
            StepRow("Repeat", if (REPEAT_NAMES[repeat] == "Custom" && customDays.isNotEmpty()) RepeatRule.daysLabel(androidx.compose.ui.platform.LocalContext.current, customDays) else REPEAT_NAMES[repeat]) { d ->
                repeat = (repeat + d + REPEAT_NAMES.size) % REPEAT_NAMES.size; problem = null
            }
            if (REPEAT_NAMES[repeat] == "Custom") {
                Row(Modifier.padding(vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    WEEK.forEach { d ->
                        MuiPill(shortDays[d].take(3), selected = d in customDays, height = 40.dp, onClick = {
                            customDays = if (d in customDays) customDays - d else customDays + d; problem = null
                        })
                    }
                }
            }
            if (repeat == 0) {
                StepRow("Day", when (dayOffset) { 0 -> "Today"; 1 -> "Tomorrow"; else -> dayFmt.format(Date(now + dayOffset * 86_400_000L)) }) { d ->
                    dayOffset = (dayOffset + d).coerceIn(0, 30); problem = null
                }
            }
            StepRow("Start time", timeFmt.format(Date(startMs()))) { d ->
                minuteOfDay = ((minuteOfDay + d * 15) % 1440 + 1440) % 1440; problem = null
            }
            StepRow("Length", muiLengthLabel(lengthMin)) { d -> lengthMin = (lengthMin + d * 30).coerceIn(30, 8 * 60) }
            StepRow("Name", name) { naming = true }
        }
        Spacer(Modifier.height(8.dp))
        MuiText(
            "Ends at ${timeFmt.format(Date(startMs() + lengthMin * 60_000L))}. Your Start Early and Keep Recording After times are added." +
                if (repeat != 0) " Records every week on these days until you stop it in Recordings." else "",
            size = 13, color = Mui.Dim, maxLines = 3,
        )
        problem?.let { MuiText(it, size = 14, color = Mui.Live, modifier = Modifier.padding(top = 4.dp), maxLines = 2) }
        Spacer(Modifier.height(16.dp))
        MuiDialogButtons {
            MuiPill("Schedule", selected = true, vector = Icons.Filled.FiberManualRecord, onClick = {
                val days = repeatDays()
                if (repeat != 0) {
                    if (days.isEmpty()) problem = "Pick at least one day to repeat on."
                    else {
                        val start = nextAiring(days)
                        LiveTvNotice.show(vm.scheduler.addManual(channel, name, start, start + lengthMin * 60_000L, days))
                        onClose()
                    }
                } else {
                    val start = startMs()
                    val stop = start + lengthMin * 60_000L
                    if (stop <= System.currentTimeMillis()) problem = "That time has already passed. Pick a later day or time."
                    else {
                        LiveTvNotice.show(vm.scheduler.addManual(channel, name, start, stop, emptySet()))
                        onClose()
                    }
                }
            })
            MuiPill("Cancel", selected = false, onClick = onClose)
        }
    }
}

/** A column of rows with a small gap. */
@Composable
private fun Column3(modifier: Modifier, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    androidx.compose.foundation.layout.Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
}
