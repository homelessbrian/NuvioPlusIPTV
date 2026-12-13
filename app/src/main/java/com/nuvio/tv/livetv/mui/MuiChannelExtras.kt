package com.nuvio.tv.livetv.mui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import com.nuvio.tv.livetv.model.ChannelGroup
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.record.LiveTvNotice
import com.nuvio.tv.livetv.ui.LiveTvViewModel
import java.text.DateFormat
import java.util.Date

/** Past shows of a channel with an archive: pick one to replay it. */
@Composable
internal fun MuiArchiveSheet(vm: LiveTvViewModel, channel: LiveChannel, onBack: () -> Unit, onPlay: () -> Unit) {
    val now = vm.now.value
    val past = remember(channel.key) {
        vm.programs.value[channel.key].orEmpty().filter { it.stopMs <= now && it.stopMs > now - 7 * 24 * 3_600_000L }.sortedByDescending { it.startMs }.take(60)
    }
    val none = stringResource(R.string.mui7_archive_none)
    val cannot = stringResource(R.string.mui7_cannot_replay)
    val fmt = remember { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT) }
    MuiMenu(
        title = stringResource(R.string.mui7_archive_title), subtitle = channel.name, onClose = onBack, wide = true,
        items = if (past.isEmpty()) listOf(MuiItem(none, header = true)) else past.map { p ->
            MuiItem(p.title, hint = fmt.format(Date(p.startMs)), icon = Icons.Filled.Check.takeIf { false }) {
                if (vm.playCatchup(channel, p)) onPlay() else LiveTvNotice.show(cannot)
            }
        },
    )
}

/** The small chips of the channels being copied (up to three, then "+N"). */
@Composable
private fun CopyChips(channels: List<LiveChannel>) {
    androidx.compose.foundation.layout.Row(
        Modifier.padding(horizontal = 6.dp).padding(bottom = 12.dp),
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
    ) {
        channels.take(3).forEach { c ->
            androidx.compose.foundation.layout.Box(
                Modifier.clip(RoundedCornerShape(50)).background(Mui.Raised).padding(horizontal = 14.dp, vertical = 7.dp)
            ) { MuiText(c.name, size = 14, weight = FontWeight.SemiBold, maxLines = 1) }
        }
        if (channels.size > 3) {
            androidx.compose.foundation.layout.Box(
                Modifier.clip(RoundedCornerShape(50)).background(Mui.Raised).padding(horizontal = 14.dp, vertical = 7.dp)
            ) { MuiText("+${channels.size - 3}", size = 14, weight = FontWeight.SemiBold, color = Mui.Dim) }
        }
    }
}

/** Copy one channel to another group: "+ New group" first, then the groups with their channel counts. */
@Composable
internal fun MuiCopyOne(vm: LiveTvViewModel, channel: LiveChannel, onBack: () -> Unit, onDone: () -> Unit) {
    val targets = remember(channel.key) { vm.copyTargets(channel) }
    var creating by remember { mutableStateOf(false) }
    if (creating) {
        MuiNameDialog(
            title = "New group", initial = "", confirmLabel = "Create",
            hint = "“${channel.name}” will be the first channel in it.",
            onDone = { name -> if (name.isNotBlank()) { vm.createGroupWith(name.trim(), channel); onDone() } else { creating = false } },
            onClose = { creating = false },
        )
        return
    }
    MuiMenu(
        title = "Copy “${channel.name}” to…", subtitle = "Hold OK on a channel · Copy to group…", onClose = onBack,
        items = buildList {
            add(MuiItem("+ New group", icon = Icons.Filled.Add) { creating = true })
            targets.forEach { g -> add(MuiItem(g.title, hint = "${g.count} channels", icon = Icons.Filled.ContentCopy) { vm.copyToGroup(g.id, channel); onDone() }) }
        },
    )
}

/** Copy several channels of the category you are in: pick the group, then tick the channels. */
@Composable
internal fun MuiCopySeveral(vm: LiveTvViewModel, channel: LiveChannel, channels: List<LiveChannel>, onBack: () -> Unit, onDone: () -> Unit) {
    val targets = remember(channel.key) { vm.bulkCopyTargets().filter { it.id != channel.groupId } }
    val chosen = remember { mutableStateOf<ChannelGroup?>(null) }
    var creating by remember { mutableStateOf(false) }
    val none = stringResource(R.string.mui7_copied_none)
    val copied = stringResource(R.string.mui7_copied_n)
    val target = chosen.value
    if (creating) {
        MuiNameDialog(
            title = "New group", initial = "", confirmLabel = "Create",
            onDone = { name -> if (name.isNotBlank()) { vm.createGroupWithChannels(name.trim(), listOf(channel)); onDone() } else { creating = false } },
            onClose = { creating = false },
        )
        return
    }
    if (target == null) {
        MuiMenu(
            title = "Copy several to…", subtitle = "Pick the group, then tick the channels", onClose = onBack,
            header = { CopyChips(listOf(channel)) },
            items = buildList {
                add(MuiItem("+ New group", icon = Icons.Filled.Add) { creating = true })
                targets.forEach { g -> add(MuiItem(g.title, hint = "${g.count} channels", icon = Icons.Filled.ContentCopy) { chosen.value = g }) }
            },
        )
        return
    }
    MuiChecklist(
        title = stringResource(R.string.mui7_copy_pick_title), subtitle = target.title,
        rows = channels.map { it.key to "${it.number}  ${it.name}" },
        checked0 = setOf(channel.key),
        onLabel = stringResource(R.string.mui7_copy_picked), offLabel = stringResource(R.string.mui7_copy_not_picked),
        onIcon = Icons.Filled.ContentCopy, offIcon = Icons.Filled.ContentCopy,
        onSave = { keys ->
            val picked = channels.filter { it.key in keys }
            val n = vm.copyChannelsToGroup(target.id, picked)
            LiveTvNotice.show(if (n == 0) none else String.format(copied, n, target.title))
        },
        onClose = onDone, onBack = { chosen.value = null },
    )
}

/** Which channels of this category show. */
@Composable
internal fun MuiChannelVisibility(vm: LiveTvViewModel, onBack: () -> Unit, onDone: () -> Unit) {
    val all = remember { vm.channelsWithHidden() }
    val hiddenNow = vm.userState.value.hiddenChannels
    MuiChecklist(
        title = stringResource(R.string.mui7_manage_visibility), subtitle = stringResource(R.string.mui7_vis_ch_hint),
        rows = all.map { it.key to "${it.number}  ${it.name}" },
        checked0 = all.map { it.key }.filter { it !in hiddenNow }.toSet(),
        onLabel = stringResource(R.string.mui7_shown), offLabel = stringResource(R.string.mui7_hidden),
        onIcon = Icons.Filled.Visibility, offIcon = Icons.Filled.VisibilityOff,
        onSave = { shown -> vm.saveVisibility(all, all.map { it.key }.filter { it !in shown }.toSet()) },
        onClose = onDone, onBack = onBack,
    )
}
