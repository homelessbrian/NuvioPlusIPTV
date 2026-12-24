package com.nuvio.tv.livetv.mui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Search
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import kotlinx.coroutines.launch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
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
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Date


internal fun archiveDay(ms: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()

/**
 * Past shows (boards 42–43): every show the channel can still replay, read from the stored guide for its catch-up
 * days, grouped by day with day pills at the top (OK on a day jumps to it). OK plays a show from the start; hold OK
 * to record it or find it in Nuvio. Opened from the Channels tab's panel and from hold OK › Past shows.
 */
@Composable
internal fun MuiArchiveSheet(
    vm: LiveTvViewModel,
    channel: LiveChannel,
    onBack: () -> Unit,
    onPlay: () -> Unit,
    onFindTitle: (com.nuvio.tv.livetv.ui.NuvioTitle) -> Unit = {},
    onFindSearch: (String) -> Unit = {},
) {
    val use24h = vm.settings.collectAsState().value.use24HourClock
    val shows by androidx.compose.runtime.produceState<List<com.nuvio.tv.livetv.model.EpgProgram>?>(null, channel.key) {
        try {
            vm.pastShows(channel).collect { value = it }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            if (value == null) value = emptyList()
        }
    }
    val cannot = stringResource(R.string.mui7_cannot_replay)
    val now by vm.now.collectAsState()
    val zone = ZoneId.systemDefault()
    val dayLong = remember { java.text.SimpleDateFormat("EEE d MMM", java.util.Locale.getDefault()) }
    val dayShort = remember { java.text.SimpleDateFormat("EEE d", java.util.Locale.getDefault()) }
    val todayKey = archiveDay(now, zone)
    val yesterdayKey = todayKey.minusDays(1)
    val today = stringResource(R.string.mui_today)
    val yesterday = stringResource(R.string.mui_yesterday)
    fun dayName(ms: Long, long: Boolean): String {
        val k = archiveDay(ms, zone)
        return when (k) {
            todayKey -> if (long) "$today · ${dayLong.format(java.util.Date(ms))}" else today
            yesterdayKey -> if (long) "$yesterday · ${dayLong.format(java.util.Date(ms))}" else yesterday
            else -> if (long) dayLong.format(java.util.Date(ms)) else dayShort.format(java.util.Date(ms))
        }
    }
    val list = shows.orEmpty()
    val days = remember(list, zone) { list.groupBy { archiveDay(it.startMs, zone) }.toList() }
    // Rows of the list: a heading per day, then its shows (index of each day's heading, for the day pills).
    val headingAt = remember(days) {
        var i = 0
        days.associate { (k, l) -> (k to i).also { i += 1 + l.size } }
    }
    val state = androidx.compose.foundation.lazy.rememberLazyListState()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var pickedDay by remember { mutableStateOf<LocalDate?>(null) }
    var menuFor by remember { mutableStateOf<com.nuvio.tv.livetv.model.EpgProgram?>(null) }
    val firstReq = remember { androidx.compose.ui.focus.FocusRequester() }
    androidx.compose.runtime.LaunchedEffect(list.isNotEmpty()) {
        if (list.isNotEmpty()) muiTakeFocus(firstReq, firstDelayMs = 50L)
    }
    val days0 = channel.catchup?.days?.coerceIn(1, 14) ?: 0
    MuiSidePanel(
        title = stringResource(R.string.mui7_archive_title),
        subtitle = "${channel.number} ${channel.name} · " + stringResource(R.string.mui_past_catchup_days, days0),
        onClose = onBack, width = 560.dp, scroll = false,
        // While a show's menu is open the highlight must be able to move into it.
        holdFocus = menuFor == null,
    ) {
        if (shows == null) { MuiText(stringResource(R.string.mui_past_loading), size = 15, color = Mui.Dim); return@MuiSidePanel }
        if (list.isEmpty()) { MuiText(stringResource(R.string.mui7_archive_none), size = 15, color = Mui.Dim, maxLines = 3); return@MuiSidePanel }
        // ---- the days
        androidx.compose.foundation.lazy.LazyRow(
            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 6.dp, horizontal = 2.dp),
        ) {
            items(days.size) { i ->
                val (k, l) = days[i]
                MuiPill(dayName(l.first().startMs, long = false), selected = (pickedDay ?: days.first().first) == k, height = 34.dp, off = Mui.Raised,
                    onClick = { pickedDay = k; scope.launch { state.scrollToItem(headingAt[k] ?: 0) } })
            }
        }
        androidx.compose.foundation.layout.Spacer(Modifier.height(4.dp))
        androidx.compose.foundation.lazy.LazyColumn(
            Modifier.weight(1f).fillMaxWidth().muiGlowRoom(6.dp), state = state,
            contentPadding = muiGlowPadding(bottom = 20.dp, room = 6.dp),
            verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(4.dp),
        ) {
            var firstRow = true
            days.forEach { (k, l) ->
                item(key = "d:$k") {
                    MuiText(dayName(l.first().startMs, long = true).uppercase(java.util.Locale.getDefault()), size = 12, weight = FontWeight.Bold, color = Mui.Dim,
                        modifier = Modifier.padding(top = 10.dp, bottom = 2.dp, start = 4.dp))
                }
                l.forEach { p ->
                    val req = if (firstRow) firstReq else null
                    firstRow = false
                    item(key = "p:${p.startMs}") {
                        PastShowRow(p, use24h, req,
                            onFocus = { if (pickedDay != k) pickedDay = k },
                            onLong = { menuFor = p }) {
                            if (vm.playCatchup(channel, p)) onPlay() else LiveTvNotice.show(cannot)
                        }
                    }
                }
            }
        }
        MuiText(stringResource(R.string.mui_past_hint), size = 13, color = Mui.Dim, maxLines = 2, modifier = Modifier.padding(top = 8.dp))
    }
    menuFor?.let { p ->
        MuiMenu(
            title = com.nuvio.tv.livetv.ui.titleMarks(p.title).title, subtitle = channel.name, onClose = { menuFor = null },
            items = listOf(
                MuiItem(stringResource(R.string.mui_watch_from_the_start), icon = Icons.Filled.Replay) {
                    menuFor = null
                    if (vm.playCatchup(channel, p)) onPlay() else LiveTvNotice.show(cannot)
                },
                MuiItem(stringResource(R.string.mui_record), icon = Icons.Filled.FiberManualRecord) { menuFor = null; LiveTvNotice.show(vm.scheduler.add(channel, p)) },
                MuiItem(stringResource(R.string.mpb_find_in_nuvio), icon = Icons.Filled.Search) {
                    menuFor = null
                    vm.findInNuvio(p, channel, onTitle = onFindTitle, onSearch = onFindSearch)
                },
            ),
        )
    }
}

