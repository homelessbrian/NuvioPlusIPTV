package com.nuvio.tv.livetv.ondemand

import com.nuvio.tv.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.Icon
import com.nuvio.tv.livetv.ui.LiveText
import com.nuvio.tv.ui.theme.NuvioTheme

/** The parts of a group's line, left to right. */
private enum class GroupControl { TOGGLE, SORT, RENAME, UP, DOWN }

/** Where the highlight is: a control on a group's line, or a footer action. */
private sealed interface PanelSpot {
    data class Line(val index: Int, val control: GroupControl) : PanelSpot
    /** Tidy View (only while it's on): a part's switch, or a hidden genre / director (OK brings it back). */
    data class Part(val index: Int) : PanelSpot
    data class Hidden(val index: Int) : PanelSpot
    data object SelectAll : PanelSpot
    data object DeselectAll : PanelSpot
    data object Reset : PanelSpot
    data object Done : PanelSpot
}

/**
 * Manage VOD Groups: show or hide, rename and reorder your provider's groups on the On Demand
 * page. With the remote: Down/Up move to the same control on the next/previous group (to switch
 * many groups off quickly), Left/Right move along a line, Right from the last control goes to
 * Done. Down from the last group reaches Select all / Deselect all, then Reset / Done.
 * With Tidy View on, its own part comes first: a switch for each of its parts, then what you
 * hid (hold OK on a genre or director), where OK shows it again. Changes apply on Done.
 */
