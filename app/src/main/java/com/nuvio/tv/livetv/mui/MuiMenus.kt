@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.nuvio.tv.livetv.mui

import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Subscriptions
import androidx.compose.material.icons.filled.FiberNew
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.RemoveCircleOutline
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.LibraryAdd
import androidx.compose.material.icons.filled.FolderOff
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Tag
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.tv.livetv.model.ChannelGroup
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.record.LiveTvNotice
import com.nuvio.tv.livetv.ui.LiveTvViewModel
import kotlinx.coroutines.delay

/** One line in a drawer menu. */
internal class MuiItem(
    val label: String,
    val hint: String? = null,
    val logo: String? = null,
    val danger: Boolean = false,
    val selected: Boolean = false,
    /** A heading inside the list: plain text, never focused. */
    val header: Boolean = false,
    val icon: ImageVector? = null,
    /** A round country flag (assets/flags file name) shown to the left of the label; "" = a globe. */
    val flag: String? = null,
    val onClick: () -> Unit = {},
)

/**
 * A drawer that slides over the right side (no animation: it just appears), holds the focus
 * until closed, and closes with Back.
 */
@Composable
internal fun MuiMenu(
    title: String,
    subtitle: String? = null,
    items: List<MuiItem>,
    onClose: () -> Unit,
    wide: Boolean = false,
    focusIndex: Int = 0,
    header: (@Composable () -> Unit)? = null,
    headerLogo: String? = null,
    /** Shows the logo tile (with initials) in the header even when the channel has no logo. */
    logoName: String? = null,
    top: (@Composable () -> Unit)? = null,
) {
    BackHandler(onBack = onClose)
    MuiReturnFocusOnClose()
    val first = remember { FocusRequester() }
    val startAt = if (focusIndex > 0) focusIndex else items.indexOfFirst { !it.header }.coerceAtLeast(0)
    val listState = androidx.compose.foundation.lazy.rememberLazyListState(
        initialFirstVisibleItemIndex = (startAt - 3).coerceAtLeast(0)
    )
    LaunchedEffect(Unit) {
        // On a slow TV the list is not on screen after 40 ms: keep trying until the highlight is really in the menu.
        delay(40)
        var tries = 0
        while (tries < 40 && runCatching { first.requestFocus() }.isFailure) { delay(50); tries++ }
    }
    val slide = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(Unit) { if (slide.value > 0f) slide.animateTo(0f, androidx.compose.animation.core.tween(170)) }
    MuiScale {
    Box(Modifier.fillMaxSize().background(Mui.Scrim).muiOwnsRemote(onClose)) {
        Column(
            Modifier.align(Alignment.CenterEnd).graphicsLayer { translationX = slide.value * size.width }.fillMaxHeight().width(if (wide) 610.dp else 420.dp)
                .background(Mui.Panel).padding(horizontal = 22.dp, vertical = 30.dp)
                .focusProperties { exit = { FocusRequester.Cancel } }
                .focusGroup()
        ) {
            if (top != null) { top(); Spacer(Modifier.height(14.dp)) }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 6.dp)) {
                if (headerLogo != null || logoName != null) {
                    MuiLogo(headerLogo, 48.dp, name = logoName ?: title)
                    Spacer(Modifier.width(18.dp))
                }
                Column(Modifier.weight(1f)) {
                    MuiText(title, size = 22, weight = FontWeight.SemiBold)
                    if (subtitle != null) MuiText(subtitle, size = 16, color = Mui.Dim, modifier = Modifier.padding(top = 2.dp))
                }
                MuiFocusBox(Modifier.size(46.dp), shape = CircleShape, scale = 1f, onClick = onClose) { focused ->
                    Box(
                        Modifier.fillMaxSize().clip(CircleShape).background(Mui.Raised),
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Filled.Close, null, tint = Mui.Text, modifier = Modifier.size(20.dp)) }
                }
            }
            Spacer(Modifier.height(18.dp))
            header?.invoke()
            LazyColumn(state = listState, verticalArrangement = Arrangement.spacedBy(0.dp)) {
                itemsIndexed(items) { i, it ->
                    if (it.header) {
                        // A section title: a highlighted chip (accent tint, vector icon, larger white text).
                        Row(
                            Modifier.padding(top = 16.dp, bottom = 6.dp).clip(RoundedCornerShape(50))
                                .background(Mui.accent.copy(alpha = 0.18f))
                                .padding(start = if (it.icon != null) 12.dp else 18.dp, end = 20.dp, top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (it.flag != null) {
                                if (it.flag.isEmpty()) MuiGlobe(24.dp) else MuiFlag(it.flag, 24.dp)
                                Spacer(Modifier.width(10.dp))
                            } else if (it.icon != null) {
                                Icon(it.icon, null, tint = Mui.accent, modifier = Modifier.size(22.dp))
                                Spacer(Modifier.width(10.dp))
                            }
                            MuiText(it.label, size = 19, color = Mui.Text, weight = FontWeight.Bold)
                        }
                        return@itemsIndexed
                    }
                    MuiFocusBox(
                        Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp), ring = false,
                        scale = 1f, fill = Mui.Raised,
                        requester = if (i == startAt) first else null,
                        onClick = it.onClick,
                    ) { focused ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                                .padding(horizontal = 18.dp, vertical = 13.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (it.flag != null) {
                                if (it.flag.isEmpty()) MuiGlobe(30.dp) else MuiFlag(it.flag, 30.dp)
                                Spacer(Modifier.width(14.dp))
                            } else if (it.logo != null) {
                                MuiLogo(it.logo, 38.dp, name = it.label)
                                Spacer(Modifier.width(14.dp))
                            } else if (it.icon != null) {
                                // Icons follow the Appearance accent, the text stays white.
                                Icon(it.icon, null, tint = if (it.danger) Mui.Live else Mui.accent, modifier = Modifier.size(22.dp))
                                Spacer(Modifier.width(20.dp))
                            }
                            Column(Modifier.weight(1f)) {
                                MuiText(it.label, size = 19, weight = FontWeight.SemiBold,
                                    color = if (it.danger) Mui.Live else Mui.Text)
                                if (it.hint != null) MuiText(it.hint, size = 14, color = Mui.Dim)
                            }
                            if (it.selected) Icon(Icons.Filled.Check, null, tint = Mui.accent, modifier = Modifier.size(20.dp))
                        }
                    }
                }
            }
        }
    }
    }
}

