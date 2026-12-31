@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.nuvio.tv.livetv.mui

import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SortByAlpha
import androidx.compose.material.icons.filled.VerticalAlignBottom
import androidx.compose.material.icons.filled.VerticalAlignTop
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Subscriptions
import androidx.compose.material.icons.filled.SwapVert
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
import androidx.compose.material.icons.filled.FilterAlt
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Tune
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
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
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
 * For a menu with buttons that stay put above a long list (Assign EPG). Right in the list goes to [entry]; coming
 * back down lands on the row you were on. A list that changes while the highlight is up there (another guide's tab)
 * leaves the highlight where it is, unless [toList] says it should go into the list.
 */
internal class MuiMenuTop {
    val entry = FocusRequester()
    var focused = false
    var toList = true
    /** Right is still held after it brought the highlight up here: it doesn't run along the buttons. */
    var rightHeld = false
}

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
    /** Changing it puts the highlight on [focusIndex] again (a list that has just been worked out). */
    focusKey: Any? = null,
    /** Left / Right anywhere in the menu (tick lists: none / all). Null: Left and Right do nothing. */
    onLeft: (() -> Unit)? = null,
    onRight: (() -> Unit)? = null,
    /** Set when [header] holds buttons that stay above the list. */
    fixedTop: MuiMenuTop? = null,
) {
    BackHandler(onBack = onClose)
    MuiReturnFocusOnClose()
    if (fixedTop != null) DisposableEffect(fixedTop) { onDispose { fixedTop.focused = false; fixedTop.rightHeld = false } }
    val first = remember { FocusRequester() }
    val closeReq = remember { FocusRequester() }
    // The first item that can take the highlight, from [focusIndex] on (a heading never can).
    val startAt = (focusIndex.coerceAtLeast(0) until items.size).firstOrNull { !items[it].header }
        ?: items.indexOfFirst { !it.header }.coerceAtLeast(0)
    val listState = androidx.compose.foundation.lazy.rememberLazyListState(
        initialFirstVisibleItemIndex = (startAt - 3).coerceAtLeast(0)
    )
    // With a fixed top: the row the highlight was last on, to come back to.
    var cursor by remember { mutableStateOf(startAt) }
    // Runs again when a list that was still loading arrives (Assign EPG, Change logo), or when [focusKey] changes.
    LaunchedEffect(items.any { !it.header }, focusKey) {
        // Nothing to pick: the close button takes the highlight, so it is never left behind the menu.
        if (items.none { !it.header }) {
            if (fixedTop?.focused != true) muiTakeFocus(fixedTop?.entry ?: closeReq)
            return@LaunchedEffect
        }
        if (fixedTop != null) {
            cursor = startAt
            // The row to land on is marked as such only once the list is drawn again.
            repeat(2) { androidx.compose.runtime.withFrameNanos { } }
        }
        // On a slow TV the list is not on screen after 40 ms: keep trying until the highlight is really in the menu.
        delay(40)
        // The item to land on may be further down than the list shows: bring it into view first.
        if (listState.layoutInfo.visibleItemsInfo.none { it.index == startAt }) {
            runCatching { listState.scrollToItem((startAt - 3).coerceAtLeast(0)) }
        }
        if (fixedTop != null && fixedTop.focused && !fixedTop.toList) return@LaunchedEffect
        repeat(40) {
            if (runCatching { first.requestFocus() }.getOrDefault(false)) return@LaunchedEffect
            delay(50)
        }
    }
    val slide = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(Unit) { if (slide.value > 0f) slide.animateTo(0f, androidx.compose.animation.core.tween(170)) }
    MuiScale {
    val sideKeys = if (onLeft == null && onRight == null) Modifier else Modifier.onPreviewKeyEvent { e ->
        val left = e.key == androidx.compose.ui.input.key.Key.DirectionLeft
        val right = e.key == androidx.compose.ui.input.key.Key.DirectionRight
        if (!left && !right) return@onPreviewKeyEvent false
        if (e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0) {
            if (left) onLeft?.invoke() else onRight?.invoke()
        }
        true
    }
    Box(Modifier.fillMaxSize().background(Mui.Scrim).then(sideKeys).muiOwnsRemote(onClose)) {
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
                MuiFocusBox(Modifier.size(46.dp), shape = CircleShape, scale = 1f, requester = closeReq, onClick = onClose) { focused ->
                    Box(
                        Modifier.fillMaxSize().clip(CircleShape).background(Mui.Raised),
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Filled.Close, null, tint = Mui.Text, modifier = Modifier.size(20.dp)) }
                }
            }
            Spacer(Modifier.height(18.dp))
            if (fixedTop == null) header?.invoke() else Column(
                Modifier.onFocusChanged { fixedTop.focused = it.hasFocus }.onPreviewKeyEvent { e ->
                    if (!fixedTop.rightHeld || e.key != androidx.compose.ui.input.key.Key.DirectionRight) return@onPreviewKeyEvent false
                    val again = e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0
                    if (again || e.type == androidx.compose.ui.input.key.KeyEventType.KeyUp) fixedTop.rightHeld = false
                    !again
                }
            ) { header?.invoke() }
            val listKeys = if (fixedTop == null) Modifier else Modifier
                .onFocusChanged { if (it.hasFocus) fixedTop.toList = false }
                .onPreviewKeyEvent { e ->
                    if (e.key != androidx.compose.ui.input.key.Key.DirectionRight) return@onPreviewKeyEvent false
                    if (e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0) {
                        fixedTop.rightHeld = true
                        runCatching { fixedTop.entry.requestFocus() }
                    }
                    true
                }
                .focusProperties {
                    enter = { if (listState.layoutInfo.visibleItemsInfo.any { it.index == cursor }) first else FocusRequester.Default }
                }
                .focusGroup()
            LazyColumn(modifier = listKeys, state = listState, verticalArrangement = Arrangement.spacedBy(0.dp)) {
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
                    val shape = RoundedCornerShape(14.dp)
                    MuiFocusBox(
                        Modifier.fillMaxWidth(),
                        shape = shape, ring = false,
                        scale = 1f, fill = Mui.Raised,
                        requester = if (i == (if (fixedTop != null) cursor else startAt)) first else null,
                        onFocusChange = { on -> if (on && fixedTop != null) cursor = i },
                        onClick = it.onClick,
                    ) { focused ->
                        Row(
                            // Keep the outline inside the row so the list cannot clip it at either end.
                            Modifier.fillMaxWidth().clip(shape)
                                .then(if (focused) Modifier.border(2.5.dp, Mui.accent, shape) else Modifier)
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
                                // Two lines: other languages often need more room than the English.
                                MuiText(it.label, size = 19, weight = FontWeight.SemiBold, maxLines = 2,
                                    color = if (it.danger) Mui.Live else Mui.Text)
                                if (it.hint != null) MuiText(it.hint, size = 14, color = Mui.Dim, maxLines = 2)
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
            add(MuiItem(backLabel, hint = if (canBack) null else stringResource(R.string.mui7_already_first), icon = Icons.Filled.ChevronLeft) { if (canBack) onMove(-1) })
            add(MuiItem(forwardLabel, hint = if (canForward) null else stringResource(R.string.mui7_already_last), icon = Icons.Filled.ChevronRight) { if (canForward) onMove(1) })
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
    LaunchedEffect(Unit) { muiTakeFocus(field) }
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

private enum class ChannelSheet { MENU, RENAME, NUMBER, LOGO, EPG, ARCHIVE, INFO, SCHEDULE, COPY, COPY_SEVERAL, VISIBILITY, FIX_MATCH, REORDER }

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
    val cantReplay = stringResource(R.string.mui_guide_replay_unavailable)
    val nowMs by vm.now.collectAsState()
    val partial by vm.guideIsPartial.collectAsState()
    val menuPrograms = if (partial) {
        val generation by vm.guideGeneration.collectAsState()
        val profile by vm.activeProfileId.collectAsState()
        val settings by vm.settings.collectAsState()
        val offset = settings.epgOffsetMinutes
        var loaded by remember(profile, channel.key, generation, offset) {
            mutableStateOf(emptyList<com.nuvio.tv.livetv.model.EpgProgram>())
        }
        LaunchedEffect(profile, channel.key, generation, offset, nowMs) {
            loaded = vm.menuPrograms(channel.key, offset)
        }
        loaded
    } else vm.programs.collectAsState().value[channel.key].orEmpty()
    val upcoming = menuPrograms.firstOrNull { it.startMs > nowMs }
    when (sheet) {
        ChannelSheet.MENU -> {
            val reminded = upcoming != null && vm.userState.value.reminders.any { it.channelKey == com.nuvio.tv.livetv.model.ChannelPlacement.baseKeyOf(channel.key) && it.startMs == upcoming.startMs }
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
            fun moveToEnd(top: Boolean) {
                if (index < 0) return
                val keys = channels.map { it.key }.toMutableList()
                val k = keys.removeAt(index)
                if (top) keys.add(0, k) else keys.add(k)
                vm.saveOrder(groupId, keys)
            }
            // The Calendar's bell for the show this menu is about: follow the show, or put this movie on the Calendar.
            val bellShow = (pickedShow ?: vm.currentProgram(channel.key, nowMs) ?: upcoming)
                ?.takeIf { it.channelNameSchedule == null && !com.nuvio.tv.livetv.data.LiveTvRepository.isPlaceholderTitle(it.title) }
            val bell = com.nuvio.tv.livetv.calendar.rememberLiveBell(bellShow, channel)
            val removedRecent = stringResource(R.string.iptv_guide_removed_recent)
            MuiMenu(
                title = channel.name,
                subtitle = stringResource(R.string.iptv_repository_unnamed_channel, current.number.toString()),
                headerLogo = channel.logo,
                logoName = channel.name,
                onClose = onClose,
                items = buildList {
                    val menuContext = androidx.compose.ui.platform.LocalContext.current
                    add(MuiItem(stringResource(if (isFavorite) R.string.livetv_backups_remove_favorite else R.string.livetv_backups_add_favorite), icon = Icons.Filled.Star) { vm.toggleFavorite(channel); onClose() })
                    if (upcoming != null) {
                        add(MuiItem(stringResource(if (reminded) R.string.iptv_guide_cancel_reminder else R.string.iptv_guide_remind_me), hint = upcoming.title,
                            icon = if (reminded) Icons.Filled.NotificationsActive else Icons.Filled.Notifications) {
                            vm.toggleReminder(channel, upcoming); onClose()
                        })
                    }
                    add(MuiItem(stringResource(R.string.mui_add_to_multiview), icon = Icons.Filled.GridView) {
                        com.nuvio.tv.livetv.multiview.MultiviewQueue.addAndAnnounce(menuContext, channel.key); onClose()
                    })
                    // Records what's on now, also when the menu was opened from another show: its name says so.
                    val onNow = vm.currentProgram(channel.key, nowMs)?.title?.takeIf { !com.nuvio.tv.livetv.data.LiveTvRepository.isPlaceholderTitle(it) }
                    add(MuiItem(stringResource(R.string.mui_record), hint = onNow, icon = Icons.Filled.FiberManualRecord) { vm.toggleRecording(channel) { LiveTvNotice.show(it) }; onClose() })
                    add(MuiItem(stringResource(R.string.livetv_backups_schedule_recording), hint = stringResource(R.string.mui_schedule_hint), icon = Icons.Filled.Schedule) { sheet = ChannelSheet.SCHEDULE })
                    if (vm.canWatchFromStart(channel)) {
                        add(MuiItem(stringResource(vm.restartLabel(channel)), icon = Icons.Filled.Replay) {
                            if (vm.watchFromStart(channel)) { onClose(); onWatchFull() } else LiveTvNotice.show(cantReplay)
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
                        bell?.let { b ->
                            add(MuiItem(b.label, hint = b.value, selected = b.on, icon = if (b.on) Icons.Filled.NotificationsActive else Icons.Filled.Notifications) { b.toggle(); onClose() })
                        }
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
                    if (groupId == com.nuvio.tv.livetv.model.ChannelGroup.RECENT) {
                        add(MuiItem(stringResource(R.string.iptv_guide_remove_from_recent), icon = Icons.Filled.RemoveCircleOutline) {
                            vm.removeFromRecent(channel.key); LiveTvNotice.show(removedRecent); onClose()
                        })
                    }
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
                        add(MuiItem(String.format(stringResource(R.string.mui7_hide_group), channel.group), icon = Icons.Filled.FolderOff) { vm.hideGroup(channel.groupId); onClose() })
                        add(MuiItem(stringResource(R.string.mui7_manage_visibility), hint = stringResource(R.string.mui7_vis_ch_hint), icon = Icons.Filled.Visibility) { sheet = ChannelSheet.VISIBILITY })
                    }
                    // Both stay in the list (so the cursor never jumps); at an end the move just does nothing.
                    if (canMove) add(MuiItem(stringResource(R.string.mui_move_channel_up), hint = if (index > 0) stringResource(R.string.mui7_position_of, index + 1, channels.size) else stringResource(R.string.mui7_already_first), icon = Icons.Filled.ArrowUpward) { move(-1) })
                    if (canMove) add(MuiItem(stringResource(R.string.mui_move_channel_down), hint = if (index < channels.size - 1) stringResource(R.string.mui7_position_of, index + 1, channels.size) else stringResource(R.string.mui7_already_last), icon = Icons.Filled.ArrowDownward) { move(1) })
                    if (canMove) add(MuiItem(stringResource(R.string.mui_move_to_top), hint = if (index == 0) stringResource(R.string.mui7_already_first) else null, icon = Icons.Filled.VerticalAlignTop) { if (index > 0) moveToEnd(true) })
                    if (canMove) add(MuiItem(stringResource(R.string.mui_move_to_bottom), hint = if (index == channels.size - 1) stringResource(R.string.mui7_already_last) else null, icon = Icons.Filled.VerticalAlignBottom) { if (index < channels.size - 1) moveToEnd(false) })
                    if (canMove) add(MuiItem(stringResource(R.string.iptv_guide_reorder_channels_menu), hint = stringResource(R.string.mui_reorder_several_hint), icon = Icons.Filled.SwapVert) { sheet = ChannelSheet.REORDER })
                    if (groupId == com.nuvio.tv.livetv.model.ChannelGroup.FAVORITES || groupId.startsWith(com.nuvio.tv.livetv.model.ChannelGroup.CUSTOM_PREFIX)) {
                        add(MuiItem(stringResource(R.string.iptv_guide_sort_a_z), icon = Icons.Filled.SortByAlpha) { vm.sortListByName(groupId); onClose() })
                    }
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
            // The menu stays open while you move the channel, and its number moves with it.
            initial = (channels.firstOrNull { it.key == channel.key } ?: channel).number.toString(),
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
                ?: upcoming,
            onWatch = { onWatch(channel) }, onWatchFull = onWatchFull,
            onFindInNuvio = { p -> vm.findInNuvio(p, channel, onTitle = onOpenNuvioTitle, onSearch = onFindInNuvio) },
            onBack = { sheet = ChannelSheet.MENU }, onCloseAll = onClose,
        )
        ChannelSheet.SCHEDULE -> MuiScheduleRecording(vm, channel, onClose = { sheet = ChannelSheet.MENU })
        ChannelSheet.COPY -> MuiCopyOne(vm, channel, onBack = { sheet = ChannelSheet.MENU }, onDone = onClose)
        ChannelSheet.COPY_SEVERAL -> MuiCopySeveral(vm, channel, channels, onBack = { sheet = ChannelSheet.MENU }, onDone = onClose)
        ChannelSheet.VISIBILITY -> MuiChannelVisibility(vm, onBack = { sheet = ChannelSheet.MENU }, onDone = onClose)
        ChannelSheet.LOGO -> MuiLogoPicker(vm, channel, onBack = { sheet = ChannelSheet.MENU }, onDone = onClose)
        ChannelSheet.EPG -> MuiEpgPicker(vm, channel, channels, onBack = { sheet = ChannelSheet.MENU })
        ChannelSheet.REORDER -> {
            val shown = remember { channels }
            val groupName = remember { vm.uiState.value.groups.firstOrNull { it.id == groupId }?.title.orEmpty() }
            MuiReorderPanel(
                title = stringResource(R.string.iptv_guide_reorder_channels), subtitle = groupName,
                rows = shown.map { ReorderRow(it.key, it.name, hint = it.number.toString(), logo = it.logo) },
                startKey = channel.key, logos = true,
                moveOneHint = stringResource(R.string.iptv_guide_hint_up_down_move_channel),
                onDone = { keys ->
                    // Group duplicate channels: a station's other copies go with it.
                    if (keys != null) {
                        val ui = vm.uiState.value
                        vm.saveOrder(groupId, keys.flatMap { k -> ui.alternatives(k).map { it.key }.ifEmpty { listOf(k) } }.distinct())
                    }
                    onClose()
                },
            )
        }
        ChannelSheet.FIX_MATCH -> fixShow?.let { show ->
            com.nuvio.tv.livetv.ui.GuideFixMatch(vm, show, channel, onDone = onClose)
        }
    }
}

/**
 * Change logo, with everything the classic panel has: logos from your playlists and guides first (shown
 * straight away), then the logo libraries and TMDB; Search, a logo's address from your phone, back to
 * the channel's own logo, and which places it looks in (Sources). The logo in use is ticked.
 */
@Composable
private fun MuiLogoPicker(vm: LiveTvViewModel, channel: LiveChannel, onBack: () -> Unit, onDone: () -> Unit) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    var asking by remember { mutableStateOf(false) }
    var phoneOpen by remember { mutableStateOf(false) }
    var sourcesOpen by remember { mutableStateOf(false) }
    val settings by vm.settings.collectAsState()
    val logoSourcesOff = settings.logoSourcesOff
    // Your guides' logos come with their channel lists.
    val guideLists by vm.epgSources.collectAsState()
    var choices by remember { mutableStateOf<List<com.nuvio.tv.livetv.data.LogoChoice>?>(null) }
    var libraryLoading by remember { mutableStateOf(false) }
    LaunchedEffect(channel.key, query, logoSourcesOff, guideLists.isEmpty()) {
        // Your playlists and guides straight away; the libraries' lists may need fetching first.
        choices = null
        choices = try {
            vm.logoChoices(context, channel, query, withLibrary = false)
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { emptyList() }
        libraryLoading = true
        try {
            choices = vm.logoChoices(context, channel, query, withLibrary = true)
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { }
        libraryLoading = false
    }
    LaunchedEffect(Unit) { vm.ensureEpgLists() }
    if (asking) {
        MuiTextPrompt(
            title = stringResource(R.string.iptv_guide_search_logos),
            initial = query.ifBlank { com.nuvio.tv.livetv.ui.epgSearchSeed(channel.name) },
            hint = stringResource(R.string.iptv_guide_channel_name),
            onDone = { query = it.trim(); asking = false },
            onClose = { asking = false },
        )
        return
    }
    val picked = vm.hasPickedLogo(channel)
    val fromPlaylists = stringResource(R.string.iptv_guide_from_playlists)
    val fromGuides = stringResource(R.string.iptv_guide_from_guides)
    val tmdb = stringResource(R.string.iptv_guide_tmdb_logos)
    val libraries = stringResource(R.string.iptv_guide_logo_libraries)
    val inUseTag = stringResource(R.string.iptv_assign_epg_tag_in_use)
    val list = choices
    val emptyText = when {
        list == null -> stringResource(R.string.iptv_guide_finding_logos)
        list.isEmpty() && !libraryLoading ->
            if (query.isBlank()) stringResource(R.string.iptv_guide_no_logos_found) else stringResource(R.string.iptv_guide_no_logos_match, query)
        else -> null
    }
    val lookingText = stringResource(R.string.iptv_guide_looking_in_libraries)
    val actions = listOf(
        MuiItem(stringResource(R.string.nav_search), hint = query.ifBlank { null }, icon = Icons.Filled.Search) { asking = true },
        MuiItem(stringResource(R.string.iptv_guide_from_phone), icon = Icons.Filled.PhoneAndroid) { phoneOpen = true },
        MuiItem(stringResource(R.string.iptv_guide_its_own), selected = !picked, icon = Icons.Filled.Refresh) { vm.setChannelLogo(channel, null); onDone() },
        MuiItem(stringResource(R.string.iptv_guide_sources), icon = Icons.Filled.Tune) { sourcesOpen = true },
    )
    val items = buildList {
        addAll(actions)
        emptyText?.let { add(MuiItem(it, header = true)) }
        var lastGroup = -1
        list.orEmpty().forEach { c ->
            if (c.group != lastGroup) {
                lastGroup = c.group
                add(MuiItem(when (c.group) {
                    com.nuvio.tv.livetv.data.LogoChoice.PLAYLISTS -> fromPlaylists
                    com.nuvio.tv.livetv.data.LogoChoice.GUIDES -> fromGuides
                    com.nuvio.tv.livetv.data.LogoChoice.TMDB -> tmdb
                    else -> libraries
                }, header = true))
            }
            val inUse = c.url == channel.logo
            add(MuiItem(c.name, hint = if (inUse) "${c.from}  ·  $inUseTag" else c.from, logo = c.url, selected = inUse) {
                vm.setChannelLogo(channel, c.url); onDone()
            })
        }
        if (libraryLoading && list != null) add(MuiItem(lookingText, header = true))
    }
    MuiMenu(
        title = stringResource(R.string.iptv_guide_change_logo),
        subtitle = listOfNotNull(
            channel.name,
            stringResource(if (picked) R.string.iptv_guide_using_your_pick else R.string.iptv_guide_using_own_logo),
            query.takeIf { it.isNotBlank() }?.let { "\"$it\"" },
        ).joinToString("  ·  "),
        headerLogo = channel.logo,
        logoName = channel.name,
        onClose = onBack,
        wide = true,
        // Onto the first logo once the list is there (Up reaches Search and the other buttons).
        focusIndex = if (list.isNullOrEmpty()) 0 else actions.size,
        focusKey = list != null,
        items = items,
    )
    if (sourcesOpen) {
        com.nuvio.tv.livetv.ui.LogoSourcesDialog(
            off = logoSourcesOff.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet(),
            onToggle = { key ->
                vm.updateSettings { st ->
                    val now = st.logoSourcesOff.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
                    st.copy(logoSourcesOff = (if (key in now) now - key else now + key).sorted().joinToString(","))
                }
            },
            onDismiss = { sourcesOpen = false },
        )
    }
    if (phoneOpen) {
        com.nuvio.tv.livetv.ui.LogoFromPhoneDialog(
            channelName = channel.name,
            onDismiss = { phoneOpen = false },
            onUrl = { url -> phoneOpen = false; vm.setChannelLogo(channel, url); onDone() },
        )
    }
}

private class EpgPick(val source: com.nuvio.tv.livetv.model.EpgSourceChannels, val entry: com.nuvio.tv.livetv.model.EpgChannelEntry)

/**
 * Assign EPG, with everything the classic panel has: every guide's channels in one list (or one guide's),
 * opening on the channel in use or the closest name; Search, Unassigned only, Full scan, Unassign /
 * Automatic and a tab per guide stay above the list ([MuiEpgTop]). The top line says what the channel uses now.
 */
@Composable
private fun MuiEpgPicker(vm: LiveTvViewModel, opened: LiveChannel, channels: List<LiveChannel>, onBack: () -> Unit) {
    // Stays open after a pick (as the classic panel did): Next / Previous channel move it along the list, so
    // several channels can be assigned in a row. Back closes it.
    var channel by remember { mutableStateOf(opened) }
    val at = channels.indexOfFirst { it.key == channel.key }
    val nextCh = channels.getOrNull(at + 1).takeIf { at >= 0 }
    val prevCh = channels.getOrNull(at - 1).takeIf { at > 0 }
    val allSources by vm.epgSources.collectAsState()
    // Only the guides switched on for this channel's playlist (as in the classic Assign EPG panel).
    val sources = remember(allSources, channel.sourceId) {
        allSources.filter { it.playlistIds == null || channel.sourceId in it.playlistIds }
    }
    val listsLoading by vm.epgListsLoading.collectAsState()
    // Your pick (this spot's own, else the original's) and the automatic match, to tag the guide channel in use.
    val user by vm.userState.collectAsState()
    val autoMatches by vm.epgAutoMatches.collectAsState()
    val baseKey = com.nuvio.tv.livetv.model.ChannelPlacement.baseKeyOf(channel.key)
    val current = vm.pickedEpg(channel.key, user)
    val automatic = autoMatches[channel.key] ?: autoMatches[baseKey]
    var query by remember { mutableStateOf("") }
    var pickedGuide by remember { mutableStateOf<String?>(null) }
    // Next / Previous channel can lead to another playlist, whose guides don't include the picked one:
    // the list was empty then, with nothing to say why.
    val sourceFilter = com.nuvio.tv.livetv.ui.epgGuideFilter(pickedGuide, sources.map { it.sourceId })
    var unassignedOnly by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf(false) }
    val top = remember { MuiMenuTop() }
    DisposableEffect(Unit) {
        vm.ensureEpgLists()
        onDispose { vm.releaseEpgLists(); vm.commitEpgChanges() }
    }
    // Worked out away from the screen: guides can hold tens of thousands of channels.
    val ready by produceState<Pair<List<EpgPick>, Int>?>(null, sources, query, sourceFilter, unassignedOnly, current, channel.key) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            val words = query.lowercase().split(' ').filter { it.isNotBlank() }
            val rows = sources.asSequence()
                .filter { sourceFilter == null || it.sourceId == sourceFilter }
                .flatMap { src ->
                    src.channels.asSequence()
                        .filter { e ->
                            // Unassigned: guide channels not feeding any playlist channel yet (this channel's own pick stays).
                            !unassignedOnly || e.id !in src.usedIds ||
                                (current != null && current.sourceId == src.sourceId && current.xmltvId == e.id)
                        }
                        .map { EpgPick(src, it) }
                }
                .filter { r -> words.isEmpty() || (r.entry.names + r.entry.id).joinToString(" ").lowercase().let { h -> words.all { it in h } } }
                .map { it to it.entry.displayName.lowercase() }
                .sortedWith(compareBy<Pair<EpgPick, String>>({ it.second }, { it.first.source.label }))
                .map { it.first }
                .toList()
            // Where it opens: the channel in use, else the closest name, else where the name would be.
            val anchor = (current ?: automatic)?.let { a -> rows.indexOfFirst { it.source.sourceId == a.sourceId && it.entry.id == a.xmltvId } }?.takeIf { it >= 0 }
                ?: com.nuvio.tv.livetv.ui.epgClosestRow(rows.map { it.entry }, channel.name, channel.tvgName)
                ?: com.nuvio.tv.livetv.ui.epgSearchSeed(channel.name).lowercase().let { key ->
                    rows.indexOfFirst { it.entry.displayName.lowercase() >= key }.takeIf { it >= 0 } ?: (rows.size - 1).coerceAtLeast(0)
                }
            rows to anchor
        }
    }
    if (asking) {
        MuiTextPrompt(
            title = stringResource(R.string.iptv_guide_search_guide_channels),
            initial = query.ifBlank { com.nuvio.tv.livetv.ui.epgSearchSeed(channel.name) },
            hint = stringResource(R.string.iptv_guide_channel_name_or_id),
            onDone = { query = it.trim(); asking = false },
            onClose = { asking = false },
        )
        return
    }
    // What the channel uses now: your pick, or the automatic match.
    val using = if (current?.isNone == true) stringResource(R.string.iptv_guide_epg_unassigned_none) else (current ?: automatic)?.let { a ->
        val src = sources.firstOrNull { it.sourceId == a.sourceId }
        val name = src?.channels?.firstOrNull { it.id == a.xmltvId }?.displayName
        val shown = if (name != null && name != a.xmltvId) "$name · ${a.xmltvId}" else a.xmltvId
        if (current != null) {
            if (src != null) stringResource(R.string.iptv_guide_epg_assigned_source, shown, src.label) else stringResource(R.string.iptv_guide_epg_assigned, shown)
        } else {
            if (src != null) stringResource(R.string.iptv_guide_epg_automatic_source, shown, src.label) else stringResource(R.string.iptv_guide_epg_automatic, shown)
        }
    } ?: stringResource(R.string.iptv_guide_epg_automatic_none)
    val rows = ready?.first.orEmpty()
    val emptyText = if (rows.isNotEmpty()) null else stringResource(when {
        listsLoading && sources.isEmpty() -> R.string.iptv_guide_guides_loading
        ready == null && sources.isNotEmpty() -> R.string.iptv_guide_loading_guide_channels
        sources.isEmpty() -> R.string.iptv_guide_no_guides_loaded
        else -> R.string.iptv_guide_no_guide_channels_match
    })
    val inUseTag = stringResource(R.string.iptv_assign_epg_tag_in_use)
    val autoTag = stringResource(R.string.iptv_assign_epg_tag_auto)
    val items = remember(rows, current, automatic, emptyText, query, sourceFilter, unassignedOnly, sources, channel.key) {
        buildList {
            emptyText?.let { add(MuiItem(it, header = true)) }
            rows.forEach { r ->
                val e = r.entry
                val inUse = current != null && current.sourceId == r.source.sourceId && current.xmltvId == e.id
                val autoMatch = current == null && automatic != null && automatic.sourceId == r.source.sourceId && automatic.xmltvId == e.id
                val tag = when { inUse -> inUseTag; autoMatch -> autoTag; else -> null }
                val hint = listOfNotNull(e.id, r.source.label, tag).joinToString("  ·  ")
                add(MuiItem(e.displayName, hint = hint, logo = e.icon, selected = inUse || autoMatch) {
                    vm.setChannelEpg(channel, r.source.sourceId, e.id)
                })
            }
        }
    }
    MuiMenu(
        title = stringResource(R.string.iptv_guide_assign_epg),
        subtitle = listOfNotNull(
            channel.name,
            using,
            stringResource(R.string.iptv_guide_unassigned_channels).takeIf { unassignedOnly },
            stringResource(R.string.iptv_guide_reading_guide_lists).takeIf { listsLoading },
        ).joinToString("  ·  "),
        onClose = onBack,
        wide = true,
        // Onto the channel in use (or the closest name) once the list is worked out.
        focusIndex = if (rows.isEmpty()) 0 else ready?.second ?: 0,
        focusKey = ready,
        items = items,
        fixedTop = top,
        header = {
            MuiEpgTop(
                top = top,
                query = query,
                unassignedOnly = unassignedOnly,
                unassigned = current?.isNone == true,
                guides = sources,
                guide = sourceFilter,
                canNext = nextCh != null,
                canPrevious = prevCh != null,
                onSearch = { top.toList = true; asking = true },
                onUnassignedOnly = { top.toList = false; unassignedOnly = !unassignedOnly },
                onFullScan = { vm.fullEpgScan() },
                onUnassign = { top.toList = false; vm.unassignChannelEpg(channel) },
                onNext = { nextCh?.let { top.toList = true; channel = it } },
                onPrevious = { prevCh?.let { top.toList = true; channel = it } },
                onGuide = { top.toList = false; pickedGuide = it },
            )
        },
    )
}

/**
 * Above Assign EPG's list, always in sight: the round buttons (Search first), and a tab for each guide when there
 * is more than one.
 */
@Composable
private fun MuiEpgTop(
    top: MuiMenuTop,
    query: String,
    unassignedOnly: Boolean,
    unassigned: Boolean,
    guides: List<com.nuvio.tv.livetv.model.EpgSourceChannels>,
    guide: String?,
    canNext: Boolean,
    canPrevious: Boolean,
    onSearch: () -> Unit,
    onUnassignedOnly: () -> Unit,
    onFullScan: () -> Unit,
    onUnassign: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onGuide: (String?) -> Unit,
) {
    val picked = remember { FocusRequester() }
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        MuiTopRound(
            Icons.Filled.Search, if (query.isBlank()) stringResource(R.string.nav_search) else "\"$query\"",
            selected = query.isNotBlank(), showName = query.isNotBlank(), modifier = Modifier.widthIn(max = 260.dp),
            requester = top.entry, off = Mui.Raised, onClick = onSearch,
        )
        MuiTopRound(Icons.Filled.FilterAlt, stringResource(R.string.iptv_guide_unassigned), selected = unassignedOnly, off = Mui.Raised, onClick = onUnassignedOnly)
        MuiTopRound(Icons.Filled.Refresh, stringResource(R.string.iptv_guide_full_scan), off = Mui.Raised, onClick = onFullScan)
        MuiTopRound(
            Icons.Filled.LinkOff, stringResource(if (unassigned) R.string.iptv_settings_automatic else R.string.iptv_guide_unassign),
            off = Mui.Raised, onClick = onUnassign,
        )
        // Both stay at the ends of the list (the button under the highlight never goes away); there they do nothing.
        if (canNext || canPrevious) {
            MuiTopRound(Icons.Filled.ArrowDownward, stringResource(R.string.remote_action_next_channel), off = Mui.Raised, onClick = onNext)
            MuiTopRound(Icons.Filled.ArrowUpward, stringResource(R.string.remote_action_previous_channel), off = Mui.Raised, onClick = onPrevious)
        }
    }
    if (guides.size > 1) {
        Spacer(Modifier.height(8.dp))
        Row(
            Modifier.fillMaxWidth().muiEdgeFade(start = 0.dp, end = muiFade(small = true))
                .focusProperties { enter = { picked } }.focusGroup()
                .horizontalScroll(rememberScrollState()).padding(start = 6.dp, end = 28.dp, top = 7.dp, bottom = 7.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            MuiPill(
                stringResource(R.string.iptv_guide_all_guides), selected = guide == null, requester = if (guide == null) picked else null,
                height = 40.dp, off = Mui.Raised, onClick = { onGuide(null) },
            )
            guides.forEachIndexed { i, g ->
                androidx.compose.runtime.key(g.sourceId) {
                    MuiPill(
                        "${g.name} (${g.channels.size})", selected = guide == g.sourceId, requester = if (guide == g.sourceId) picked else null,
                        // Right on the last tab stays there (it would go up to the close button).
                        modifier = Modifier.widthIn(max = 340.dp)
                            .then(if (i == guides.lastIndex) Modifier.focusProperties { right = FocusRequester.Cancel } else Modifier),
                        height = 40.dp, off = Mui.Raised, onClick = { onGuide(g.sourceId) },
                    )
                }
            }
        }
    }
    Spacer(Modifier.height(8.dp))
    Box(Modifier.fillMaxWidth().height(1.dp).background(Mui.Line))
    Spacer(Modifier.height(8.dp))
}
