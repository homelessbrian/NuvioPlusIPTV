package com.nuvio.tv.livetv.mui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.VerticalAlignBottom
import androidx.compose.material.icons.filled.VerticalAlignTop
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.LibraryAdd
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.vector.ImageVector
import com.nuvio.tv.R
import com.nuvio.tv.livetv.model.ChannelGroup
import com.nuvio.tv.livetv.model.ChannelSort
import com.nuvio.tv.livetv.model.GroupSorting
import com.nuvio.tv.livetv.record.LiveTvNotice
import com.nuvio.tv.livetv.ui.LiveTvViewModel

private enum class GroupSheet { MENU, RENAME, SORT, COPY, NEW, DELETE, VISIBILITY, FAVORITES, PIN, REORDER }

/**
 * Category options (long press OK on a category): the things a channel's options offer that fit a whole
 * category too (favorite, rename, hide, lock), plus its order, sorting, copying, visibility and groups.
 * Each line has its own vector icon.
 */
@Composable
internal fun MuiCategoryOptions(vm: LiveTvViewModel, group: ChannelGroup, onClose: () -> Unit) {
    var sheet by remember { mutableStateOf(GroupSheet.MENU) }
    val back = { sheet = GroupSheet.MENU }
    val ui by vm.uiState.collectAsState()
    val settings by vm.settings.collectAsState()
    val custom = group.id.startsWith(ChannelGroup.CUSTOM_PREFIX)
    when (sheet) {
        GroupSheet.RENAME -> MuiTextPrompt(
            title = stringResource(R.string.mui_rename_category),
            initial = group.title,
            hint = stringResource(R.string.mui_empty_puts_the_original_name_back),
            onDone = { vm.renameGroup(group.id, it.trim().ifBlank { null }); onClose() },
            onClose = back,
        )
        GroupSheet.NEW -> MuiNameDialog(
            title = stringResource(R.string.mui7_new_group),
            initial = "",
            hint = stringResource(R.string.mui7_new_group_name),
            confirmLabel = stringResource(R.string.profile_create_btn),
            onDone = { name -> if (name.isNotBlank()) vm.createGroupWith(name.trim(), null); onClose() },
            onClose = back,
        )
        GroupSheet.PIN -> {
            val removed = stringResource(R.string.mui7_lock_removed)
            var wrongTries by remember { mutableStateOf(0) }
            MuiPinDialog(
                title = stringResource(R.string.iptv_guide_pin_enter_remove_lock), subtitle = group.title, confirmLabel = stringResource(R.string.iptv_guide_remove_lock),
                wrongCount = wrongTries,
                onDone = { pin ->
                    if (vm.checkPin(pin)) { vm.setGroupLocked(group.id, false); LiveTvNotice.show(removed); onClose() }
                    else wrongTries++
                },
                onClose = back,
            )
        }
        GroupSheet.SORT -> {
            val cur = settings.groupSort
            val labels = mapOf(
                "custom" to stringResource(R.string.mui7_sort_custom), "playlist" to stringResource(R.string.mui7_sort_playlist),
                "name" to stringResource(R.string.mui7_sort_name), "name_desc" to stringResource(R.string.mui7_sort_name_desc),
                "size" to stringResource(R.string.mui7_sort_size), "size_asc" to stringResource(R.string.mui7_sort_size_asc),
                "region" to stringResource(R.string.mui7_sort_region), "type" to stringResource(R.string.mui7_sort_type),
            )
            val inUse = stringResource(R.string.mui7_sort_current)
            val manual = stringResource(R.string.mui7_sort_manual_hint)
            val channelLabels = listOf(
                ChannelSort.PLAYLIST to stringResource(R.string.mui7_sort_ch_playlist),
                ChannelSort.NUMBER to stringResource(R.string.mui7_sort_ch_number),
                ChannelSort.NAME to stringResource(R.string.mui7_sort_ch_name),
            )
            MuiMenu(
                title = stringResource(R.string.mui7_cat_sort_title), subtitle = group.title, onClose = back,
                focusIndex = 1 + GroupSorting.MODES.indexOf(cur).coerceAtLeast(0),
                items = buildList {
                    add(MuiItem(stringResource(R.string.mui7_cat_sort_title), header = true))
                    GroupSorting.MODES.forEach { m ->
                        add(MuiItem(labels[m] ?: m, hint = if (m == cur) inUse else if (m == "custom") manual else null,
                            selected = m == cur, icon = if (m == cur) Icons.Filled.Check else Icons.Filled.Sort) {
                            vm.updateSettings { it.copy(groupSort = m) }; onClose()
                        })
                    }
                    add(MuiItem(stringResource(R.string.mui7_sort_channels), header = true))
                    channelLabels.forEach { (m, label) ->
                        add(MuiItem(label, hint = if (m == settings.channelSort) inUse else null, selected = m == settings.channelSort,
                            icon = if (m == settings.channelSort) Icons.Filled.Check else Icons.Filled.Sort) {
                            vm.updateSettings { it.copy(channelSort = m) }; onClose()
                        })
                    }
                },
            )
        }
        GroupSheet.COPY -> {
            val channels = remember(group.id) { vm.channelsInGroup(group.id) }
            val targets = remember(group.id) { vm.bulkCopyTargets().filter { it.id != group.id } }
            val none = stringResource(R.string.mui7_copied_none)
            val copied = stringResource(R.string.mui7_copied_n)
            MuiMenu(
                title = stringResource(R.string.mui7_copy_to_group), subtitle = group.title, onClose = back,
                items = targets.map { t ->
                    MuiItem(t.title, hint = "${t.count}", icon = Icons.Filled.ContentCopy) {
                        val n = vm.copyChannelsToGroup(t.id, channels)
                        LiveTvNotice.show(if (n == 0) none else String.format(copied, n, t.title))
                        onClose()
                    }
                },
            )
        }
        GroupSheet.DELETE -> MuiConfirmDialog(
            title = stringResource(R.string.mui7_delete_group),
            message = String.format(stringResource(R.string.mui7_delete_group_q), group.title),
            confirmLabel = stringResource(R.string.mui7_delete),
            onConfirm = { vm.deleteGroup(group.id); onClose() },
            onClose = back,
        )
        GroupSheet.VISIBILITY -> MuiGroupVisibility(vm, onBack = back, onDone = onClose)
        GroupSheet.FAVORITES -> {
            val all = remember(group.id) { vm.channelsInGroup(group.id) }
            val favs = vm.userState.value.favorites
            MuiChecklist(
                title = stringResource(R.string.mui7_pick_favs), subtitle = group.title,
                rows = all.map { it.key to "${it.number}  ${it.name}" },
                checked0 = all.map { it.key }.filter { it in favs }.toSet(),
                onLabel = stringResource(R.string.mui7_favorite), offLabel = stringResource(R.string.mui7_not_favorite),
                onIcon = Icons.Filled.Star, offIcon = Icons.Filled.StarBorder,
                onSave = { chosen -> vm.saveFavorites(all, chosen) },
                onClose = onClose, onBack = back,
            )
        }
        GroupSheet.REORDER -> {
            // Only this playlist's groups while the list has playlist headings, as with Move up / down.
            val peers = remember { CategoryOrder(ui.groups, settings.groupPlaylistHeadings, group.id).peers }
            val titles = remember { ui.groups.associateBy { it.id } }
            MuiReorderPanel(
                title = stringResource(R.string.iptv_guide_reorder_groups), subtitle = group.title,
                rows = peers.map { id -> ReorderRow(id, titles[id]?.title ?: id) },
                startKey = group.id, logos = false,
                moveOneHint = stringResource(R.string.iptv_guide_hint_up_down_move_group),
                onDone = { ids ->
                    if (ids != null) vm.saveGroupOrder(CategoryOrder(ui.groups, settings.groupPlaylistHeadings, group.id).arrange(ids))
                    onClose()
                },
            )
        }
        GroupSheet.MENU -> {
            val fav = vm.isGroupFavorite(group.id)
            val order = remember(ui.groups, settings.groupPlaylistHeadings, group.id) {
                CategoryOrder(ui.groups, settings.groupPlaylistHeadings, group.id)
            }
            val orderable = order.peers
            val at = order.index
            val canMove = !group.special && at >= 0
            val first = stringResource(R.string.mui7_already_first)
            val last = stringResource(R.string.mui7_already_last)
            val pos = if (at >= 0) String.format(stringResource(R.string.mui7_position_of), at + 1, orderable.size) else null
            val recentCleared = stringResource(R.string.iptv_guide_recent_cleared)
            MuiMenu(
                title = group.title,
                subtitle = stringResource(R.string.mui_category_options),
                onClose = onClose,
                items = buildList {
                    if (group.id == ChannelGroup.RECENT) {
                        add(MuiItem(stringResource(R.string.iptv_guide_clear_recent), icon = Icons.Filled.DeleteSweep) {
                            vm.clearRecent(); LiveTvNotice.show(recentCleared); onClose()
                        })
                    }
                    if (!group.special) {
                        add(MuiItem(stringResource(if (fav) R.string.iptv_guide_remove_favorite_group else R.string.iptv_guide_add_favorite_group), icon = Icons.Filled.Star) { vm.setGroupFavorite(group.id, !fav); onClose() })
                    }
                    if (group.id != ChannelGroup.FAVORITES && group.id != ChannelGroup.RECENT && group.id != ChannelGroup.SEARCH) {
                        add(MuiItem(stringResource(R.string.mui7_pick_favs), hint = stringResource(R.string.mui7_pick_favs_hint), icon = Icons.Filled.StarBorder) { sheet = GroupSheet.FAVORITES })
                    }
                    if (!group.special) add(MuiItem(stringResource(R.string.mui_rename_category), icon = Icons.Filled.Edit) { sheet = GroupSheet.RENAME })
                    // Move up / down: the stay-open pair, so you can keep pressing OK to carry the category further.
                    if (canMove) {
                        add(MuiItem(stringResource(R.string.mui7_cat_move_up), hint = if (at > 0) pos else first, icon = Icons.Filled.ArrowUpward) { if (at > 0) vm.saveGroupOrder(order.moveTo(at - 1)) })
                        add(MuiItem(stringResource(R.string.mui7_cat_move_down), hint = if (at < orderable.lastIndex) pos else last, icon = Icons.Filled.ArrowDownward) { if (at < orderable.lastIndex) vm.saveGroupOrder(order.moveTo(at + 1)) })
                        add(MuiItem(stringResource(R.string.mui_move_to_top), hint = if (at == 0) first else null, icon = Icons.Filled.VerticalAlignTop) {
                            if (at > 0) vm.saveGroupOrder(order.moveTo(0))
                        })
                        add(MuiItem(stringResource(R.string.mui_move_to_bottom), hint = if (at == orderable.lastIndex) last else null, icon = Icons.Filled.VerticalAlignBottom) {
                            if (at < orderable.lastIndex) vm.saveGroupOrder(order.moveTo(orderable.lastIndex))
                        })
                    }
                    if (canMove && orderable.size > 1) {
                        add(MuiItem(stringResource(R.string.iptv_guide_reorder_groups_menu), hint = stringResource(R.string.mui_reorder_several_hint), icon = Icons.Filled.SwapVert) { sheet = GroupSheet.REORDER })
                    }
                    add(MuiItem(stringResource(R.string.mui7_cat_sort), hint = labelOfSort(settings.groupSort), icon = Icons.Filled.Sort) { sheet = GroupSheet.SORT })
                    if (group.id != ChannelGroup.SEARCH && group.id != ChannelGroup.RECENT) {
                        add(MuiItem(stringResource(R.string.mui7_copy_to_group), hint = stringResource(R.string.mui7_copy_to_group_hint), icon = Icons.Filled.ContentCopy) { sheet = GroupSheet.COPY })
                    }
                    add(MuiItem(stringResource(R.string.mui7_new_group), icon = Icons.Filled.LibraryAdd) { sheet = GroupSheet.NEW })
                    add(MuiItem(stringResource(R.string.mui7_manage_visibility), hint = stringResource(R.string.mui7_manage_visibility_hint), icon = Icons.Filled.Visibility) { sheet = GroupSheet.VISIBILITY })
                    // Same setting as classic Settings: one row per station, the copies folded into it.
                    add(MuiItem(stringResource(R.string.mui7_group_dupes), hint = stringResource(if (settings.groupDuplicateChannels) R.string.mui7_on else R.string.mui7_off),
                        selected = settings.groupDuplicateChannels, icon = Icons.Filled.Layers) {
                        vm.updateSettings { it.copy(groupDuplicateChannels = !it.groupDuplicateChannels) }
                    })
                    if (!group.special && vm.parentalEnabled()) {
                        val locked = vm.isGroupLockSet(group.id)
                        if (locked) add(MuiItem(stringResource(R.string.mui7_remove_lock), icon = Icons.Filled.LockOpen) { sheet = GroupSheet.PIN })
                        else add(MuiItem(stringResource(R.string.iptv_guide_lock_with_pin), icon = Icons.Filled.Lock) { vm.setGroupLocked(group.id, true); onClose() })
                    }
                    add(MuiItem(stringResource(R.string.mui_hide_category), danger = true, icon = Icons.Filled.VisibilityOff) { vm.hideGroup(group.id); onClose() })
                    if (custom) add(MuiItem(stringResource(R.string.mui7_delete_group), danger = true, icon = Icons.Filled.Delete) { sheet = GroupSheet.DELETE })
                },
            )
        }
    }
}

