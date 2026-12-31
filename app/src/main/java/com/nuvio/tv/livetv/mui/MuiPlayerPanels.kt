package com.nuvio.tv.livetv.mui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Tv
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.player.ChannelAudioSync
import com.nuvio.tv.livetv.player.LivePlaybackState
import com.nuvio.tv.livetv.record.LiveTvNotice
import com.nuvio.tv.livetv.ui.LiveTvViewModel

// Made once: making a pattern is slow, and these were made again on every call.
private val COPY_4K = Regex("\\b(4K|UHD)\\b")
private val COPY_FHD = Regex("\\bFHD\\b")
private val COPY_HD = Regex("\\bHD\\b")
private val COPY_SD = Regex("\\bSD\\b")

/** The player's side sheets besides the channel list. Each is a plain menu with its own icons. */
internal enum class PlayerSheet { GEAR, SUBS, RECORD_UNTIL, SLEEP, INFO, SYNC, BACKUPS, QUICK }

/** The sheets that open from the gear sheet go back to it; the others close. */
internal fun PlayerSheet.parent(): PlayerSheet? = when (this) {
    PlayerSheet.SUBS, PlayerSheet.RECORD_UNTIL, PlayerSheet.SLEEP, PlayerSheet.INFO, PlayerSheet.SYNC -> PlayerSheet.GEAR
    else -> null
}