/** "Move left / right": the order of the sports in the top bar, of the leagues in My Sports. The drawer stays open while you move. */
@Composable
internal fun MuiReorderMenu(
    title: String,
    subtitle: String,
    backLabel: String,
    forwardLabel: String,
    canBack: Boolean,
    canForward: Boolean,
    onMove: (Int) -> Unit,
    onClose: () -> Unit,
    /** More choices between the moves and "Done" (for the top bar: remove this sport). */
    extra: List<MuiItem> = emptyList(),
) {
    MuiMenu(
        title = title, subtitle = subtitle, onClose = onClose,
        items = buildList {
            add(MuiItem(backLabel, hint = if (canBack) null else "Already first", icon = Icons.Filled.ChevronLeft) { if (canBack) onMove(-1) })
            add(MuiItem(forwardLabel, hint = if (canForward) null else "Already last", icon = Icons.Filled.ChevronRight) { if (canForward) onMove(1) })
            addAll(extra)
            add(MuiItem(stringResource(R.string.mui_done), icon = Icons.Filled.Check) { onClose() })
        },
    )
}

/** A text box (rename, channel number, PIN, search). OK / the keyboard's Done confirms; Back cancels. */
@Composable
internal fun MuiTextPrompt(
    title: String,
    initial: String,
    onDone: (String) -> Unit,
    onClose: () -> Unit,
    hint: String? = null,
    numeric: Boolean = false,
    secret: Boolean = false,
) {
    BackHandler(onBack = onClose)
    MuiReturnFocusOnClose()
    var text by remember { mutableStateOf(initial) }
    val field = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(60)
        runCatching { field.requestFocus() }
    }
    MuiScale {
    Box(Modifier.fillMaxSize().background(Mui.Scrim).muiOwnsRemote(onClose), contentAlignment = Alignment.Center) {
        Column(
            Modifier.width(520.dp).clip(RoundedCornerShape(22.dp)).background(Mui.Panel).padding(28.dp)
                .focusProperties { exit = { FocusRequester.Cancel } }
                .focusGroup()
        ) {
            MuiText(title, size = 22, weight = FontWeight.Bold)
            if (hint != null) MuiText(hint, size = 13, color = Mui.Dim, modifier = Modifier.padding(top = 4.dp))
            Spacer(Modifier.height(16.dp))
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Mui.Card).padding(16.dp)) {
                BasicTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    textStyle = TextStyle(color = Color.White, fontSize = 20.sp),
                    cursorBrush = SolidColor(Color.White),
                    visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = if (numeric) KeyboardType.NumberPassword else KeyboardType.Text,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(onDone = { onDone(text) }),
                    modifier = Modifier.fillMaxWidth().focusRequester(field),
                )
            }
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MuiPill("OK", selected = true, onClick = { onDone(text) })
                MuiPill(stringResource(R.string.mui_cancel), selected = false, onClick = onClose)
            }
        }
    }
    }
}

