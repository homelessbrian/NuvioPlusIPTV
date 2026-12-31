@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.nuvio.tv.livetv.mui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.tv.R
import com.nuvio.tv.livetv.model.EpgProgram
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.LiveSubtitleAppearance
import com.nuvio.tv.livetv.record.LiveTvNotice
import com.nuvio.tv.livetv.sports.ChannelPickerDialog
import com.nuvio.tv.livetv.sports.LeagueNetwork
import com.nuvio.tv.livetv.sports.LeagueNetworks
import com.nuvio.tv.livetv.sports.NetworkTile
import com.nuvio.tv.livetv.sports.SportsSettings
import com.nuvio.tv.livetv.sports.SportsViewModel
import com.nuvio.tv.livetv.ui.LivePlayerSurface
import com.nuvio.tv.livetv.ui.formatClock
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** The network described beside the list: the highlighted one, or the one playing until a row has been highlighted. */
internal fun <T> networkShown(networks: List<T>, focusedId: String?, playing: T?, id: (T) -> String): T? =
    networks.firstOrNull { id(it) == focusedId } ?: playing

/*
 * League Networks in the Modern Interface (board 5): each league's own channel as a row (its mark,
 * the network's name, what's on now and next, PLAYING on the one in the window); on the right the
 * video window and what's on it. OK plays a network in the window (OK again: full screen; with the
 * window off in Sports settings, OK goes full screen straight away). Hold OK: watch full screen,
 * its other copies, pick a different channel, or back to automatic. A network not found in your
 * playlists: OK picks its channel by hand. Same data and choices as the classic page.
 */
@Composable
internal fun MuiLeagueNetworks(
    vm: SportsViewModel,
    settings: SportsSettings,
    now: Long,
    use24h: Boolean,
    onWatchFull: (LiveChannel) -> Unit,
    onMenu: (NetworkTile) -> Unit,
    onPick: (LeagueNetwork) -> Unit,
) {
    val found by vm.repo.leagueNetworks.collectAsStateWithLifecycle()
    val hasChannels by vm.hasChannels.collectAsStateWithLifecycle()
    val playingKey by vm.playingKey.collectAsStateWithLifecycle()
    val byKey = remember(found, settings.leagueNetworkChannels) {
        val wanted = settings.leagueNetworkChannels.values.toSet()
        if (wanted.isEmpty()) emptyMap() else vm.repo.channelsForPicker().filter { it.key in wanted }.associateBy { it.key }
    }
    val tiles = remember(found, settings, byKey) { LeagueNetworks.tiles(found, settings, byKey) }
    val leadKeys = remember(tiles) { tiles.mapNotNull { it.lead?.key }.toSet() }
    var guide by remember { mutableStateOf<Map<String, Pair<EpgProgram?, EpgProgram?>>>(emptyMap()) }
    LaunchedEffect(leadKeys, now / 300_000L) { guide = runCatching { vm.repo.nowAndNext(leadKeys) }.getOrDefault(guide) }

    val videoOn = settings.videoWindow && hasChannels
    var focusedId by remember { mutableStateOf<String?>(null) }
    val playingTile = tiles.firstOrNull { t -> playingKey != null && (t.lead?.key == playingKey || t.others.any { it.key == playingKey }) }

    fun play(t: NetworkTile) {
        val lead = t.lead
        when {
            lead == null -> onPick(t.network)
            !videoOn || playingKey == lead.key -> onWatchFull(lead)
            else -> vm.playChannelHere(lead)
        }
    }

    // Found networks first; a network that isn't in your playlists keeps its row (OK picks one).
    val ordered = remember(tiles) { tiles.sortedBy { it.lead == null } }
    Row(Modifier.fillMaxSize().padding(end = 40.dp, bottom = 24.dp)) {
        LazyColumn(
            Modifier.width(if (videoOn) 560.dp else 760.dp).fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(top = 4.dp, bottom = 40.dp, start = 4.dp, end = 4.dp),
        ) {
            items(ordered, key = { it.network.id }) { t ->
                NetworkRow(t, guide[t.lead?.key], now, use24h, playing = videoOn && playingTile === t,
                    onFocus = { focusedId = t.network.id },
                    onLong = { if (t.lead == null) onPick(t.network) else onMenu(t) },
                    onClick = { play(t) })
            }
        }
        Spacer(Modifier.width(28.dp))
        val shown = networkShown(ordered, focusedId, playingTile) { it.network.id }
        Column(Modifier.weight(1f).fillMaxHeight().padding(top = 4.dp)) {
            if (videoOn) {
                MuiSportsVideo(vm, Modifier.fillMaxWidth().aspectRatio(16f / 9f))
                Spacer(Modifier.height(16.dp))
            }
            shown?.let { t ->
                val p = guide[t.lead?.key]
                MuiText(t.network.name, size = 16, color = Mui.Dim)
                p?.first?.let { cur ->
                    MuiText(cur.title, size = 24, strong = true, maxLines = 2, modifier = Modifier.padding(top = 4.dp))
                    val times = "${formatClock(cur.startMs, use24h)} – ${formatClock(cur.stopMs, use24h)}"
                    val next = p.second?.let { n -> stringResource(R.string.msp_next_at, n.title, formatClock(n.startMs, use24h)) }
                    MuiText(listOfNotNull(times, next).joinToString(" · "), size = 15, color = Mui.Dim, maxLines = 2, modifier = Modifier.padding(top = 4.dp))
                }
                Spacer(Modifier.height(14.dp))
                val lead = t.lead
                if (lead == null) Hint(stringResource(R.string.msp_not_in_playlists))
                else {
                    Hint(if (videoOn && playingKey != lead.key) stringResource(R.string.msp_ok_play_here) else stringResource(R.string.msp_ok_full_screen))
                    Hint(stringResource(R.string.msp_hold_ok_networks))
                }
            }
        }
    }

}