@Composable
internal fun MuiPlayerSheet(
    sheet: PlayerSheet,
    vm: LiveTvViewModel,
    channel: LiveChannel,
    pb: LivePlaybackState,
    isFavorite: Boolean,
    open: (PlayerSheet?) -> Unit,
    onAudio: () -> Unit,
    onOptions: () -> Unit,
    onPickChannel: (LiveChannel) -> Unit,
    /** A highlight, recap or trailer, not a live channel: no record, favorite, multiview or channel options. */
    isVideo: Boolean = false,
) {
    val back: () -> Unit = { open(sheet.parent()) }
    val close: () -> Unit = { open(null) }
    when (sheet) {
        PlayerSheet.GEAR -> {
            val recording = remember(channel.key, pb.isPlaying) { vm.recorder.activeFor(channel.key) != null }
            val subsOn = remember(channel.key, pb.isPlaying) { runCatching { vm.playback.captionsOn() }.getOrDefault(false) }
            val audioTracks = remember(channel.key, pb.isPlaying) { runCatching { vm.playback.audioTracks() }.getOrDefault(emptyList()) }
            val sleepAt by vm.sleepAtMs.collectAsState()
            val noLangs = stringResource(R.string.mui7_no_other_langs)
            val cannotReplay = stringResource(R.string.mui7_cannot_replay)
            val hiddenNotice = stringResource(R.string.iptv_code_channel_hidden)
            val previous = remember(channel.key) { vm.previousChannel()?.takeIf { it.key != channel.key } }
            val audioHint = runCatching { vm.playback.audioLabel() }.getOrNull()
            val first = remember { androidx.compose.ui.focus.FocusRequester() }
            androidx.compose.runtime.LaunchedEffect(Unit) { kotlinx.coroutines.delay(60); runCatching { first.requestFocus() } }
            MuiSidePanel(title = stringResource(R.string.mui7_gear_title), subtitle = channel.name, onClose = close) {
                androidx.compose.foundation.layout.Row(
                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp),
                    modifier = androidx.compose.ui.Modifier.fillMaxWidth(),
                ) {
                    if (isVideo) {
                        MuiGearTile(Icons.Filled.Replay, stringResource(R.string.iptv_code_replay_video), modifier = androidx.compose.ui.Modifier.weight(1f), requester = first) {
                            vm.playback.seekToMs(0); close()
                        }
                        MuiGearTile(Icons.Filled.Headphones, stringResource(R.string.mpb_audio), modifier = androidx.compose.ui.Modifier.weight(1f), value = audioHint) {
                            if (audioTracks.size > 1) onAudio() else LiveTvNotice.show(noLangs)
                        }
                        MuiGearTile(Icons.Filled.ClosedCaption, stringResource(R.string.mui7_subtitles), modifier = androidx.compose.ui.Modifier.weight(1f),
                            value = stringResource(if (subsOn) R.string.mui7_on else R.string.mui7_subs_off), active = subsOn) { open(PlayerSheet.SUBS) }
                    } else {
                        MuiGearTile(
                            if (recording) Icons.Filled.Stop else Icons.Filled.FiberManualRecord,
                            stringResource(if (recording) R.string.mui7_stop_recording else R.string.mui_record),
                            modifier = androidx.compose.ui.Modifier.weight(1f), value = if (recording) stringResource(R.string.mpb_recording) else null, active = recording, requester = first,
                        ) { vm.toggleRecording(channel) { LiveTvNotice.show(it) }; close() }
                        MuiGearTile(Icons.Filled.Headphones, stringResource(R.string.mpb_audio), modifier = androidx.compose.ui.Modifier.weight(1f), value = audioHint) {
                            if (audioTracks.size > 1) onAudio() else LiveTvNotice.show(noLangs)
                        }
                        MuiGearTile(Icons.Filled.ClosedCaption, stringResource(R.string.mui7_subtitles), modifier = androidx.compose.ui.Modifier.weight(1f),
                            value = stringResource(if (subsOn) R.string.mui7_on else R.string.mui7_subs_off), active = subsOn) { open(PlayerSheet.SUBS) }
                        MuiGearTile(if (isFavorite) Icons.Filled.Star else Icons.Filled.StarBorder, stringResource(R.string.mui7_favorite),
                            modifier = androidx.compose.ui.Modifier.weight(1f), value = if (isFavorite) stringResource(R.string.iptv_addon_pick_added) else null, active = isFavorite) { vm.toggleFavorite(channel); close() }
                    }
                }
                androidx.compose.foundation.layout.Spacer(androidx.compose.ui.Modifier.height(14.dp))
                val sleepHint = sleepAt?.let { m -> "${((m - System.currentTimeMillis()) / 60_000L + 1).coerceAtLeast(1)} min" }
                val syncMs = ChannelAudioSync.ms(channel.key)
                MuiGearGrid(buildList<@Composable (androidx.compose.ui.Modifier) -> Unit> {
                    if (isVideo) {
                        add { m -> MuiGearButton(Icons.Filled.Bedtime, stringResource(R.string.mui7_sleep), m, hint = sleepHint) { open(PlayerSheet.SLEEP) } }
                        add { m -> MuiGearButton(Icons.Filled.Refresh, stringResource(R.string.iptv_code_reload_video), m) { vm.playback.retry(); close() } }
                    } else {
                        if (vm.canWatchFromStart(channel)) add { m -> MuiGearButton(Icons.Filled.Replay, stringResource(vm.restartLabel(channel)), m) {
                            if (vm.watchFromStart(channel)) close() else LiveTvNotice.show(cannotReplay)
                        } }
                        add { m -> val gearContext = androidx.compose.ui.platform.LocalContext.current; MuiGearButton(Icons.Filled.GridView, stringResource(R.string.mui_add_to_multiview), m) {
                            com.nuvio.tv.livetv.multiview.MultiviewQueue.addAndAnnounce(gearContext, channel.key); close()
                        } }
                        if (!recording) add { m -> MuiGearButton(Icons.Filled.Timer, stringResource(R.string.mui7_record_until), m) { open(PlayerSheet.RECORD_UNTIL) } }
                        add { m -> MuiGearButton(Icons.Filled.Bedtime, stringResource(R.string.mui7_sleep), m, hint = sleepHint) { open(PlayerSheet.SLEEP) } }
                        if (previous != null) add { m -> MuiGearButton(Icons.Filled.History, stringResource(R.string.iptv_gear_previous_channel), m, hint = previous.name) { onPickChannel(previous) } }
                        add { m -> MuiGearButton(Icons.Filled.GraphicEq, stringResource(R.string.mui7_audio_sync), m, hint = if (syncMs == 0) null else "$syncMs ms") { open(PlayerSheet.SYNC) } }
                        add { m -> MuiGearButton(Icons.Filled.Info, stringResource(R.string.mui7_stream_info), m) { open(PlayerSheet.INFO) } }
                        add { m -> MuiGearButton(Icons.Filled.Refresh, stringResource(R.string.iptv_gear_reload_stream), m) { vm.playback.retry(); close() } }
                        add { m -> MuiGearButton(Icons.Filled.VisibilityOff, stringResource(R.string.mpb_hide_channel), m) { vm.hideChannel(channel); LiveTvNotice.show(hiddenNotice); close() } }
                        add { m -> MuiGearButton(Icons.Filled.MoreHoriz, stringResource(R.string.mui_channel_options), m) { onOptions() } }
                    }
                })
            }
        }
        PlayerSheet.SUBS -> {
            val opts = remember(channel.key) { runCatching { vm.playback.subtitleTracks() }.getOrDefault(emptyList()) }
            val off = stringResource(R.string.mui7_subs_off)
            MuiMenu(
                title = stringResource(R.string.mui7_subtitles), subtitle = channel.name, onClose = back,
                items = if (opts.isEmpty()) listOf(MuiItem(stringResource(R.string.mui7_subs_none), header = true)) else buildList {
                    add(MuiItem(off, selected = opts.none { it.selected }, icon = Icons.Filled.ClosedCaption) { vm.playback.pickSubtitle(null); close() })
                    opts.forEach { o -> add(MuiItem(o.label, selected = o.selected, icon = Icons.Filled.Check.takeIf { o.selected } ?: Icons.Filled.ClosedCaption) { vm.playback.pickSubtitle(o); close() }) }
                },
            )
        }
        PlayerSheet.RECORD_UNTIL -> {
            val untilEnd = vm.showEndStopMs(channel)
            MuiMenu(
                title = stringResource(R.string.mui7_record_until), subtitle = channel.name, onClose = back,
                items = buildList {
                    if (untilEnd != null) add(MuiItem(stringResource(R.string.mui7_until_end), icon = Icons.Filled.FiberManualRecord) { vm.startRecording(channel, untilEnd) { LiveTvNotice.show(it) }; close() })
                    listOf(30, 60, 90, 120, 180).forEach { m ->
                        add(MuiItem(if (m % 60 == 0 && m > 60) String.format(stringResource(R.string.mui7_until_hours), m / 60) else String.format(stringResource(R.string.mui7_until_min), m), icon = Icons.Filled.Timer) {
                            vm.startRecording(channel, System.currentTimeMillis() + m * 60_000L) { LiveTvNotice.show(it) }; close()
                        })
                    }
                },
            )
        }
        PlayerSheet.SLEEP -> {
            val sleepContext = androidx.compose.ui.platform.LocalContext.current
            MuiMenu(
            title = stringResource(R.string.mui7_sleep), subtitle = channel.name, onClose = back,
            items = buildList {
                add(MuiItem(stringResource(R.string.mui7_sleep_off), icon = Icons.Filled.Bedtime) { vm.setSleepTimer(null); LiveTvNotice.show(sleepContext.getString(R.string.iptv_player_sleep_timer_off)); close() })
                listOf(15, 30, 45, 60, 90, 120).forEach { m ->
                    add(MuiItem(String.format(stringResource(R.string.mui7_sleep_min), m), icon = Icons.Filled.Timer) { vm.setSleepTimer(m); LiveTvNotice.show(sleepContext.getString(R.string.iptv_player_sleep_timer_set, m)); close() })
                }
            },
        )
        }
        PlayerSheet.SYNC -> {
            // Stays open while you press OK, so a few presses reach the right delay.
            val values by ChannelAudioSync.values.collectAsState()
            val ms = values[channel.key] ?: 0
            MuiMenu(
                title = stringResource(R.string.mui7_audio_sync), subtitle = String.format(stringResource(R.string.mui7_sync_now), ms), onClose = back,
                items = listOf(
                    MuiItem(stringResource(R.string.mui7_sync_earlier), icon = Icons.Filled.FastForward) { ChannelAudioSync.set(channel.key, ms - ChannelAudioSync.STEP_MS) },
                    MuiItem(stringResource(R.string.mui7_sync_later), icon = Icons.Filled.History) { ChannelAudioSync.set(channel.key, ms + ChannelAudioSync.STEP_MS) },
                    MuiItem(stringResource(R.string.mui7_sync_reset), icon = Icons.Filled.Check) { ChannelAudioSync.set(channel.key, 0) },
                ),
            )
        }
        PlayerSheet.INFO -> {
            val rowsContext = androidx.compose.ui.platform.LocalContext.current
            val rows = remember(channel.key, pb.videoHeight) { streamRows(rowsContext, vm, channel, pb) }
            MuiMenu(
                title = stringResource(R.string.mui7_stream_info), subtitle = channel.name, onClose = back,
                items = rows.map { (k, v) -> MuiItem(k, hint = v) {} } + MuiItem(stringResource(R.string.mui7_close), icon = Icons.Filled.Check) { back() },
            )
        }
        PlayerSheet.BACKUPS -> {
            val feeds = remember(channel.key) { vm.backupsFor(channel) }
            val playing = stringResource(R.string.mui7_backup_playing)
            val otherQuality = stringResource(R.string.livetv_backups_quality_other)
            // The copies grouped by quality (FHD / HD / SD / other), the one playing marked. With copies
            // from several countries, grouped by country instead, best quality first in each.
            val countryName = com.nuvio.tv.livetv.ui.countryNames()
            val groups = remember(feeds, countryName) {
                val countries = vm.copyCountries(feeds)
                fun rank(c: LiveChannel) = QUALITY_ORDER.indexOf(backupQuality(c.name)).let { i -> if (i < 0) QUALITY_ORDER.size else i }
                if (feeds.map { countries[it.key].orEmpty() }.distinct().size > 1) {
                    feeds.withIndex().groupBy { countryName(countries[it.value.key].orEmpty()) }
                        .toList().map { (title, rows) -> title to rows.sortedBy { rank(it.value) } }
                } else {
                    feeds.withIndex().groupBy { backupQuality(it.value.name) }
                        .toList().sortedBy { QUALITY_ORDER.indexOf(it.first).let { i -> if (i < 0) QUALITY_ORDER.size else i } }
                }
            }
            MuiMenu(
                title = stringResource(R.string.mui7_backups_title),
                subtitle = if (feeds.size < 2) channel.name else "${channel.name} · " + pluralStringResource(R.plurals.iptv_code_copies, feeds.size, feeds.size), onClose = close, wide = true,
                items = if (feeds.size < 2) listOf(MuiItem(stringResource(R.string.mui7_backups_none), header = true)) else buildList {
                    groups.forEach { (heading, rows) ->
                        add(MuiItem(if (heading == OTHER_QUALITY) otherQuality else heading, header = true))
                        rows.forEach { (i, c) ->
                            add(MuiItem(c.name, hint = listOfNotNull(if (i == 0) playing.uppercase() else null, c.group.takeIf { it.isNotBlank() }).joinToString(" · ").ifBlank { null },
                                logo = c.logo, selected = i == 0, icon = Icons.Filled.Tv) { if (i > 0) onPickChannel(c) else close() })
                        }
                    }
                },
            )
        }
        PlayerSheet.QUICK -> {
            val user by vm.userState.collectAsState()
            val settings by vm.settings.collectAsState()
            val unlocked by com.nuvio.tv.livetv.parental.ParentalControls.unlocked.collectAsState()
            val list = remember(user, settings, unlocked) {
                user.recent.mapNotNull { vm.channelByKey(it) }
                    .filter { it.key != channel.key && !com.nuvio.tv.livetv.ui.channelNeedsPin(it, settings, user) }.take(30)
            }
            MuiMenu(
                title = stringResource(R.string.mui7_quick), subtitle = null, onClose = close, wide = true,
                items = if (list.isEmpty()) listOf(MuiItem(stringResource(R.string.mui7_quick_none), header = true))
                else list.map { c -> MuiItem("${c.number}  ${c.name}", logo = c.logo, icon = Icons.Filled.History) { onPickChannel(c) } },
            )
        }
    }
}