// ------------------------------------------------------------------ channel options

private enum class ChannelSheet { MENU, RENAME, NUMBER, LOGO, EPG, ARCHIVE, INFO, SCHEDULE, COPY, COPY_SEVERAL, VISIBILITY, FIX_MATCH }

/**
 * Channel options (long press OK on a channel, or the Options button): favorite, record, rename,
 * number, logo, guide assignment, hide.
 */
@Composable
internal fun MuiChannelOptions(
    vm: LiveTvViewModel,
    channel: LiveChannel,
    isFavorite: Boolean,
    onClose: () -> Unit,
    channels: List<LiveChannel> = emptyList(),
    groupId: String = "",
    onWatchFull: () -> Unit = {},
    /** Plays [channel] and opens full screen. */
    onWatch: (LiveChannel) -> Unit = { onWatchFull() },
    onOpenSettings: () -> Unit = {},
    onFindInNuvio: (String) -> Unit = {},
    onOpenNuvioTitle: (com.nuvio.tv.livetv.ui.NuvioTitle) -> Unit = {},
    use24h: Boolean = true,
    /** Opened from a show in the guide: Program info, Find, Fix match and the series items are about that show. */
    pickedShow: com.nuvio.tv.livetv.model.EpgProgram? = null,
    /** A station with several copies (Group duplicate channels): how many, and the picker for them. */
    streamCount: Int = 0,
    onChooseStream: () -> Unit = {},
) {
    var sheet by remember { mutableStateOf(ChannelSheet.MENU) }
    /** The show Fix match is open for. */
    var fixShow by remember { mutableStateOf<com.nuvio.tv.livetv.model.EpgProgram?>(null) }
    when (sheet) {
        ChannelSheet.MENU -> {
            val nowMs = vm.now.value
            val upcoming = vm.programs.value[channel.key]?.firstOrNull { it.startMs > nowMs }
            val reminded = upcoming != null && vm.userState.value.reminders.any { it.channelKey == channel.key && it.startMs == upcoming.startMs }
            val index = channels.indexOfFirst { it.key == channel.key }
            // After a move the list has the new order: show the channel as it is now (its number), not as it was.
            val current = channels.getOrNull(index) ?: channel
            val canMove = index >= 0 && channels.size > 1 && vm.canReorder(groupId)
            // A press that arrives before the list has caught up with the last one is ignored (it would
            // move the channel from a place it has already left); the list then moves one place per press.
            var movedFrom by remember { mutableStateOf(-1) }
            LaunchedEffect(movedFrom) { if (movedFrom >= 0) { delay(700); movedFrom = -1 } }
            fun move(delta: Int) {
                val keys = channels.map { it.key }.toMutableList()
                val to = index + delta
                if (to !in keys.indices || movedFrom == index) return
                movedFrom = index
                val passed = channels[to]
                java.util.Collections.swap(keys, index, to)
                // The drawer stays open: keep pressing OK to move the channel further.
                vm.saveOrder(groupId, keys)
                // The number follows the place: it takes the number of the place it moves to.
                vm.swapChannelNumbers(current, passed)
            }
            MuiMenu(
                title = channel.name,
                subtitle = "Channel ${current.number}",
                headerLogo = channel.logo,
                logoName = channel.name,
                onClose = onClose,
                items = buildList {
                    val menuContext = androidx.compose.ui.platform.LocalContext.current
                    add(MuiItem(if (isFavorite) "Remove from favorites" else "Add to favorites", icon = Icons.Filled.Star) { vm.toggleFavorite(channel); onClose() })
                    if (upcoming != null) {
                        add(MuiItem(if (reminded) "Cancel reminder" else "Remind me", hint = upcoming.title,
                            icon = if (reminded) Icons.Filled.NotificationsActive else Icons.Filled.Notifications) {
                            vm.toggleReminder(channel, upcoming); onClose()
                        })
                    }
                    add(MuiItem(stringResource(R.string.mui_add_to_multiview), icon = Icons.Filled.GridView) {
                        com.nuvio.tv.livetv.multiview.MultiviewQueue.addAndAnnounce(menuContext, channel.key); onClose()
                    })
                    add(MuiItem(stringResource(R.string.mui_record), icon = Icons.Filled.FiberManualRecord) { vm.toggleRecording(channel) { LiveTvNotice.show(it) }; onClose() })
                    add(MuiItem("Schedule a recording…", hint = "Pick a time, once or on repeat", icon = Icons.Filled.Schedule) { sheet = ChannelSheet.SCHEDULE })
                    if (vm.canWatchFromStart(channel)) {
                        add(MuiItem(stringResource(vm.restartLabel(channel)), icon = Icons.Filled.Replay) {
                            if (vm.watchFromStart(channel)) { onClose(); onWatchFull() } else LiveTvNotice.show("This channel can't replay that")
                        })
                    }
                    // ---- watching
                    add(MuiItem(stringResource(R.string.mui7_watch_full), icon = Icons.Filled.Fullscreen) { onClose(); onWatch(channel) })
                    if (streamCount > 1) {
                        add(MuiItem(
                            stringResource(R.string.iptv_choose_stream),
                            hint = androidx.compose.ui.res.pluralStringResource(R.plurals.iptv_grouped_stream_count, streamCount, streamCount),
                            icon = Icons.Filled.Tv,
                        ) { onChooseStream() })
                    }
                    if (channel.catchup != null) {
                        add(MuiItem(stringResource(R.string.mui7_archive_title), hint = stringResource(R.string.mui7_archive_hint), icon = Icons.Filled.History) { sheet = ChannelSheet.ARCHIVE })
                    }
                    // ---- the show on now (or the next one)
                    val show = pickedShow?.takeIf { !com.nuvio.tv.livetv.data.LiveTvRepository.isPlaceholderTitle(it.title) }
                        ?: vm.currentProgram(channel.key, nowMs)?.takeIf { !com.nuvio.tv.livetv.data.LiveTvRepository.isPlaceholderTitle(it.title) } ?: upcoming
                    add(MuiItem(stringResource(R.string.mui7_program_info), hint = show?.title, icon = Icons.Filled.Info) { sheet = ChannelSheet.INFO })
                    if (show != null) {
                        add(MuiItem(stringResource(R.string.mui7_find_nuvio), hint = show.title, icon = Icons.Filled.Search) {
                            onClose()
                            vm.findInNuvio(show, channel, onTitle = onOpenNuvioTitle, onSearch = onFindInNuvio)
                        })
                        // Wrong poster, or Find & stream opens a different title with the same name.
                        if (vm.canFixMatch(show, channel)) add(MuiItem(stringResource(R.string.iptv_od_fix_match), hint = show.title, icon = Icons.Filled.Image) {
                            fixShow = show; sheet = ChannelSheet.FIX_MATCH
                        })
                        val series = vm.isSeries(channel, show)
                        add(MuiItem(stringResource(if (series) R.string.mui7_stop_series else R.string.mui7_record_series), hint = show.title, icon = Icons.Filled.Subscriptions) {
                            LiveTvNotice.show(vm.toggleSeries(channel, show)); onClose()
                        })
                        if (!series) add(MuiItem(stringResource(R.string.mui7_record_new_only), hint = show.title, icon = Icons.Filled.FiberNew) {
                            LiveTvNotice.show(vm.toggleSeries(channel, show, newOnly = true)); onClose()
                        })
                    }
                    if (upcoming != null) {
                        add(MuiItem(stringResource(R.string.mui7_schedule_next), hint = upcoming.title, icon = Icons.Filled.Schedule) {
                            vm.toggleScheduled(channel, upcoming); onClose()
                        })
                    }
                    // ---- groups
                    if (groupId.startsWith(com.nuvio.tv.livetv.model.ChannelGroup.CUSTOM_PREFIX)) {
                        add(MuiItem(stringResource(R.string.mui7_remove_from_group), icon = Icons.Filled.RemoveCircleOutline) { vm.removeFromGroup(groupId, channel); onClose() })
                    }
                    add(MuiItem(stringResource(R.string.mui7_copy_to_group_ch), icon = Icons.Filled.ContentCopy) { sheet = ChannelSheet.COPY })
                    add(MuiItem(stringResource(R.string.mui7_copy_several), icon = Icons.Filled.LibraryAdd) { sheet = ChannelSheet.COPY_SEVERAL })
                    if (groupId.isNotEmpty() && vm.isCopyIn(groupId, channel)) {
                        add(MuiItem(stringResource(R.string.mui7_remove_copy), icon = Icons.Filled.RemoveCircleOutline) { vm.removeCopy(groupId, channel); onClose() })
                    }
                    add(MuiItem(stringResource(R.string.mui_hide_channel), icon = Icons.Filled.VisibilityOff) { vm.hideChannel(channel); onClose() })
                    if (groupId.isNotEmpty() && groupId != com.nuvio.tv.livetv.model.ChannelGroup.SEARCH && groupId != com.nuvio.tv.livetv.model.ChannelGroup.RECENT) {
                        add(MuiItem(String.format(stringResource(R.string.mui7_hide_group), channel.group), icon = Icons.Filled.FolderOff) { vm.hideGroup(groupId); onClose() })
                        add(MuiItem(stringResource(R.string.mui7_manage_visibility), hint = stringResource(R.string.mui7_vis_ch_hint), icon = Icons.Filled.Visibility) { sheet = ChannelSheet.VISIBILITY })
                    }
                    // Both stay in the list (so the cursor never jumps); at an end the move just does nothing.
                    if (canMove) add(MuiItem(stringResource(R.string.mui_move_channel_up), hint = if (index > 0) "Position ${index + 1} of ${channels.size}" else "Already first", icon = Icons.Filled.ArrowUpward) { move(-1) })
                    if (canMove) add(MuiItem(stringResource(R.string.mui_move_channel_down), hint = if (index < channels.size - 1) "Position ${index + 1} of ${channels.size}" else "Already last", icon = Icons.Filled.ArrowDownward) { move(1) })
                    add(MuiItem(stringResource(R.string.mui_rename), icon = Icons.Filled.Edit) { sheet = ChannelSheet.RENAME })
                    add(MuiItem(stringResource(R.string.mui_assign_epg), hint = stringResource(R.string.mui_pick_the_guide_for_this_channel), icon = Icons.Filled.DateRange) { sheet = ChannelSheet.EPG })
                    add(MuiItem(stringResource(R.string.mui_change_logo), icon = Icons.Filled.Image) { sheet = ChannelSheet.LOGO })
                    add(MuiItem(stringResource(R.string.mui_change_channel_number), icon = Icons.Filled.Tag) { sheet = ChannelSheet.NUMBER })
                    add(MuiItem(stringResource(R.string.mui_reset_epg), hint = stringResource(R.string.mui_back_to_the_automatic_match), icon = Icons.Filled.Refresh) { vm.resetChannelEpg(channel); vm.commitEpgChanges(); onClose() })
                    // ---- playlists and settings
                    val updating = stringResource(R.string.mui7_updating)
                    add(MuiItem(stringResource(R.string.mui7_update_all), icon = Icons.Filled.Sync) { vm.refresh(); LiveTvNotice.show(updating); onClose() })
                    add(MuiItem(stringResource(R.string.mui7_live_settings), icon = Icons.Filled.Settings) { onClose(); onOpenSettings() })
                },
            )
        }
        ChannelSheet.RENAME -> MuiTextPrompt(
            title = stringResource(R.string.mui_rename_channel),
            initial = channel.name,
            hint = stringResource(R.string.mui_empty_puts_the_original_name_back),
            onDone = { vm.renameChannel(channel, it.trim().ifBlank { null }); onClose() },
            onClose = { sheet = ChannelSheet.MENU },
        )
        ChannelSheet.NUMBER -> MuiTextPrompt(
            title = stringResource(R.string.mui_channel_number),
            initial = channel.number.toString(),
            numeric = true,
            hint = stringResource(R.string.mui_empty_puts_the_playlist_s_number_back),
            onDone = { vm.setChannelNumber(channel, it.trim().toIntOrNull()); onClose() },
            onClose = { sheet = ChannelSheet.MENU },
        )
        ChannelSheet.ARCHIVE -> MuiArchiveSheet(vm, channel, onBack = { sheet = ChannelSheet.MENU }, onPlay = { onClose(); onWatchFull() },
            onFindTitle = { t -> onClose(); onOpenNuvioTitle(t) }, onFindSearch = { q -> onClose(); onFindInNuvio(q) })
        ChannelSheet.INFO -> MuiProgramInfoDialog(
            vm, channel,
            pickedShow?.takeIf { !com.nuvio.tv.livetv.data.LiveTvRepository.isPlaceholderTitle(it.title) }
                ?: vm.currentProgram(channel.key, vm.now.value)?.takeIf { !com.nuvio.tv.livetv.data.LiveTvRepository.isPlaceholderTitle(it.title) }
                ?: vm.programs.value[channel.key]?.firstOrNull { it.startMs > vm.now.value },
            onWatch = { onWatch(channel) }, onWatchFull = onWatchFull,
            onFindInNuvio = { p -> vm.findInNuvio(p, channel, onTitle = onOpenNuvioTitle, onSearch = onFindInNuvio) },
            onBack = { sheet = ChannelSheet.MENU }, onCloseAll = onClose,
        )
        ChannelSheet.SCHEDULE -> MuiScheduleRecording(vm, channel, onClose = { sheet = ChannelSheet.MENU })
        ChannelSheet.COPY -> MuiCopyOne(vm, channel, onBack = { sheet = ChannelSheet.MENU }, onDone = onClose)
        ChannelSheet.COPY_SEVERAL -> MuiCopySeveral(vm, channel, channels, onBack = { sheet = ChannelSheet.MENU }, onDone = onClose)
        ChannelSheet.VISIBILITY -> MuiChannelVisibility(vm, onBack = { sheet = ChannelSheet.MENU }, onDone = onClose)
        ChannelSheet.LOGO -> MuiLogoPicker(vm, channel, onBack = { sheet = ChannelSheet.MENU }, onDone = onClose)
        ChannelSheet.EPG -> MuiEpgPicker(vm, channel, onBack = { sheet = ChannelSheet.MENU }, onDone = onClose)
        ChannelSheet.FIX_MATCH -> fixShow?.let { show ->
            com.nuvio.tv.livetv.ui.GuideFixMatch(vm, show, channel, onDone = onClose)
        }
    }
}