/**
 * Pick a channel for a league network (OK on a network that isn't in your playlists, or "Pick a different channel").
 * Drawn by the Sports screen itself, like its other pop-ups.
 */
@Composable
internal fun MuiNetworkPicker(net: LeagueNetwork, vm: SportsViewModel, onClose: () -> Unit) {
    val ctx = LocalContext.current
    ChannelPickerDialog(
        title = stringResource(R.string.iptv_sports_pick_channel_for_game, net.name),
        initial = net.name,
        viewModel = vm,
        onPick = { ch ->
            vm.repo.pickLeagueNetwork(net.id, ch.key)
            LiveTvNotice.show(ctx.getString(R.string.iptv_sports_network_saved_uses, net.name, ch.name))
            onClose()
        },
        onDismiss = onClose,
    )
}

@Composable
private fun Hint(text: String) {
    MuiText(text, size = 14, color = Mui.Dim, modifier = Modifier.padding(top = 4.dp))
}

@Composable
private fun NetworkRow(
    t: NetworkTile, p: Pair<EpgProgram?, EpgProgram?>?, now: Long, use24h: Boolean, playing: Boolean,
    onFocus: () -> Unit, onLong: () -> Unit, onClick: () -> Unit,
) {
    val lead = t.lead
    val line = when {
        lead == null -> stringResource(R.string.msp_not_in_playlists)
        p?.first != null -> listOfNotNull(stringResource(R.string.msp_now, p.first!!.title), p.second?.let { stringResource(R.string.iptv_sports_next_game, it.title) }).joinToString(" · ")
        p?.second != null -> stringResource(R.string.msp_next_at, p.second!!.title, formatClock(p.second!!.startMs, use24h))
        else -> stringResource(R.string.msp_no_guide)
    }
    MuiFocusBox(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), scale = 1f, fill = Mui.Focus,
        onFocusChange = { if (it) onFocus() }, onLong = onLong, onClick = onClick) { focused ->
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(if (focused) Color.Transparent else Mui.Card)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(46.dp).clip(CircleShape).background(Color(t.network.color).copy(alpha = if (lead == null) 0.45f else 1f)),
                contentAlignment = Alignment.Center,
            ) { MuiText(t.network.mark, size = 13, strong = true) }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                MuiText(t.network.name, size = 19, strong = true, color = if (lead == null && !focused) Mui.Dim else Mui.Text)
                Row(Modifier.padding(top = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (p?.first != null) { Box(Modifier.size(7.dp).clip(CircleShape).background(Mui.Live)); Spacer(Modifier.width(7.dp)) }
                    MuiText(line, size = 15, color = Mui.Dim, modifier = Modifier.weight(1f, fill = false))
                }
            }
            if (t.others.isNotEmpty()) {
                Spacer(Modifier.width(8.dp))
                MuiText(stringResource(R.string.iptv_sports_network_plus_more, t.others.size), size = 13, color = Mui.Dim)
            }
            if (playing) {
                Spacer(Modifier.width(10.dp))
                MuiText(stringResource(R.string.iptv_search_tag_playing), size = 12, strong = true, color = Mui.onAccent,
                    modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(Mui.accent).padding(horizontal = 8.dp, vertical = 3.dp))
            }
        }
    }
}