/** One past show: its start time, title, category and length, and the replay mark. */
@Composable
private fun PastShowRow(p: com.nuvio.tv.livetv.model.EpgProgram, use24h: Boolean, requester: androidx.compose.ui.focus.FocusRequester?, onFocus: () -> Unit, onLong: () -> Unit, onClick: () -> Unit) {
    MuiFocusBox(Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp), scale = 1f, requester = requester, fill = Mui.Focus,
        onFocusChange = { if (it) onFocus() }, onLong = onLong, onClick = onClick) { focused ->
        androidx.compose.foundation.layout.Row(
            Modifier.fillMaxWidth().height(54.dp).padding(horizontal = 14.dp),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
        ) {
            MuiText(com.nuvio.tv.livetv.ui.formatClock(p.startMs, use24h), size = 14, weight = FontWeight.SemiBold, color = Mui.Dim, modifier = Modifier.width(80.dp))
            androidx.compose.foundation.layout.Column(Modifier.weight(1f)) {
                // "(New)" and the like in the title become a NEW tag, as in the guide.
                val marks = com.nuvio.tv.livetv.ui.titleMarks(p.title)
                androidx.compose.foundation.layout.Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    MuiText(marks.title, size = 15, weight = FontWeight.Bold, modifier = Modifier.weight(1f, fill = false))
                    if (marks.isNew) GuideTitleTag(stringResource(R.string.iptv_panel_new), Mui.accent)
                }
                val mins = ((p.stopMs - p.startMs) / 60_000L).toInt()
                val len = when {
                    mins < 60 -> stringResource(R.string.iptv_manual_recording_length_min, mins)
                    mins % 60 == 0 -> stringResource(R.string.iptv_manual_recording_length_h, mins / 60)
                    else -> stringResource(R.string.iptv_manual_recording_length_h_min, mins / 60, mins % 60)
                }
                MuiText(listOfNotNull(p.category?.takeIf { it.isNotBlank() }, len).joinToString(" · "), size = 12, color = Mui.Dim)
            }
            androidx.compose.material3.Icon(Icons.Filled.Replay, null, tint = if (focused) Mui.accent else Mui.Dim, modifier = Modifier.size(18.dp))
        }
    }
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
    val newGroupLabel = stringResource(R.string.iptv_guide_new_group_button)
    val res = androidx.compose.ui.platform.LocalContext.current.resources
    fun channelCount(n: Int) = res.getQuantityString(R.plurals.iptv_quick_channels_count, n, n)
    if (creating) {
        MuiNameDialog(
            title = stringResource(R.string.mui7_new_group), initial = "", confirmLabel = stringResource(R.string.library_list_create),
            hint = stringResource(R.string.mui_new_group_first_channel, channel.name),
            onDone = { name -> if (name.isNotBlank()) { vm.createGroupWith(name.trim(), channel); onDone() } else { creating = false } },
            onClose = { creating = false },
        )
        return
    }
    MuiMenu(
        title = stringResource(R.string.livetv_backups_copy_to_title, channel.name), onClose = onBack,
        items = buildList {
            add(MuiItem(newGroupLabel, icon = Icons.Filled.Add) { creating = true })
            targets.forEach { g -> add(MuiItem(g.title, hint = channelCount(g.count), icon = Icons.Filled.ContentCopy) { vm.copyToGroup(g.id, channel); onDone() }) }
        },
    )
}

