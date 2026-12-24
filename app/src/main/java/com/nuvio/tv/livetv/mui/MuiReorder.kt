@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.nuvio.tv.livetv.mui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nuvio.tv.R
import kotlinx.coroutines.launch

/** One row of [MuiReorderPanel]. */
internal class ReorderRow(val key: String, val label: String, val hint: String? = null, val logo: String? = null)

/**
 * Reorder channels / Reorder groups: the whole list in a drawer. Hold OK ticks rows, OK picks up the ticked ones
 * (or the highlighted one) and puts them down again, Up / Down carry them along together, Left / Right send them to
 * the top / bottom, Back saves. [onDone] gets the new order, or null when nothing changed.
 */
@Composable
internal fun MuiReorderPanel(
    title: String,
    subtitle: String,
    rows: List<ReorderRow>,
    startKey: String,
    /** Channels show their logo (or initials), groups only their name. */
    logos: Boolean,
    moveOneHint: String,
    onDone: (List<String>?) -> Unit,
) {
    val byKey = remember { rows.associateBy { it.key } }
    val original = remember { byKey.keys.toList() }
    var order by remember { mutableStateOf(original) }
    var ticked by remember { mutableStateOf(emptySet<String>()) }
    /** The rows being carried (they sit together in the list); empty between moves. */
    var inHand by remember { mutableStateOf(emptySet<String>()) }
    var cursor by remember { mutableStateOf(if (startKey in byKey) startKey else original.firstOrNull().orEmpty()) }
    val cursorFocus = remember { FocusRequester() }
    val listState = rememberLazyListState((original.indexOf(cursor) - 3).coerceAtLeast(0))
    val scope = rememberCoroutineScope()

    fun done() = onDone(order.takeIf { it != original })
    BackHandler(onBack = ::done)
    MuiReturnFocusOnClose()
    LaunchedEffect(Unit) { muiTakeFocus(cursorFocus) }

    /** Shows [next] and keeps the highlight on [key], wherever it went. */
    fun show(next: List<String>, key: String) {
        order = next
        cursor = key
        scope.launch {
            runCatching { listState.scrollToItem((next.indexOf(key) - 3).coerceAtLeast(0)) }
            muiTakeFocus(cursorFocus, firstDelayMs = 16L)
        }
    }

    fun press(key: String) {
        if (inHand.isNotEmpty()) {
            inHand = emptySet()
            ticked = emptySet()
            return
        }
        val picked = ticked.ifEmpty { setOf(key) }
        inHand = picked
        // Several rows come together where the highlight is.
        if (picked.size > 1) show(BlockMove.gather(order, picked, key), if (key in picked) key else order.first { it in picked })
    }

    fun hold(key: String) {
        if (inHand.isNotEmpty()) { press(key); return }
        ticked = if (key in ticked) ticked - key else ticked + key
    }

    fun toEnd(top: Boolean) {
        val moving = inHand.ifEmpty { ticked.ifEmpty { setOf(cursor) } }
        val lead = if (cursor in moving) cursor else order.firstOrNull { it in moving } ?: return
        show(BlockMove.toEnd(order, moving, top), lead)
        if (inHand.isEmpty()) ticked = emptySet()
    }

    val keys = Modifier.onPreviewKeyEvent { e ->
        val step = when (e.key) {
            Key.DirectionUp -> -1
            Key.DirectionDown -> 1
            Key.PageUp, Key.ChannelUp -> -8
            Key.PageDown, Key.ChannelDown -> 8
            else -> 0
        }
        val left = e.key == Key.DirectionLeft
        when {
            left || e.key == Key.DirectionRight -> {
                if (e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0) toEnd(top = left)
                true
            }
            step != 0 && inHand.isNotEmpty() -> {
                if (e.type == KeyEventType.KeyDown) {
                    val next = BlockMove.step(order, inHand, step)
                    if (next != order) show(next, cursor)
                }
                true
            }
            else -> false
        }
    }

    MuiScale {
        Box(Modifier.fillMaxSize().background(Mui.Scrim).then(keys).muiOwnsRemote(::done)) {
            Column(
                Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(480.dp)
                    .background(Mui.Panel).padding(horizontal = 22.dp, vertical = 30.dp)
                    .focusProperties { exit = { FocusRequester.Cancel } }
                    .focusGroup()
            ) {
                Column(Modifier.padding(horizontal = 6.dp)) {
                    MuiText(title, size = 22, weight = FontWeight.SemiBold)
                    val count = if (inHand.size > 1) inHand.size else ticked.size
                    MuiText(
                        if (count > 0) subtitle + "  ·  " + stringResource(R.string.iptv_guide_selected_count, count) else subtitle,
                        size = 16, color = Mui.Dim, modifier = Modifier.padding(top = 2.dp),
                    )
                    Spacer(Modifier.height(10.dp))
                    // Always four lines, so the list never jumps when they change.
                    val hints = when {
                        inHand.isNotEmpty() -> listOf(
                            if (inHand.size > 1) stringResource(R.string.mui_reorder_move_several) else moveOneHint,
                            stringResource(R.string.iptv_guide_hint_left_right_ends),
                            stringResource(R.string.iptv_guide_hint_ok_put_down),
                        )
                        ticked.isNotEmpty() -> listOf(
                            stringResource(R.string.mui_reorder_pick_up_several),
                            stringResource(R.string.iptv_guide_hint_hold_ok_select),
                            stringResource(R.string.iptv_guide_hint_move_ends),
                        )
                        else -> listOf(
                            stringResource(R.string.iptv_guide_hint_ok_pick_up),
                            stringResource(R.string.iptv_guide_hint_hold_ok_select_several),
                            stringResource(R.string.iptv_guide_hint_left_right_send_ends),
                        )
                    } + stringResource(R.string.iptv_guide_hint_back_save)
                    hints.forEach { MuiText(it, size = 14, color = Mui.Dim) }
                }
                Spacer(Modifier.height(16.dp))
                LazyColumn(Modifier.weight(1f), state = listState, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(order, key = { it }) { key ->
                        val row = byKey.getValue(key)
                        val carried = key in inHand
                        val picked = carried || key in ticked
                        val shape = RoundedCornerShape(14.dp)
                        MuiFocusBox(
                            Modifier.fillMaxWidth(), shape = shape, ring = false, scale = 1f, fill = Mui.Raised,
                            requester = if (key == cursor) cursorFocus else null,
                            onFocusChange = { on -> if (on && inHand.isEmpty()) cursor = key },
                            onLong = { hold(key) },
                            onClick = { press(key) },
                        ) { focused ->
                            Row(
                                // Outline = the remote, theme colour = picked.
                                Modifier.fillMaxWidth().clip(shape)
                                    .then(if (picked) Modifier.background(Mui.accent.copy(alpha = 0.28f)) else Modifier)
                                    .then(if (focused) Modifier.border(2.5.dp, Mui.accent, shape) else Modifier)
                                    .height(58.dp).padding(horizontal = 16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (logos) {
                                    MuiLogo(row.logo, 38.dp, name = row.label)
                                    Spacer(Modifier.width(14.dp))
                                }
                                Column(Modifier.weight(1f)) {
                                    MuiText(row.label, size = 18, weight = FontWeight.SemiBold, marquee = focused)
                                    if (row.hint != null) MuiText(row.hint, size = 14, color = Mui.Dim)
                                }
                                if (picked) {
                                    Spacer(Modifier.width(10.dp))
                                    Icon(if (carried) Icons.Filled.SwapVert else Icons.Filled.Check, null, tint = Mui.accent, modifier = Modifier.size(22.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