@Composable
internal fun ManageVodGroupsPanel(
    groups: List<VodGroupEntry>,
    /** Default Sort Order's name, shown on groups that follow it. */
    defaultSortLabel: String = VodSort.DEFAULT.label,
    /** Tidy View's parts and what's hidden there; null while Tidy View is off (no Tidy View part). */
    tidy: OnDemandViewModel.TidySettings? = null,
    /** Done: groups, and (with [tidy]) Tidy View's parts switched off and hidden genres / directors. */
    onDone: (List<VodGroupEntry>, Set<String>?) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = NuvioTheme.colors
    val edited = remember(groups) { mutableStateListOf<VodGroupEntry>().apply { addAll(groups) } }
    val parts = remember(tidy) { mutableStateListOf<OnDemandViewModel.TidyPart>().apply { addAll(tidy?.parts.orEmpty()) } }
    val hidden = remember(tidy) { mutableStateListOf<OnDemandViewModel.TidyHiddenEntry>().apply { addAll(tidy?.hidden.orEmpty()) } }
    fun tidySet(): Set<String>? = tidy?.let { parts.filter { !it.on }.map { it.id }.toSet() + hidden.map { it.id } }
    val tidyBefore = remember(tidy) { tidySet() }
    var spot by remember { mutableStateOf<PanelSpot>(when {
        tidy != null -> PanelSpot.Part(0)
        groups.isEmpty() -> PanelSpot.SelectAll
        else -> PanelSpot.Line(0, GroupControl.TOGGLE)
    }) }
    // Where each spot sits in the list: Tidy View's title, its parts, "Hidden" and its lines, "Groups", then the groups.
    val hiddenStart = if (tidy != null) 1 + parts.size + 1 else 0
    val groupStart = if (tidy != null) hiddenStart + maxOf(hidden.size, 1) + 1 else 0
    /** The last Tidy View spot (Up from the first group goes there). */
    fun lastTidySpot(): PanelSpot? = when {
        tidy == null -> null
        hidden.isNotEmpty() -> PanelSpot.Hidden(hidden.lastIndex)
        else -> PanelSpot.Part(parts.lastIndex)
    }
    fun firstGroupSpot(): PanelSpot = if (edited.isEmpty()) PanelSpot.SelectAll else PanelSpot.Line(0, GroupControl.TOGGLE)
    var renaming by remember { mutableStateOf<Int?>(null) }
    var sorting by remember { mutableStateOf<Int?>(null) }
    // Back with unsaved changes: ask before throwing them away.
    var confirmLeave by remember { mutableStateOf(false) }
    fun leave() { if (edited.toList() != groups || tidySet() != tidyBefore) confirmLeave = true else onDismiss() }
    fun finish() = onDone(edited.toList(), tidySet())
    val listState = rememberLazyListState()
    val keys = remember { FocusRequester() }

    LaunchedEffect(Unit) { runCatching { keys.requestFocus() } }
    // Keep the highlighted group in view.
    LaunchedEffect(spot) {
        val line = when (val s = spot) {
            is PanelSpot.Line -> groupStart + s.index
            is PanelSpot.Part -> 1 + s.index
            is PanelSpot.Hidden -> hiddenStart + s.index
            else -> return@LaunchedEffect
        }
        val visible = listState.layoutInfo.visibleItemsInfo
        val first = visible.firstOrNull()?.index ?: 0
        val last = visible.lastOrNull()?.index ?: 0
        if (line < first + 1 || line > last - 1) runCatching { listState.animateScrollToItem((line - 3).coerceAtLeast(0)) }
    }

    fun press(target: PanelSpot = spot) {
        spot = target
        // Pointer and remote activation share the same action; the parent consumes remote OK.
        runCatching { keys.requestFocus() }
        when (val s = target) {
            is PanelSpot.Line -> {
                val i = s.index
                val g = edited.getOrNull(i) ?: return
                when (s.control) {
                    GroupControl.TOGGLE -> edited[i] = g.copy(visible = !g.visible)
                    GroupControl.SORT -> sorting = i
                    GroupControl.RENAME -> renaming = i
                    GroupControl.UP -> if (i > 0) {
                        edited.removeAt(i); edited.add(i - 1, g); spot = s.copy(index = i - 1)
                    }
                    GroupControl.DOWN -> if (i < edited.lastIndex) {
                        edited.removeAt(i); edited.add(i + 1, g); spot = s.copy(index = i + 1)
                    }
                }
            }
            is PanelSpot.Part -> parts.getOrNull(s.index)?.let { parts[s.index] = it.copy(on = !it.on) }
            is PanelSpot.Hidden -> if (s.index in hidden.indices) {
                hidden.removeAt(s.index)
                spot = if (hidden.isEmpty()) PanelSpot.Part(parts.lastIndex) else PanelSpot.Hidden(s.index.coerceAtMost(hidden.lastIndex))
            }
            PanelSpot.SelectAll -> edited.indices.forEach { i -> edited[i] = edited[i].copy(visible = true) }
            PanelSpot.DeselectAll -> edited.indices.forEach { i -> edited[i] = edited[i].copy(visible = false) }
            PanelSpot.Reset -> onReset()
            PanelSpot.Done -> finish()
        }
    }

    Dialog(onDismissRequest = { leave() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(modifier = Modifier.fillMaxWidth().fillMaxHeight(), contentAlignment = Alignment.CenterEnd) {
            Column(
                modifier = Modifier
                    .padding(24.dp)
                    .width(500.dp)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(22.dp))
                    .background(com.nuvio.tv.livetv.ui.muiSheetColor("solid"))
                    .padding(20.dp)
                    .focusRequester(keys)
                    .focusable()
                    .onPreviewKeyEvent { e ->
                        if (renaming != null || sorting != null || confirmLeave) return@onPreviewKeyEvent false
                        if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent e.key != Key.Back
                        val s = spot
                        val last = edited.lastIndex
                        when (e.key) {
                            Key.DirectionDown -> {
                                spot = when (s) {
                                    is PanelSpot.Line -> if (s.index < last) s.copy(index = s.index + 1) else PanelSpot.SelectAll
                                    is PanelSpot.Part -> when {
                                        s.index < parts.lastIndex -> s.copy(index = s.index + 1)
                                        hidden.isNotEmpty() -> PanelSpot.Hidden(0)
                                        else -> firstGroupSpot()
                                    }
                                    is PanelSpot.Hidden -> if (s.index < hidden.lastIndex) s.copy(index = s.index + 1) else firstGroupSpot()
                                    PanelSpot.SelectAll -> PanelSpot.Reset
                                    PanelSpot.DeselectAll -> PanelSpot.Done
                                    else -> s
                                }; true
                            }
                            Key.DirectionUp -> {
                                spot = when (s) {
                                    is PanelSpot.Line -> if (s.index > 0) s.copy(index = s.index - 1) else lastTidySpot() ?: s
                                    is PanelSpot.Part -> if (s.index > 0) s.copy(index = s.index - 1) else s
                                    is PanelSpot.Hidden -> if (s.index > 0) s.copy(index = s.index - 1) else PanelSpot.Part(parts.lastIndex)
                                    PanelSpot.Reset -> PanelSpot.SelectAll
                                    PanelSpot.Done -> PanelSpot.DeselectAll
                                    else -> if (last >= 0) PanelSpot.Line(last, GroupControl.TOGGLE) else lastTidySpot() ?: s
                                }; true
                            }
                            Key.DirectionLeft -> {
                                spot = when (s) {
                                    is PanelSpot.Line -> s.copy(control = GroupControl.entries[(s.control.ordinal - 1).coerceAtLeast(0)])
                                    PanelSpot.Done -> PanelSpot.Reset
                                    PanelSpot.DeselectAll -> PanelSpot.SelectAll
                                    else -> s
                                }; true
                            }
                            Key.DirectionRight -> {
                                spot = when (s) {
                                    // Right from the last control on a line: straight to Done.
                                    is PanelSpot.Line -> if (s.control == GroupControl.DOWN) PanelSpot.Done
                                        else s.copy(control = GroupControl.entries[s.control.ordinal + 1])
                                    is PanelSpot.Part, is PanelSpot.Hidden -> PanelSpot.Done
                                    PanelSpot.Reset -> PanelSpot.Done
                                    PanelSpot.SelectAll -> PanelSpot.DeselectAll
                                    else -> s
                                }; true
                            }
                            Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> { if (e.nativeKeyEvent.repeatCount == 0) press(); true }
                            Key.Back -> { leave(); true }
                            else -> false
                        }
                    }
            ) {
                LiveText(stringResource(R.string.iptv_od_manage_groups), size = 22.sp, weight = FontWeight.Bold, color = colors.TextPrimary)
                Spacer(Modifier.height(6.dp))
                LiveText(
                    stringResource(R.string.iptv_od_manage_hint),
                    size = 13.sp, color = colors.TextSecondary
                )
                Spacer(Modifier.height(14.dp))
                LazyColumn(state = listState, modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (tidy != null) {
                        item(key = "tidy_title") { SectionTitle(stringResource(R.string.iptv_od_tidy_view)) }
                        itemsIndexed(parts, key = { _, p -> "part_" + p.id }) { i, p ->
                            val on = spot == PanelSpot.Part(i)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (on) Color.White.copy(alpha = 0.06f) else Color.Transparent)
                                    .clickable { press(PanelSpot.Part(i)) }
                                    .padding(horizontal = 8.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                ToggleSwitch(on = p.on, focused = on, onClick = { press(PanelSpot.Part(i)) })
                                Spacer(Modifier.width(12.dp))
                                LiveText(p.label, size = 15.sp, maxLines = 1, color = if (p.on) colors.TextPrimary else colors.TextSecondary)
                            }
                        }
                        item(key = "tidy_hidden_title") { SectionTitle(stringResource(R.string.iptv_od_tidy_hidden)) }
                        if (hidden.isEmpty()) item(key = "tidy_hidden_none") {
                            LiveText(stringResource(R.string.iptv_od_tidy_hidden_none), size = 13.sp, color = colors.TextTertiary,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                        }
                        itemsIndexed(hidden, key = { _, h -> "hidden_" + h.id }) { i, h ->
                            val on = spot == PanelSpot.Hidden(i)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (on) Color.White.copy(alpha = 0.06f) else Color.Transparent)
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    LiveText(h.name, size = 15.sp, maxLines = 1, color = colors.TextPrimary)
                                    LiveText(stringResource(if (h.director) R.string.iptv_od_directors else R.string.iptv_od_genres), size = 11.sp, color = colors.TextTertiary)
                                }
                                SortChip(label = stringResource(R.string.iptv_od_unhide), custom = false, focused = on, onClick = { press(PanelSpot.Hidden(i)) })
                            }
                        }
                        item(key = "groups_title") { SectionTitle(stringResource(R.string.iptv_od_groups)) }
                    }
                    itemsIndexed(edited, key = { _, g -> g.uid }) { i, g ->
                        val lineSpot = spot as? PanelSpot.Line
                        val onLine = lineSpot?.index == i
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (onLine) Color.White.copy(alpha = 0.06f) else Color.Transparent)
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ToggleSwitch(
                                on = g.visible,
                                focused = onLine && lineSpot?.control == GroupControl.TOGGLE,
                                onClick = { press(PanelSpot.Line(i, GroupControl.TOGGLE)) }
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                LiveText(g.displayName, size = 15.sp, maxLines = 1, color = if (g.visible) colors.TextPrimary else colors.TextSecondary)
                                LiveText(stringResource(if (g.kind == VodKind.SERIES) R.string.iptv_od_series else R.string.iptv_od_movies), size = 11.sp, color = colors.TextTertiary)
                            }
                            SortChip(
                                label = sortLabel(g.sort) ?: stringResource(R.string.iptv_od_default),
                                custom = g.sort != null,
                                focused = onLine && lineSpot?.control == GroupControl.SORT,
                                onClick = { press(PanelSpot.Line(i, GroupControl.SORT)) }
                            )
                            Spacer(Modifier.width(6.dp))
                            IconSquare(Icons.Default.Edit, onLine && lineSpot?.control == GroupControl.RENAME, onClick = { press(PanelSpot.Line(i, GroupControl.RENAME)) })
                            Spacer(Modifier.width(6.dp))
                            IconSquare(Icons.Default.KeyboardArrowUp, onLine && lineSpot?.control == GroupControl.UP, enabled = i > 0, onClick = { press(PanelSpot.Line(i, GroupControl.UP)) })
                            Spacer(Modifier.width(6.dp))
                            IconSquare(Icons.Default.KeyboardArrowDown, onLine && lineSpot?.control == GroupControl.DOWN, enabled = i < edited.lastIndex, onClick = { press(PanelSpot.Line(i, GroupControl.DOWN)) })
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    PanelButton(stringResource(R.string.iptv_od_select_all), primary = false, focused = spot == PanelSpot.SelectAll, onClick = { press(PanelSpot.SelectAll) }, modifier = Modifier.weight(1f))
                    PanelButton(stringResource(R.string.iptv_od_deselect_all), primary = false, focused = spot == PanelSpot.DeselectAll, onClick = { press(PanelSpot.DeselectAll) }, modifier = Modifier.weight(1f))
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    PanelButton(stringResource(R.string.iptv_od_reset_default), primary = false, focused = spot == PanelSpot.Reset, onClick = { press(PanelSpot.Reset) }, modifier = Modifier.weight(1f))
                    PanelButton(stringResource(R.string.iptv_od_done), primary = true, focused = spot == PanelSpot.Done, onClick = { press(PanelSpot.Done) }, modifier = Modifier.weight(1f))
                }
            }
        }
    }

    if (confirmLeave) {
        val saveFocus = remember { FocusRequester() }
        LaunchedEffect(Unit) {
            kotlinx.coroutines.delay(80)
            runCatching { saveFocus.requestFocus() }
        }
        com.nuvio.tv.livetv.ui.ModernGuideTheme { com.nuvio.tv.ui.components.NuvioDialog(
            onDismiss = { confirmLeave = false; runCatching { keys.requestFocus() } },
            title = stringResource(R.string.iptv_od_save_changes),
            subtitle = stringResource(R.string.iptv_od_save_changes_hint),
            width = 520.dp
        ) {
            com.nuvio.tv.ui.screens.settings.SettingsDialogActionRow {
                com.nuvio.tv.ui.screens.settings.SettingsDialogActionButton(
                    text = stringResource(R.string.iptv_od_dont_save),
                    onClick = { confirmLeave = false; onDismiss() }
                )
                Box(Modifier.focusRequester(saveFocus)) {
                    com.nuvio.tv.ui.screens.settings.SettingsDialogActionButton(
                        text = stringResource(R.string.iptv_od_save),
                        onClick = { confirmLeave = false; finish() },
                        primary = true
                    )
                }
            }
        } }
    }

    sorting?.let { i ->
        val g = edited.getOrNull(i)
        if (g == null) { sorting = null } else VodSortPicker(
            title = stringResource(R.string.iptv_od_sort_title, g.displayName),
            current = VodSort.parse(g.sort)?.first,
            useDefaultLabel = stringResource(R.string.iptv_od_sort_default, defaultSortLabel),
            onPick = { picked ->
                edited[i] = g.copy(sort = picked?.let { VodSort.encode(it) })
                sorting = null
                runCatching { keys.requestFocus() }
            },
            onDismiss = { sorting = null; runCatching { keys.requestFocus() } }
        )
    }

    renaming?.let { i ->
        val g = edited.getOrNull(i)
        if (g == null) { renaming = null } else com.nuvio.tv.livetv.ui.TextInputDialog(
            title = stringResource(R.string.iptv_od_rename_group),
            initial = g.displayName,
            hint = g.cleanedDefaultName,
            confirmLabel = stringResource(R.string.iptv_od_save),
            onDismiss = { renaming = null; runCatching { keys.requestFocus() } },
            onConfirm = { name ->
                edited[i] = g.copy(name = name.trim().ifBlank { g.defaultName }, manuallyNamed = name.isNotBlank())
                renaming = null
                runCatching { keys.requestFocus() }
            }
        )
    }
}