/**
 * Hold OK on a network: watch it full screen, use one of its other copies, pick a channel, or back to automatic.
 * Drawn by the Sports screen itself (inside the page it got no room and still took the remote).
 */
@Composable
internal fun MuiNetworkMenu(t: NetworkTile, vm: SportsViewModel, onWatchFull: (LiveChannel) -> Unit, onPick: () -> Unit, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val lead = t.lead ?: return
    val net = t.network
    MuiMenu(
        title = net.name,
        subtitle = listOf(lead.name, lead.sourceName).filter { it.isNotBlank() }.joinToString(" · "),
        headerLogo = lead.logo, logoName = net.name,
        onClose = onClose,
        items = buildList {
            add(MuiItem(stringResource(R.string.iptv_guide_watch_full_screen), icon = Icons.Filled.Fullscreen) { onClose(); onWatchFull(lead) })
            if (t.others.isNotEmpty()) {
                add(MuiItem(stringResource(R.string.msp_other_copies), header = true))
                t.others.forEach { ch ->
                    add(MuiItem(ch.name, hint = listOf(ch.sourceName, ch.group).filter { it.isNotBlank() }.joinToString(" · "), logo = ch.logo ?: "") {
                        vm.repo.pickLeagueNetwork(net.id, ch.key)
                        LiveTvNotice.show(ctx.getString(R.string.iptv_sports_network_saved_uses, net.name, ch.name))
                        onClose()
                    })
                }
            }
            add(MuiItem(stringResource(R.string.iptv_sports_network_pick_different_channel), icon = Icons.Filled.Search) { onPick() })
            if (t.picked) add(MuiItem(stringResource(R.string.msp_back_to_automatic), icon = Icons.Filled.Refresh) {
                vm.repo.resetLeagueNetwork(net.id)
                LiveTvNotice.show(ctx.getString(R.string.iptv_sports_network_automatic_again, net.name))
                onClose()
            })
        },
    )
}

/**
 * The Sports video window: the shared Live TV player drawn here while the page shows it (the same
 * player and lease as the classic Sports page's window), black when nothing plays.
 */
@Composable
internal fun MuiSportsVideo(vm: SportsViewModel, modifier: Modifier) {
    val lifecycleOwner = LocalLifecycleOwner.current
    var playerRef by remember { mutableStateOf<androidx.media3.common.Player?>(null) }
    DisposableEffect(lifecycleOwner) {
        var attached: androidx.media3.common.Player? = vm.attachPlayer()
        fun bind() {
            if (attached !== vm.player) { vm.detachPlayer(); attached = vm.attachPlayer() }
            playerRef = attached
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> bind()
                Lifecycle.Event.ON_PAUSE -> playerRef = null
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) bind()
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            vm.detachPlayer()
            playerRef = null
        }
    }
    // Going to Home from here keeps this channel playing there. Run again on each resume: coming back from
    // full screen, the Guide's own offer is withdrawn as it closes.
    val keepOnHome by remember(vm) { vm.liveSettings.map { it.keepLiveOnHome }.distinctUntilChanged() }
        .collectAsStateWithLifecycle(initialValue = false)
    val windowChannel by vm.windowChannelState.collectAsStateWithLifecycle()
    val profile by vm.profile.collectAsStateWithLifecycle()
    LifecycleResumeEffect(keepOnHome, windowChannel, profile) {
        vm.offerWindowToHome(keepOnHome)
        onPauseOrDispose { }
    }
    val playingNow by vm.playingNow.collectAsStateWithLifecycle()
    com.nuvio.tv.livetv.ui.KeepScreenAwake(playingNow)
    val subtitleAppearance by remember(vm) { vm.liveSettings.map { it.subtitleAppearance }.distinctUntilChanged() }
        .collectAsStateWithLifecycle(initialValue = LiveSubtitleAppearance())
    val radius = with(androidx.compose.ui.platform.LocalDensity.current) { 18.dp.toPx() }
    Box(modifier.clip(RoundedCornerShape(18.dp)).background(Color.Black)) {
        LivePlayerSurface(player = playerRef, subtitleAppearance = subtitleAppearance, useSurfaceView = true, modifier = Modifier.fillMaxSize(),
            onAttached = { vm.onSurfaceAttached() }, cornerRadiusPx = radius,
            channelChanging = com.nuvio.tv.livetv.ui.rememberChannelChanging(vm.windowPlayback))
        Box(Modifier.align(Alignment.Center)) { com.nuvio.tv.livetv.sports.SportsWindowMessage(vm) }
    }
}