/** Copy several channels of the category you are in: pick the group, then tick the channels. */
@Composable
internal fun MuiCopySeveral(vm: LiveTvViewModel, channel: LiveChannel, channels: List<LiveChannel>, onBack: () -> Unit, onDone: () -> Unit) {
    val targets = remember(channel.key) { vm.bulkCopyTargets().filter { it.id != channel.groupId } }
    val chosen = remember { mutableStateOf<ChannelGroup?>(null) }
    var creating by remember { mutableStateOf(false) }
    // A new group is made when the ticked channels are saved into it.
    var newName by remember { mutableStateOf<String?>(null) }
    val newGroupLabel = stringResource(R.string.iptv_guide_new_group_button)
    val res = androidx.compose.ui.platform.LocalContext.current.resources
    fun channelCount(n: Int) = res.getQuantityString(R.plurals.iptv_quick_channels_count, n, n)
    val none = stringResource(R.string.mui7_copied_none)
    val copied = stringResource(R.string.mui7_copied_n)
    val target = chosen.value
    if (creating) {
        MuiNameDialog(
            title = stringResource(R.string.mui7_new_group), initial = "", confirmLabel = stringResource(R.string.library_list_create),
            onDone = { name -> if (name.isNotBlank()) newName = name.trim(); creating = false },
            onClose = { creating = false },
        )
        return
    }
    val naming = newName
    if (target == null && naming == null) {
        MuiMenu(
            title = stringResource(R.string.mui7_copy_several), subtitle = stringResource(R.string.mui_copy_several_hint), onClose = onBack,
            header = { CopyChips(listOf(channel)) },
            items = buildList {
                add(MuiItem(newGroupLabel, icon = Icons.Filled.Add) { creating = true })
                targets.forEach { g -> add(MuiItem(g.title, hint = channelCount(g.count), icon = Icons.Filled.ContentCopy) { chosen.value = g }) }
            },
        )
        return
    }
    MuiChecklist(
        title = stringResource(R.string.mui7_copy_pick_title), subtitle = naming ?: target?.title,
        rows = channels.map { it.key to "${it.number}  ${it.name}" },
        checked0 = setOf(channel.key),
        onLabel = stringResource(R.string.mui7_copy_picked), offLabel = stringResource(R.string.mui7_copy_not_picked),
        onIcon = Icons.Filled.ContentCopy, offIcon = Icons.Filled.ContentCopy,
        onSave = { keys ->
            val picked = channels.filter { it.key in keys }
            if (naming != null) {
                if (picked.isNotEmpty()) vm.createGroupWithChannels(naming, picked)
                LiveTvNotice.show(if (picked.isEmpty()) none else String.format(copied, picked.size, naming))
            } else if (target != null) {
                val n = vm.copyChannelsToGroup(target.id, picked)
                LiveTvNotice.show(if (n == 0) none else String.format(copied, n, target.title))
            }
        },
        onClose = onDone, onBack = { chosen.value = null; newName = null },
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
