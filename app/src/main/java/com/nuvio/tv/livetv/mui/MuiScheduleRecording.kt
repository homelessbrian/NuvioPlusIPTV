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
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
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
import kotlinx.coroutines.launch
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R

private val REPEAT_NAMES = listOf(
    R.string.iptv_manual_recording_repeat_never,
    R.string.iptv_manual_recording_repeat_every_day,
    R.string.iptv_manual_recording_repeat_weekdays,
    R.string.iptv_manual_recording_repeat_weekends,
    R.string.iptv_manual_recording_repeat_custom,
)
/** Calendar day numbers (Sunday = 1) in the order they are shown, Monday first. */
private val WEEK = listOf(2, 3, 4, 5, 6, 7, 1)

/**
 * One setting: its name on the left; the value between two arrows on the right. Left / Right change it, OK steps forward.
 * Without [steps] there is nothing to step through: no arrows, and only OK does something.
 */
@Composable
private fun StepRow(label: String, value: String, requester: FocusRequester? = null, steps: Boolean = true, onStep: (Int) -> Unit) {
    // Arabic and Hebrew mirror the row, so the keys swap with its arrows.
    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    val back = if (rtl) Key.DirectionRight else Key.DirectionLeft
    val forward = if (rtl) Key.DirectionLeft else Key.DirectionRight
    MuiFocusBox(
        Modifier.fillMaxWidth().onKeyEvent { e ->
            if (!steps || e.type != KeyEventType.KeyDown) return@onKeyEvent false
            when (e.key) {
                back -> { onStep(-1); true }
                forward -> { onStep(1); true }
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
            if (steps) Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, null, tint = Mui.Dim)
            MuiText(value, size = 19, weight = FontWeight.Bold, modifier = Modifier.weight(1f), align = TextAlign.Center)
            if (steps) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = Mui.Dim)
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
    // The app's own 12 / 24-hour setting, as everywhere in Live TV.
    val use24h = remember { vm.settings.value.use24HourClock }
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
    // Keyword Recording (as the classic dialog): a word or phrase in this channel's programme titles.
    var keywording by remember { mutableStateOf(false) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val pickDayError = stringResource(R.string.iptv_manual_recording_pick_day_error)
    val timePassedError = stringResource(R.string.iptv_manual_recording_time_passed_error)

    fun repeatDays(): Set<Int> = when (REPEAT_NAMES[repeat]) {
        R.string.iptv_manual_recording_repeat_every_day -> (1..7).toSet()
        R.string.iptv_manual_recording_repeat_weekdays -> setOf(2, 3, 4, 5, 6)
        R.string.iptv_manual_recording_repeat_weekends -> setOf(1, 7)
        R.string.iptv_manual_recording_repeat_custom -> customDays
        else -> emptySet()
    }
    fun startMs(): Long = recordingStartMs(now, dayOffset, minuteOfDay)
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
    val defaultName = if (repeat == 0) stringResource(R.string.iptv_manual_recording_default_name_day, channel.name, SimpleDateFormat("EEE", Locale.getDefault()).format(Date(startMs())), timeFmt.format(Date(startMs())))
        else stringResource(R.string.iptv_manual_recording_default_name, channel.name, timeFmt.format(Date(startMs())))
    val name = customName?.takeIf { it.isNotBlank() } ?: defaultName

    if (naming) {
        MuiNameDialog(
            title = stringResource(R.string.iptv_manual_recording_name_title), initial = name, confirmLabel = stringResource(R.string.iptv_manual_recording_set),
            onDone = { customName = it.trim().ifBlank { null }; naming = false },
            onClose = { naming = false },
        )
        return
    }
    if (keywording) {
        val added = stringResource(R.string.iptv_keyword_recording_dialog_added)
        val duplicate = stringResource(R.string.iptv_keyword_recording_dialog_duplicate)
        val invalid = stringResource(R.string.iptv_keyword_recording_dialog_invalid)
        val failed = stringResource(R.string.iptv_keyword_recording_dialog_save_failed)
        MuiNameDialog(
            title = stringResource(R.string.iptv_keyword_recording_dialog_title),
            initial = "",
            confirmLabel = stringResource(R.string.action_save),
            hint = stringResource(R.string.iptv_keyword_recording_dialog_description),
            placeholder = stringResource(R.string.iptv_keyword_recording_dialog_hint),
            onDone = { text ->
                val term = text.trim()
                if (term.isEmpty()) LiveTvNotice.show(invalid)
                else scope.launch {
                    val message = try {
                        when (vm.scheduler.addKeyword(channel, term)) {
                            com.nuvio.tv.livetv.record.KeywordRecordingResult.ADDED -> { LiveTvNotice.show(added); keywording = false; onClose(); return@launch }
                            com.nuvio.tv.livetv.record.KeywordRecordingResult.ALREADY_EXISTS -> duplicate
                            com.nuvio.tv.livetv.record.KeywordRecordingResult.INVALID -> invalid
                        }
                    } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { failed }
                    LiveTvNotice.show(message)
                }
            },
            onClose = { keywording = false },
        )
        return
    }

    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { muiTakeFocus(first) }
    MuiDialogFrame(title = stringResource(R.string.iptv_manual_recording_title), subtitle = stringResource(R.string.iptv_manual_recording_hint), onClose = onClose, width = 620.dp) {
        Column3(Modifier) {
            StepRow(stringResource(R.string.iptv_manual_recording_channel), channel.name, requester = first, steps = false) { }
            val custom = REPEAT_NAMES[repeat] == R.string.iptv_manual_recording_repeat_custom
            StepRow(
                stringResource(R.string.iptv_manual_recording_repeat),
                if (custom && customDays.isNotEmpty()) RepeatRule.daysLabel(androidx.compose.ui.platform.LocalContext.current, customDays)
                else if (custom) stringResource(R.string.iptv_manual_recording_pick_days) else stringResource(REPEAT_NAMES[repeat])
            ) { d ->
                repeat = (repeat + d + REPEAT_NAMES.size) % REPEAT_NAMES.size; problem = null
            }
            if (custom) {
                Row(Modifier.padding(vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    WEEK.forEach { d ->
                        MuiPill(shortDays[d].take(3), selected = d in customDays, height = 40.dp, onClick = {
                            customDays = if (d in customDays) customDays - d else customDays + d; problem = null
                        })
                    }
                }
            }
            if (repeat == 0) {
                StepRow(stringResource(R.string.iptv_manual_recording_day), when (dayOffset) {
                    0 -> stringResource(R.string.iptv_manual_recording_today)
                    1 -> stringResource(R.string.iptv_manual_recording_tomorrow)
                    else -> dayFmt.format(Date(startMs()))
                }) { d ->
                    dayOffset = (dayOffset + d).coerceIn(0, 30); problem = null
                }
            }
            StepRow(stringResource(R.string.iptv_manual_recording_start_time), timeFmt.format(Date(startMs()))) { d ->
                minuteOfDay = ((minuteOfDay + d * 15) % 1440 + 1440) % 1440; problem = null
            }
            StepRow(stringResource(R.string.iptv_manual_recording_length), when {
                lengthMin < 60 -> stringResource(R.string.iptv_manual_recording_length_min, lengthMin)
                lengthMin % 60 == 0 -> stringResource(R.string.iptv_manual_recording_length_h, lengthMin / 60)
                else -> stringResource(R.string.iptv_manual_recording_length_h_min, lengthMin / 60, lengthMin % 60)
            }) { d -> lengthMin = (lengthMin + d * 30).coerceIn(30, 8 * 60) }
            StepRow(stringResource(R.string.iptv_manual_recording_name), name, steps = false) { naming = true }
        }
        Spacer(Modifier.height(8.dp))
        MuiText(
            stringResource(
                if (repeat != 0) R.string.iptv_manual_recording_ends_at_weekly else R.string.iptv_manual_recording_ends_at,
                timeFmt.format(Date(startMs() + lengthMin * 60_000L))
            ),
            size = 13, color = Mui.Dim, maxLines = 3,
        )
        problem?.let { MuiText(it, size = 14, color = Mui.Live, modifier = Modifier.padding(top = 4.dp), maxLines = 2) }
        Spacer(Modifier.height(16.dp))
        MuiDialogButtons {
            MuiPill(stringResource(R.string.iptv_manual_recording_schedule), selected = true, vector = Icons.Filled.FiberManualRecord, onClick = {
                val days = repeatDays()
                if (repeat != 0) {
                    if (days.isEmpty()) problem = pickDayError
                    else {
                        val start = nextAiring(days)
                        LiveTvNotice.show(vm.scheduler.addManual(channel, name, start, start + lengthMin * 60_000L, days))
                        onClose()
                    }
                } else {
                    val start = startMs()
                    val stop = start + lengthMin * 60_000L
                    if (stop <= System.currentTimeMillis()) problem = timePassedError
                    else {
                        LiveTvNotice.show(vm.scheduler.addManual(channel, name, start, stop, emptySet()))
                        onClose()
                    }
                }
            })
            MuiPill(stringResource(R.string.iptv_keyword_recording_dialog_title), selected = false, onClick = { keywording = true })
            MuiPill(stringResource(R.string.action_cancel), selected = false, onClick = onClose)
        }
    }
}

/** [minuteOfDay] on the day [dayOffset] days from [now], by the calendar: a day is not 24 hours when the clocks change. */
internal fun recordingStartMs(now: Long, dayOffset: Int, minuteOfDay: Int): Long = Calendar.getInstance().apply {
    timeInMillis = now
    add(Calendar.DAY_OF_YEAR, dayOffset)
    set(Calendar.HOUR_OF_DAY, minuteOfDay / 60); set(Calendar.MINUTE, minuteOfDay % 60)
    set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
}.timeInMillis

/** A column of rows with a small gap. */
@Composable
private fun Column3(modifier: Modifier, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    androidx.compose.foundation.layout.Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
}