/** Which groups show (the group menu's Manage visibility and the ⚙ menu's Manage groups). */
@Composable
internal fun MuiGroupVisibility(vm: LiveTvViewModel, onBack: () -> Unit, onDone: () -> Unit) {
    val all = remember { vm.groupsWithHidden() }
    val hiddenNow = vm.userState.value.hiddenGroups
    MuiChecklist(
        title = stringResource(R.string.mui7_manage_visibility), subtitle = stringResource(R.string.mui7_manage_visibility_hint),
        rows = all.map { it.id to it.title },
        // "Checked" here means shown.
        checked0 = all.map { it.id }.filter { it !in hiddenNow }.toSet(),
        onLabel = stringResource(R.string.mui7_shown), offLabel = stringResource(R.string.mui7_hidden),
        onIcon = Icons.Filled.Visibility, offIcon = Icons.Filled.VisibilityOff,
        onSave = { shown -> vm.applyGroupVisibility(all, all.map { it.id }.filter { it !in shown }.toSet()) },
        onClose = onDone, onBack = onBack,
    )
}

@Composable
private fun labelOfSort(mode: String): String = when (mode) {
    "custom" -> stringResource(R.string.mui7_sort_custom)
    "playlist" -> stringResource(R.string.mui7_sort_playlist)
    "name" -> stringResource(R.string.mui7_sort_name)
    "name_desc" -> stringResource(R.string.mui7_sort_name_desc)
    "size" -> stringResource(R.string.mui7_sort_size)
    "size_asc" -> stringResource(R.string.mui7_sort_size_asc)
    "region" -> stringResource(R.string.mui7_sort_region)
    "type" -> stringResource(R.string.mui7_sort_type)
    else -> mode
}