/** A heading inside the list (Tidy View, Hidden, Groups). */
@Composable
private fun SectionTitle(text: String) {
    LiveText(
        text.uppercase(), size = 12.sp, weight = FontWeight.SemiBold, color = NuvioTheme.colors.TextSecondary,
        modifier = Modifier.padding(start = 8.dp, top = 8.dp, bottom = 2.dp)
    )
}

@Composable
private fun ToggleSwitch(on: Boolean, focused: Boolean, onClick: () -> Unit) {
    val colors = NuvioTheme.colors
    Box(
        modifier = Modifier
            .width(44.dp)
            .height(24.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .background(if (on) colors.Secondary else Color.White.copy(alpha = 0.18f))
            .border(if (focused) 2.dp else 0.dp, if (focused) colors.FocusRing else Color.Transparent, RoundedCornerShape(12.dp))
            .padding(3.dp),
        contentAlignment = if (on) Alignment.CenterEnd else Alignment.CenterStart
    ) {
        Box(Modifier.size(18.dp).clip(CircleShape).background(Color.White))
    }
}

@Composable
private fun IconSquare(icon: androidx.compose.ui.graphics.vector.ImageVector, focused: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    val colors = NuvioTheme.colors
    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .background(if (focused) com.nuvio.tv.livetv.mui.Mui.Focus else com.nuvio.tv.livetv.mui.Mui.Raised.copy(alpha = 0.7f))
            .border(if (focused) androidx.compose.foundation.BorderStroke(2.dp, com.nuvio.tv.livetv.mui.Mui.accent) else androidx.compose.foundation.BorderStroke(2.dp, Color.Transparent), RoundedCornerShape(8.dp)),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            icon, contentDescription = null,
            tint = if (enabled) colors.TextPrimary else colors.TextTertiary,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun PanelButton(label: String, primary: Boolean, focused: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = NuvioTheme.colors
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier = modifier
            .height(48.dp)
            .clip(shape)
            .clickable(onClick = onClick)
            .background(
                when {
                    primary -> colors.Secondary
                    focused -> com.nuvio.tv.livetv.mui.Mui.Focus
                    else -> Color.White.copy(alpha = 0.06f)
                }
            )
            .border(if (focused) androidx.compose.foundation.BorderStroke(2.dp, com.nuvio.tv.livetv.mui.Mui.accent) else androidx.compose.foundation.BorderStroke(if (primary) 0.dp else 1.dp, Color.White.copy(alpha = 0.15f)), shape),
        contentAlignment = Alignment.Center
    ) {
        LiveText(label, size = 15.sp, weight = FontWeight.SemiBold, color = if (primary) colors.OnSecondary else colors.TextPrimary)
    }
}

/** The group's sort on its line ("A–Z", or "Default" when it follows Default Sort Order). */
@Composable
private fun SortChip(label: String, custom: Boolean, focused: Boolean, onClick: () -> Unit) {
    val colors = NuvioTheme.colors
    Box(
        modifier = Modifier
            .height(34.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .background(
                when {
                    custom -> colors.Secondary
                    focused -> com.nuvio.tv.livetv.mui.Mui.Focus
                    else -> Color.White.copy(alpha = 0.08f)
                }
            )
            .border(if (focused) androidx.compose.foundation.BorderStroke(2.dp, com.nuvio.tv.livetv.mui.Mui.accent) else androidx.compose.foundation.BorderStroke(2.dp, Color.Transparent), RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        LiveText(
            label, size = 12.sp, weight = FontWeight.SemiBold, maxLines = 1,
            color = when {
                custom -> colors.OnSecondary
                focused -> colors.TextPrimary
                else -> colors.TextSecondary
            }
        )
    }
}