@Composable
private fun MuiLogoPicker(vm: LiveTvViewModel, channel: LiveChannel, onBack: () -> Unit, onDone: () -> Unit) {
    val context = LocalContext.current
    val choices by produceState<List<com.nuvio.tv.livetv.data.LogoChoice>?>(null, channel.key) {
        value = runCatching { vm.logoChoices(context, channel, "", true) }.getOrDefault(emptyList())
    }
    val list = choices
    if (list == null) {
        MuiMenu("Change logo", "Looking for logos…", emptyList(), onBack)
        return
    }
    MuiMenu(
        title = stringResource(R.string.mui_change_logo),
        subtitle = channel.name,
        onClose = onBack,
        wide = true,
        items = buildList {
            if (vm.hasPickedLogo(channel)) add(MuiItem(stringResource(R.string.mui_use_the_original_logo)) { vm.setChannelLogo(channel, null); onDone() })
            list.take(60).forEach { c -> add(MuiItem(c.name, hint = c.from, logo = c.url) { vm.setChannelLogo(channel, c.url); onDone() }) }
        },
    )
}

@Composable
private fun MuiEpgPicker(vm: LiveTvViewModel, channel: LiveChannel, onBack: () -> Unit, onDone: () -> Unit) {
    val allSources by vm.epgSources.collectAsState()
    // Only the guides switched on for this channel's playlist (as in the classic Assign EPG panel).
    val sources = remember(allSources, channel.sourceId) {
        allSources.filter { it.playlistIds == null || channel.sourceId in it.playlistIds }
    }
    // Your pick (this spot's own, else the original's) and the automatic match, to tag the guide channel in use.
    val user by vm.userState.collectAsState()
    val autoMatches by vm.epgAutoMatches.collectAsState()
    val baseKey = com.nuvio.tv.livetv.model.ChannelPlacement.baseKeyOf(channel.key)
    val current = user.epgOverrides[channel.key] ?: user.epgOverrides[baseKey]
    val automatic = autoMatches[channel.key] ?: autoMatches[baseKey]
    var source by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf(channel.name) }
    var asking by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        vm.ensureEpgLists()
        onDispose { vm.releaseEpgLists(); vm.commitEpgChanges() }
    }
    if (asking) {
        MuiTextPrompt("Search guide channels", query, onDone = { query = it; asking = false }, onClose = { asking = false })
        return
    }
    val src = sources.firstOrNull { it.sourceId == source }
    if (src == null) {
        MuiMenu(
            title = stringResource(R.string.mui_assign_epg),
            subtitle = if (sources.isEmpty()) "Loading guides…" else "Pick a guide",
            onClose = onBack,
            items = sources.map { s -> MuiItem(s.name, hint = "${s.label} · ${s.channels.size} channels") { source = s.sourceId } },
        )
        return
    }
    val words = query.lowercase().split(' ').filter { it.isNotBlank() }
    val matches = remember(src, query) {
        src.channels.filter { e -> val n = (e.names + e.id).joinToString(" ").lowercase(); words.all { it in n } }.take(60)
    }
    MuiMenu(
        title = src.name,
        subtitle = "Search: $query",
        onClose = { source = null },
        wide = true,
        items = buildList {
            add(MuiItem(stringResource(R.string.mui_search), hint = stringResource(R.string.mui_change_the_words)) { asking = true })
            matches.forEach { e ->
                val inUse = current != null && current.sourceId == src.sourceId && current.xmltvId == e.id
                val autoMatch = current == null && automatic != null && automatic.sourceId == src.sourceId && automatic.xmltvId == e.id
                val tag = when {
                    inUse -> stringResource(R.string.iptv_assign_epg_tag_in_use)
                    autoMatch -> stringResource(R.string.iptv_assign_epg_tag_auto)
                    else -> null
                }
                add(MuiItem(e.displayName, hint = if (tag != null) "${e.id}  ·  $tag" else e.id, logo = e.icon, selected = inUse || autoMatch) {
                    vm.setChannelEpg(channel, src.sourceId, e.id); onDone()
                })
            }
        },
    )
}