/**
 * A list of things to switch on or off, saved together with "Save" (Back goes back without saving).
 * Used for which categories show and for picking favorites.
 */
@Composable
internal fun MuiChecklist(
    title: String,
    subtitle: String?,
    rows: List<Pair<String, String>>,
    checked0: Set<String>,
    onLabel: String,
    offLabel: String,
    onIcon: ImageVector,
    offIcon: ImageVector,
    onSave: (Set<String>) -> Unit,
    onClose: () -> Unit,
    onBack: () -> Unit,
) {
    var checked by remember { mutableStateOf(checked0) }
    // As in the classic lists: Left = none, Right = all, Back keeps what you changed.
    MuiMenu(
        title = title, subtitle = subtitle, wide = true,
        onClose = { if (checked != checked0) onSave(checked); onBack() },
        onLeft = { checked = emptySet() },
        onRight = { checked = rows.map { it.first }.toSet() },
        header = { MuiText(stringResource(R.string.mui_checklist_keys), size = 14, color = Mui.Dim, modifier = Modifier.padding(start = 6.dp, bottom = 8.dp)) },
        items = buildList {
            add(MuiItem(stringResource(R.string.mui7_save), icon = Icons.Filled.Check) { onSave(checked); onClose() })
            rows.forEach { (key, label) ->
                val on = key in checked
                add(MuiItem(label, hint = if (on) onLabel else offLabel, selected = on, icon = if (on) onIcon else offIcon) {
                    checked = if (on) checked - key else checked + key
                })
            }
        },
    )
}