private fun streamRows(context: android.content.Context, vm: LiveTvViewModel, channel: LiveChannel, pb: LivePlaybackState): List<Pair<String, String>> = buildList {
    add(context.getString(R.string.iptv_manual_recording_channel) to "${channel.number}  ${channel.name}")
    if (pb.videoHeight > 0) add(context.getString(R.string.stream_info_resolution) to (qualityLabel(pb.videoHeight)?.let { "${pb.videoHeight}p  ($it)" } ?: "${pb.videoHeight}p"))
    runCatching { vm.playback.audioLabel() }.getOrNull()?.let { add(context.getString(R.string.mpb_audio) to it) }
    runCatching { vm.playback.captionsInfo() }.getOrNull()?.takeIf { it.isNotBlank() }?.let { add(context.getString(R.string.iptv_player_captions) to it) }
}

private const val OTHER_QUALITY = "other"
private val QUALITY_ORDER = listOf("4K", "FHD", "HD", "SD", OTHER_QUALITY)

/** The quality a copy's name claims (4K / FHD / HD / SD), or [OTHER_QUALITY]. */
private fun backupQuality(name: String): String {
    val u = name.uppercase()
    return when {
        COPY_4K.containsMatchIn(u) -> "4K"
        COPY_FHD.containsMatchIn(u) || "1080" in u -> "FHD"
        COPY_HD.containsMatchIn(u) || "720" in u -> "HD"
        COPY_SD.containsMatchIn(u) -> "SD"
        else -> OTHER_QUALITY
    }
}
