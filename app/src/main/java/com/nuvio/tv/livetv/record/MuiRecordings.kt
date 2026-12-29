@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.nuvio.tv.livetv.record

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.FilterNone
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.nuvio.tv.R
import com.nuvio.tv.livetv.mui.Mui
import com.nuvio.tv.livetv.mui.MuiActionRound
import com.nuvio.tv.livetv.mui.MuiFocusBox
import com.nuvio.tv.livetv.mui.MuiLogo
import com.nuvio.tv.livetv.mui.MuiPill
import com.nuvio.tv.livetv.mui.muiRememberFocus
import com.nuvio.tv.livetv.mui.muiGlowPadding
import com.nuvio.tv.livetv.mui.muiGlowRoom
import com.nuvio.tv.livetv.mui.MuiTopBarHeight
import com.nuvio.tv.livetv.mui.MuiTopRound
import com.nuvio.tv.livetv.mui.MuiProgress
import com.nuvio.tv.livetv.mui.MuiText
import com.nuvio.tv.livetv.mui.MuiTitleHero
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.nuvio.tv.livetv.mui.MuiTopBarGap
import com.nuvio.tv.livetv.mui.muiTopBarRow

/*
 * The Recordings page in the Modern look (the approved "Recordings" board): the title with its tabs
 * and two buttons, the Recording now strip, and on the Recorded tab a list of shows on the left with
 * the episodes of the highlighted one on the right. The remote, the menus and what each button does
 * are the classic page's own (RecordingsScreen passes them in); this only draws.
 */

/** Title, the Recorded / Scheduled / Series tabs, free space, the labelled settings button and New Recording. */
@Composable
internal fun MuiRecordingsHeader(
    tab: Int,
    doneCount: Int,
    scheduledCount: Int,
    seriesCount: Int,
    freeText: String?,
    tabReqs: List<FocusRequester>,
    newRequester: FocusRequester,
    onTab: (Int) -> Unit,
    onSettings: () -> Unit,
    onNew: () -> Unit,
) {
    Row(Modifier.muiTopBarRow(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MuiTopBarGap)) {
        // Coming in from above or below lands on the tab you're on; highlighting a tab opens it.
        Row(
            Modifier.focusProperties { enter = { tabReqs[tab] } }.focusGroup(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // The tab you're on shows its name (and count); the others are round icons with the count as a small badge.
            fun label(base: String, count: Int) = if (count > 0) "$base · $count" else base
            data class RecTab(val text: String, val icon: androidx.compose.ui.graphics.vector.ImageVector, val count: Int, val index: Int)
            listOf(
                RecTab(stringResource(R.string.iptv_rec_tab_recorded), Icons.Filled.FiberManualRecord, 0, TAB_RECORDED),
                RecTab(stringResource(R.string.iptv_rec_tab_scheduled), Icons.Filled.Schedule, scheduledCount, TAB_SCHEDULED),
                RecTab(stringResource(R.string.iptv_rec_tab_series), Icons.Filled.VideoLibrary, seriesCount, TAB_SERIES),
            ).forEach { t ->
                MuiTopRound(
                    t.icon, label(t.text, t.count),
                    selected = tab == t.index,
                    requester = tabReqs[t.index],
                    showName = tab == t.index,
                    badge = if (t.count > 0) (if (t.count > 99) "99+" else t.count.toString()) else null,
                    onFocusChange = { if (it && tab != t.index) onTab(t.index) },
                    onClick = { onTab(t.index) },
                )
            }
        }
        Spacer(Modifier.weight(1f))
        if (freeText != null) MuiText(freeText, size = 14, color = Mui.Dim)
        // A plain round ⚙ like the other round buttons; its name shows beside it while highlighted.
        MuiTopRound(Icons.Default.Settings, stringResource(R.string.iptv_rec_settings_cd), onClick = onSettings)
        // The label starts with a plus for the classic button; here the icon is the plus.
        MuiTopRound(Icons.Filled.Add, stringResource(R.string.iptv_rec_new_button).removePrefix("+").trimStart(), requester = newRequester, onClick = onNew)
    }
}

/** How far a recording that's still going has got: by the show's length for catch-up, else by the clock. */
internal fun recordingProgress(rec: LiveTvRecording, nowMs: Long): Float {
    // Catch-up downloads come faster than the show and have a long time limit: go by how much
    // is saved against the show's length (show plus extra time when known), not the time limit.
    val catchupLenSec = if (rec.fromCatchup) rec.expectedSec.takeIf { it > 0 } ?: (rec.programStopMs - rec.programStartMs).takeIf { it > 0 }?.div(1000.0) else null
    return when {
        catchupLenSec != null -> (rec.durationSec / catchupLenSec).toFloat().coerceIn(0f, 1f)
        rec.stopAtMs > rec.startedAtMs -> ((nowMs - rec.startedAtMs).toFloat() / (rec.stopAtMs - rec.startedAtMs))
        else -> 0f
    }
}

/** "Recording now": a red dot, what it is and until when, with Watch and Stop. */
@Composable
internal fun MuiRecordingNow(
    rec: LiveTvRecording,
    nowMs: Long,
    onWatch: () -> Unit,
    onStop: () -> Unit,
    onMenu: () -> Unit,
) {
    val context = LocalContext.current
    val use24h = com.nuvio.tv.livetv.mui.Mui.use24h
    val time = remember(use24h) { SimpleDateFormat(if (use24h) "HH:mm" else "h:mm a", Locale.getDefault()) }
    val from = rec.programStartMs.takeIf { it > 0 } ?: rec.startedAtMs
    val to = rec.programStopMs.takeIf { it > 0 } ?: rec.stopAtMs
    val status = when {
        rec.durationSec <= 0 -> rec.problem?.let { stringResource(R.string.iptv_rec_starting_problem, it) } ?: stringResource(R.string.iptv_rec_starting)
        else -> stringResource(R.string.iptv_rec_duration_recorded, durationLabel(context, rec.durationSec)) + (rec.problem?.let { " · $it" } ?: "")
    }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Mui.LiveBg).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(Mui.Live))
        MuiText(stringResource(R.string.iptv_rec_info_recording_now), size = 15, strong = true)
        MuiText(
            listOf(rec.title + (rec.episode?.let { " · $it" } ?: ""), rec.channelName, time.format(Date(from)) + " – " + time.format(Date(to)), status).joinToString(" · "),
            size = 15, color = Mui.Text.copy(alpha = 0.8f), modifier = Modifier.weight(1f),
        )
        MuiProgress(recordingProgress(rec, nowMs), Modifier.width(140.dp), color = Mui.Live)
        MuiPill(stringResource(R.string.iptv_rec_watch), selected = true, height = 32.dp, onLong = onMenu, onClick = onWatch)
        MuiPill(stringResource(R.string.iptv_rec_stop), selected = false, height = 32.dp, onLong = onMenu, onClick = onStop)
    }
}

/** What the right panel needs for one highlighted entry. */
private fun episodesOf(entry: RecordedEntry): List<LiveTvRecording> = when (entry) {
    is RecordedShow -> entry.episodes
    is SingleRecording -> listOf(entry.rec)
}

private fun airedOf(rec: LiveTvRecording): Long = rec.programStartMs.takeIf { it > 0 } ?: rec.startedAtMs

/**
 * The Recorded tab: shows on the left (a poster, the name, how many episodes and how many are new),
 * the highlighted show's episodes on the right. OK on a show moves across to its episodes, hold OK
 * opens the show's full page (play next, mark all watched, move, delete all). Right and Left go
 * across; Left from the episodes comes back to the show you were on.
 */
@Composable
internal fun MuiRecordedTab(
    entries: List<RecordedEntry>,
    posters: Map<String, String>,
    titlePosters: Map<String, String>,
    episodeNames: Map<String, String>,
    about: Map<String, String>,
    resumeTick: Int,
    isWatched: (LiveTvRecording) -> Boolean,
    resumeOf: (LiveTvRecording) -> Long?,
    seriesRuleFor: (String) -> SeriesRule?,
    firstRequester: FocusRequester,
    onPlay: (LiveTvRecording) -> Unit,
    onMenu: (LiveTvRecording) -> Unit,
    onOpenFolder: (String) -> Unit,
    onSeriesOptions: (SeriesRule) -> Unit,
    /** Backdrop, description and details of each recording's title (boards 47–48). */
    art: Map<String, RecordingArt> = emptyMap(),
    onPlayFromStart: (LiveTvRecording) -> Unit = onPlay,
    /** Null: only one place to save to, so no Move To. */
    onMove: ((List<LiveTvRecording>) -> Unit)? = null,
    onDelete: (LiveTvRecording) -> Unit = onMenu,
    onDeleteAll: (RecordedShow) -> Unit = {},
    onSeriesBackups: (SeriesRule) -> Unit = onSeriesOptions,
    /** When a show's series rule records next (ms), by show title; null when nothing is scheduled. */
    nextOf: (String) -> Long? = { null },
) {
    if (entries.isEmpty()) return
    val context = LocalContext.current
    var focusedKey by rememberSaveable { mutableStateOf<String?>(null) }
    val shown = entries.firstOrNull { it.key == focusedKey } ?: entries.first()
    // Requesters for what's on screen, so crossing over lands on something that exists.
    val rowReqs = remember { HashMap<String, FocusRequester>() }
    val episodeReqs = remember(shown.key) { LinkedHashMap<String, FocusRequester>() }
    var lastEpisodeId by remember(shown.key) { mutableStateOf<String?>(null) }

    Row(Modifier.fillMaxSize().padding(bottom = 18.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
        // ---- The shows.
        LazyColumn(
            Modifier.width(360.dp).fillMaxHeight().muiGlowRoom()
                .focusProperties { enter = { rowReqs[shown.key] ?: FocusRequester.Default } }
                .focusGroup(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = muiGlowPadding(bottom = 24.dp),
        ) {
            items(entries, key = { it.key }) { entry ->
                val req = remember { FocusRequester() }
                DisposableEffect(entry.key) {
                    rowReqs[entry.key] = req
                    onDispose { if (rowReqs[entry.key] === req) rowReqs.remove(entry.key) }
                }
                val eps = episodesOf(entry)
                val states = remember(entry, resumeTick) { eps.map { isWatched(it) to resumeOf(it) } }
                val fresh = states.count { !it.first && it.second == null }
                val newest = eps.maxByOrNull { airedOf(it) } ?: eps.first()
                val poster = if (entry is RecordedShow) eps.firstNotNullOfOrNull { posters[it.id] } ?: titlePosters[posterKey(entry.title)]
                else posters[newest.id] ?: titlePosters[posterKey(newest.title)]
                val title = if (entry is RecordedShow) entry.title else newest.title
                val sub = if (entry is RecordedShow) listOfNotNull(
                    stringResource(R.string.iptv_rec_episodes_count, eps.size),
                    stringResource(R.string.iptv_rec_new_count, fresh).takeIf { fresh > 0 },
                ).joinToString(" · ") else listOfNotNull(
                    shortDayLabel(context, airedOf(newest)),
                    durationLabel(context, newest.durationSec).takeIf { newest.durationSec > 0 },
                ).joinToString(" · ")
                val selected = entry.key == shown.key
                val rowArt = eps.firstNotNullOfOrNull { art[it.id] }
                val rowBytes = eps.sumOf { it.sizeBytes }
                val channelLine = if (entry is RecordedShow) listOfNotNull(
                    newest.channelName.takeIf { it.isNotBlank() },
                    shortDayLabel(context, airedOf(newest)),
                ).joinToString(" · ") else newest.channelName
                val detailLine = listOfNotNull(
                    rowArt?.genres?.take(2)?.takeIf { it.isNotEmpty() }?.joinToString(", "),
                    rowArt?.rating?.let { "★ $it" },
                    sizeLabel(rowBytes).takeIf { rowBytes > 0 },
                ).joinToString(" · ")
                val nextMs = if (entry is RecordedShow) nextOf(entry.title) else null
                val recordingNow = eps.any { it.isRecording }
                // A recording on its own (no folder of episodes): show where you are in it, like an episode row does.
                val oneOff = entry !is RecordedShow && !recordingNow && newest.status != RecordingStatus.FAILED
                val (oneWatched, oneResume) = states.firstOrNull() ?: (false to null)
                val oneLeft = oneResume?.let { ms -> ((newest.durationSec * 1000 - ms) / 60_000).toInt().coerceAtLeast(1) }
                MuiTitleRow(
                    watched = oneOff && oneWatched,
                    progress = if (oneOff && oneResume != null && newest.durationSec > 0) (oneResume / 1000.0 / newest.durationSec).toFloat() else null,
                    state = if (oneOff) ({ MuiRecStateTag(oneWatched, oneLeft) }) else null,
                    extra = listOf(channelLine, detailLine).filter { it.isNotBlank() },
                    tag = when {
                        recordingNow -> stringResource(R.string.iptv_rec_info_recording_now).uppercase()
                        nextMs != null -> stringResource(R.string.calendar_next_airing, shortDayLabel(context, nextMs) + " " + SimpleDateFormat(if (com.nuvio.tv.livetv.mui.Mui.use24h) "HH:mm" else "h:mm a", Locale.getDefault()).format(Date(nextMs))).uppercase()
                        else -> null
                    },
                    tagLive = recordingNow,
                    modifier = Modifier.then(if (entry.key == entries.first().key) Modifier.focusRequester(firstRequester) else Modifier),
                    requester = req,
                    selected = selected,
                    poster = poster,
                    logo = newest.channelLogo,
                    logoName = newest.channelName,
                    title = title,
                    sub = sub,
                    onFocus = { focusedKey = entry.key },
                    onLong = { if (entry is RecordedShow) onOpenFolder(entry.key) else onMenu(newest) },
                    onClick = {
                        if (entry is RecordedShow) {
                            val target = episodeReqs.values.firstOrNull()
                            if (target != null) runCatching { target.requestFocus() }
                        } else onPlay(newest)
                    },
                )
            }
        }

        // ---- The highlighted title's details card (boards 47–48): its backdrop, name, facts and description, its
        // buttons, then a series' episodes (or, for a film or one-off, where and when it was recorded).
        val eps = episodesOf(shown)
        val states = remember(shown, resumeTick) { eps.associate { it.id to (isWatched(it) to resumeOf(it)) } }
        val listState = rememberLazyListState()
        val series = shown is RecordedShow
        val rule = if (shown is RecordedShow) seriesRuleFor(shown.title) else null
        val single = eps.first()
        val titleArt = eps.firstNotNullOfOrNull { art[it.id] }
        val buttonReq = remember(shown.key) { FocusRequester() }
        val showTitle = if (shown is RecordedShow) shown.title else single.title
        Column(
            Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(20.dp)).background(Mui.Card)
                .focusProperties {
                    enter = {
                        if (!series) buttonReq
                        else (lastEpisodeId?.let { episodeReqs[it] } ?: episodeReqs.values.firstOrNull()) ?: FocusRequester.Default
                    }
                    // Left out of the card: back to the show you were on.
                    exit = { d ->
                        if (d == androidx.compose.ui.focus.FocusDirection.Left) rowReqs[shown.key] ?: FocusRequester.Default
                        else FocusRequester.Default
                    }
                }
                .focusGroup(),
        ) {
            val totalBytes = eps.sumOf { it.sizeBytes }
            val fresh = states.values.count { !it.first && it.second == null }
            val facts = if (series) listOfNotNull(
                titleArt?.genres?.take(3)?.takeIf { it.isNotEmpty() }?.joinToString(", "),
                listOfNotNull(
                    stringResource(R.string.iptv_rec_episodes_count, eps.size),
                    stringResource(R.string.iptv_rec_new_count, fresh).takeIf { fresh > 0 },
                ).joinToString(" · "),
                sizeLabel(totalBytes).takeIf { totalBytes > 0 },
                eps.maxByOrNull { airedOf(it) }?.channelName?.takeIf { it.isNotBlank() },
            ) else listOfNotNull(
                titleArt?.release?.takeIf { it.isNotBlank() },
                titleArt?.runtime ?: durationLabel(context, single.durationSec).takeIf { single.durationSec > 0 },
                titleArt?.genres?.take(3)?.takeIf { it.isNotEmpty() }?.joinToString(", "),
                titleArt?.rating?.let { "★ $it" },
                sizeLabel(single.sizeBytes).takeIf { single.sizeBytes > 0 },
            )
            val people = listOfNotNull(
                titleArt?.director?.take(2)?.takeIf { it.isNotEmpty() }?.let { stringResource(R.string.hero_director, it.joinToString(", ")) },
                titleArt?.cast?.take(4)?.takeIf { it.isNotEmpty() }?.let { stringResource(R.string.pause_cast_label) + ": " + it.joinToString(", ") },
            )
            MuiTitleHero(
                backdrop = titleArt?.backdrop,
                logo = titleArt?.logo,
                title = showTitle,
                facts = facts,
                description = titleArt?.about ?: if (!series) recordingAbout(single, about) else null,
                height = if (series) 170.dp else 300.dp,
                people = people,
                descriptionLines = if (series) 2 else 5,
                fill = true,
                modifier = Modifier.weight(1f),
            )
            // ---- The buttons. Hold OK (or Menu) on one: the recording's options.
            val failed = single.status == RecordingStatus.FAILED
            Row(
                Modifier.padding(horizontal = 26.dp).padding(top = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (shown is RecordedShow) {
                    // Play next: the episode you're part-way through, else the oldest one not watched yet.
                    val byAired = eps.sortedBy { airedOf(it) }
                    val next = byAired.firstOrNull { states[it.id]?.second != null }
                        ?: byAired.firstOrNull { states[it.id]?.first == false }
                        ?: eps.maxByOrNull { airedOf(it) } ?: single
                    MuiActionRound(
                        androidx.compose.material.icons.Icons.Filled.PlayArrow, stringResource(R.string.mui_play_next) + " · " + episodeLabel(context, next),
                        requester = buttonReq, onLong = { onMenu(next) }, onClick = { onPlay(next) },
                    )
                    if (rule != null) {
                        MuiActionRound(androidx.compose.material.icons.Icons.Filled.Tune, stringResource(R.string.mui_rec_series_options), onClick = { onSeriesOptions(rule) })
                        if (!rule.matchKeyword) MuiActionRound(androidx.compose.material.icons.Icons.Filled.FilterNone, stringResource(R.string.iptv_series_backup_title), onClick = { onSeriesBackups(rule) })
                    }
                    if (onMove != null) MuiActionRound(androidx.compose.material.icons.Icons.AutoMirrored.Filled.DriveFileMove, stringResource(R.string.iptv_rec_move_all_to), onClick = { onMove(eps) })
                    MuiActionRound(androidx.compose.material.icons.Icons.Filled.Delete, stringResource(R.string.iptv_rec_delete_all), onClick = { onDeleteAll(shown) })
                } else {
                    val resumeMs = states[single.id]?.second
                    MuiActionRound(
                        androidx.compose.material.icons.Icons.Filled.PlayArrow, stringResource(if (resumeMs != null) R.string.detail_btn_resume else R.string.iptv_od_play),
                        requester = buttonReq, onLong = { onMenu(single) }, onClick = { onPlay(single) },
                    )
                    if (resumeMs != null && !failed) MuiActionRound(androidx.compose.material.icons.Icons.Filled.Replay, stringResource(R.string.iptv_rec_play_from_beginning), onLong = { onMenu(single) }, onClick = { onPlayFromStart(single) })
                    if (onMove != null && !single.isRecording && !failed) MuiActionRound(androidx.compose.material.icons.Icons.AutoMirrored.Filled.DriveFileMove, stringResource(R.string.iptv_rec_move_to), onLong = { onMenu(single) }, onClick = { onMove(listOf(single)) })
                    MuiActionRound(androidx.compose.material.icons.Icons.Filled.Delete, stringResource(R.string.action_delete), onLong = { onMenu(single) }, onClick = { onDelete(single) })
                }
            }
            if (shown is RecordedShow) {
                LazyColumn(
                    // Room for four episodes (the rest scroll), plus the highlighted one's description; everything above is the hero.
                    Modifier.padding(horizontal = 12.dp).padding(top = 10.dp).muiEpisodeBlock().muiGlowRoom().muiRememberFocus(),
                    state = listState,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    contentPadding = muiGlowPadding(bottom = 8.dp),
                ) {
                    items(eps, key = { it.id }) { rec ->
                        val req = remember { FocusRequester() }
                        DisposableEffect(rec.id) {
                            episodeReqs[rec.id] = req
                            onDispose { if (episodeReqs[rec.id] === req) episodeReqs.remove(rec.id) }
                        }
                        val (watched, resumeMs) = states[rec.id] ?: (false to null)
                        MuiEpisodeRow(
                            rec = rec,
                            single = false,
                            name = recordingEpisodeName(rec, episodeNames) ?: recordingTitleRest(rec.title),
                            about = recordingAbout(rec, about),
                            watched = watched,
                            resumeMs = resumeMs,
                            requester = req,
                            onFocus = { lastEpisodeId = rec.id },
                            onPlay = { onPlay(rec) },
                            onMenu = { onMenu(rec) },
                        )
                    }
                }
            } else {
                // ---- Where and when it was recorded, and how far you got.
                val resumeMs = states[single.id]?.second
                Row(
                    Modifier.padding(horizontal = 26.dp).padding(top = 14.dp).fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp)).background(Mui.Raised.copy(alpha = 0.6f)).padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    MuiLogo(single.channelLogo, height = 34.dp, name = single.channelName)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        MuiText(
                            if (failed) single.problem ?: stringResource(R.string.iptv_rec_couldnt_record)
                            else stringResource(R.string.mui_rec_recorded_from, single.channelName, dateLabel(context, airedOf(single))),
                            size = 14, color = if (failed) Mui.Live else Mui.Text,
                        )
                        MuiText(
                            listOfNotNull(
                                durationLabel(context, single.durationSec).takeIf { single.durationSec > 0 },
                                resumeMs?.let { ms -> stringResource(R.string.iptv_rec_minutes_left, ((single.durationSec * 1000 - ms) / 60_000).toInt().coerceAtLeast(1)) },
                            ).joinToString(" · "),
                            size = 12, color = Mui.Dim,
                        )
                        CommercialStatusLine(single)
                    }
                    if (resumeMs != null && single.durationSec > 0) {
                        MuiProgress((resumeMs / 1000.0 / single.durationSec).toFloat().coerceIn(0f, 1f), Modifier.width(150.dp), height = 4.dp)
                    } else if (!failed && !single.isRecording) {
                        // Watched or NEW (minutes left already shows in the line beside it).
                        MuiRecStateTag(states[single.id]?.first == true, null)
                    }
                }
            }
            MuiText(stringResource(R.string.mui_rec_hold_hint), size = 12, color = Mui.Dim, modifier = Modifier.padding(horizontal = 26.dp, vertical = 10.dp))
        }
    }
}

/** The height of the four episode rows (and the gaps between them) under a series' hero. */
internal val MuiEpisodeBlock = 44.dp * 4 + 4.dp * 3 + 8.dp

/** The extra room the list takes while one of its episodes is highlighted and open (its description and details). */
private val MuiEpisodeOpenRoom = 100.dp

/** A series' episode list: four rows high, growing by [MuiEpisodeOpenRoom] while an episode in it is highlighted. */
@Composable
internal fun Modifier.muiEpisodeBlock(): Modifier {
    var expanded by remember { mutableStateOf(false) }
    val target = if (expanded) MuiEpisodeBlock + MuiEpisodeOpenRoom else MuiEpisodeBlock
    val h by androidx.compose.animation.core.animateDpAsState(target, label = "episodeBlock")
    return this.onFocusChanged { expanded = it.hasFocus }.height(h)
}

/**
 * One episode: one line of the same height on every row (its name and number, then when it aired, how long it is and
 * how big in columns that line up, and Watched / minutes left / NEW at the right edge). The highlighted episode opens
 * up underneath to show its description (slowly scrolling when it's long) and the channel it came from.
 */
@Composable
private fun MuiEpisodeRow(
    rec: LiveTvRecording,
    single: Boolean,
    name: String?,
    about: String?,
    watched: Boolean,
    resumeMs: Long?,
    requester: FocusRequester,
    onFocus: () -> Unit,
    onPlay: () -> Unit,
    onMenu: () -> Unit,
) {
    val context = LocalContext.current
    val failed = rec.status == RecordingStatus.FAILED
    val minutesLeft = resumeMs?.let { ms -> ((rec.durationSec * 1000 - ms) / 60_000).toInt().coerceAtLeast(1) }
    MuiFocusBox(
        modifier = Modifier.fillMaxWidth().onPreviewKeyEvent { e ->
            if (e.type == KeyEventType.KeyDown && e.key == Key.Menu) { onMenu(); true } else false
        },
        shape = RoundedCornerShape(12.dp),
        scale = 1f,
        requester = requester,
        onFocusChange = { if (it) onFocus() },
        onLong = onMenu,
        onClick = onPlay,
    ) { focused ->
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                .background(if (focused) Mui.Raised else androidx.compose.ui.graphics.Color.Transparent)
                .padding(horizontal = 14.dp).padding(bottom = if (focused) 10.dp else 0.dp),
        ) {
            Row(
                Modifier.fillMaxWidth().height(44.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val label = if (single) null else episodeLabel(context, rec)
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MuiText(
                        name ?: label ?: rec.title, size = 16, strong = true,
                        color = if (watched) Mui.Dim else Mui.Text,
                        modifier = Modifier.weight(1f, fill = false).alpha(if (watched) 0.8f else 1f),
                    )
                    if (name != null && label != null) MuiText(label, size = 13, color = Mui.Dim)
                }
                if (failed) {
                    MuiText(rec.problem ?: stringResource(R.string.iptv_rec_couldnt_record), size = 12, color = Mui.Live, modifier = Modifier.widthIn(max = 260.dp))
                } else {
                    Box(Modifier.width(96.dp), contentAlignment = Alignment.CenterEnd) { MuiText(shortDayLabel(context, airedOf(rec)), size = 12, color = Mui.Dim) }
                    Box(Modifier.width(60.dp), contentAlignment = Alignment.CenterEnd) {
                        if (rec.durationSec > 0) MuiText(durationLabel(context, rec.durationSec), size = 12, color = Mui.Dim)
                    }
                    Box(Modifier.width(68.dp), contentAlignment = Alignment.CenterEnd) {
                        if (rec.sizeBytes > 0) MuiText(sizeLabel(rec.sizeBytes), size = 12, color = Mui.Dim)
                    }
                    Box(Modifier.width(92.dp), contentAlignment = Alignment.CenterEnd) {
                        MuiRecStateTag(watched, minutesLeft)
                    }
                }
            }
            if (focused) {
                if (!failed && about != null) {
                    com.nuvio.tv.livetv.ui.ScrollingDescription(about, color = Mui.Text.copy(alpha = 0.75f), size = 13.sp, maxLines = 3)
                }
                if (!failed && rec.channelName.isNotBlank()) {
                    MuiText(
                        listOf(rec.channelName, dateLabel(context, airedOf(rec))).joinToString(" · "),
                        size = 12, color = Mui.Dim, modifier = Modifier.padding(top = 4.dp),
                    )
                }
                CommercialStatusLine(rec)
            }
        }
    }
}

/** Where you are in a recording: Watched, N min left, or a NEW tag when it hasn't been started. */
@Composable
private fun MuiRecStateTag(watched: Boolean, minutesLeft: Int?) {
    when {
        watched -> MuiText(stringResource(R.string.iptv_rec_watched_label), size = 12, color = Mui.Dim)
        minutesLeft != null -> MuiText(stringResource(R.string.iptv_rec_minutes_left, minutesLeft), size = 12, color = Mui.Text)
        else -> Box(Modifier.clip(RoundedCornerShape(4.dp)).background(Mui.accent).padding(horizontal = 6.dp, vertical = 2.dp)) {
            MuiText(stringResource(R.string.iptv_rec_new_badge), size = 11, color = Mui.onAccent, strong = true)
        }
    }
}

/**
 * A title in the left list (Recordings and Downloads): a small poster (or the channel's logo), the name
 * and one line under it. [selected] is the one whose episodes are showing on the right.
 */
@Composable
internal fun MuiTitleRow(
    modifier: Modifier = Modifier,
    requester: FocusRequester,
    selected: Boolean,
    poster: String?,
    logo: String?,
    logoName: String?,
    title: String,
    sub: String,
    onFocus: () -> Unit,
    onLong: () -> Unit,
    onClick: () -> Unit,
    /** More small lines under [sub] (channel and latest date, genre and size…). */
    extra: List<String> = emptyList(),
    /** A small tag after them: Recording now (red) or Next: … */
    tag: String? = null,
    tagLive: Boolean = false,
    /** Watched to the end: a tick on the poster (as in the classic look). */
    watched: Boolean = false,
    /** How far through it you are (0–1): a thin line along the bottom of the poster. */
    progress: Float? = null,
    /** Shown before [tag]: e.g. a single recording's NEW / Watched / minutes left. */
    state: (@Composable () -> Unit)? = null,
    /** A wide (16:9) picture instead of a poster, for a NuTube video. */
    wide: Boolean = false,
) {
    MuiFocusBox(
        modifier = modifier.fillMaxWidth().onPreviewKeyEvent { e ->
            if (e.type == KeyEventType.KeyDown && e.key == Key.Menu) { onLong(); true } else false
        },
        shape = RoundedCornerShape(14.dp),
        scale = 1f,
        requester = requester,
        onFocusChange = { if (it) onFocus() },
        onLong = onLong,
        onClick = onClick,
    ) { focused ->
        Row(
            Modifier.fillMaxWidth().height(132.dp).clip(RoundedCornerShape(14.dp))
                .background(if (focused || selected) Mui.Raised else Mui.Card)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(Modifier.width(if (wide) 150.dp else 78.dp).height(if (wide) 84.dp else 112.dp).clip(RoundedCornerShape(8.dp)).background(Mui.LogoBg), contentAlignment = Alignment.Center) {
                if (poster != null) AsyncImage(model = poster, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                else MuiLogo(logo, height = 32.dp, name = logoName)
                if (progress != null && !watched) {
                    MuiProgress(progress.coerceIn(0f, 1f), Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp), height = 3.dp)
                }
                if (watched) {
                    Box(
                        Modifier.align(Alignment.TopEnd).padding(5.dp).clip(RoundedCornerShape(50))
                            .background(Mui.accent).padding(horizontal = 6.dp, vertical = 1.dp),
                    ) { MuiText("✓", size = 11, color = Mui.onAccent, strong = true) }
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                MuiText(title, size = 16, strong = true, maxLines = 2)
                // The poster stands alone: no channel logo beside the line (it only shows when there is no poster).
                MuiText(sub, size = 13, color = Mui.Text.copy(alpha = 0.9f), maxLines = 2)
                extra.forEach { MuiText(it, size = 12, color = Mui.Dim) }
                if (state != null || tag != null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    state?.invoke()
                    if (tag != null) Box(Modifier.clip(RoundedCornerShape(4.dp)).background(if (tagLive) Mui.Live else Mui.accent).padding(horizontal = 6.dp, vertical = 1.dp)) {
                        MuiText(tag, size = 10, color = if (tagLive) Mui.Text else Mui.onAccent, strong = true)
                    }
                }
            }
        }
    }
}

/** One row of the Modern Series rules tab: a series rule, or a repeating recording set by hand. */
internal sealed class MuiRuleEntry {
    abstract val id: String
    abstract val title: String
    abstract val channel: ChannelSnapshot
    data class Series(val rule: SeriesRule) : MuiRuleEntry() {
        override val id get() = rule.id
        override val title get() = rule.title
        override val channel get() = rule.channel
    }
    data class Repeat(val rule: RepeatRule) : MuiRuleEntry() {
        override val id get() = rule.id
        override val title get() = rule.title
        override val channel get() = rule.channel
    }
}

/**
 * The Series rules tab in the Modern look (board 49): each rule on the left with its poster and channel logo, and on
 * the right the highlighted show's backdrop and description, its buttons (Recorded episodes, Series options, Stop),
 * the rule's settings as tiles, and what it will record next. Every button does what the rule's menu already does.
 */
@Composable
internal fun MuiSeriesTab(
    entries: List<MuiRuleEntry>,
    titlePosters: Map<String, String>,
    titleArt: Map<String, RecordingArt>,
    schedules: List<RecordingSchedule>,
    /** A channel's logo as the guide shows it (the saved copy's own logo is only the fallback). */
    logoOf: (ChannelSnapshot) -> String?,
    use24h: Boolean,
    firstRequester: FocusRequester,
    /** What the rule records ("All episodes · Keep all"), as the classic cards say it. */
    lineOf: (MuiRuleEntry) -> String,
    /** Extra time before / after each episode, in words. */
    extraOf: (SeriesRule) -> String,
    /** How many of this show are recorded. */
    recordedCount: (String) -> Int,
    /** Usable backup copies of the rule's channel (null: still looking). */
    backupCount: suspend (SeriesRule) -> Int?,
    onRecorded: (String) -> Unit,
    onOptions: (MuiRuleEntry) -> Unit,
    onStop: (MuiRuleEntry) -> Unit,
    onBackups: (SeriesRule) -> Unit,
    onSchedule: (RecordingSchedule) -> Unit,
) {
    if (entries.isEmpty()) return
    val context = LocalContext.current
    var focusedId by rememberSaveable { mutableStateOf<String?>(null) }
    val shown = entries.firstOrNull { it.id == focusedId } ?: entries.first()
    val rowReqs = remember { HashMap<String, FocusRequester>() }
    val time = remember(use24h) { SimpleDateFormat(if (use24h) "HH:mm" else "h:mm a", Locale.getDefault()) }
    Row(Modifier.fillMaxSize().padding(bottom = 18.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
        LazyColumn(
            Modifier.width(360.dp).fillMaxHeight().muiGlowRoom()
                .focusProperties { enter = { rowReqs[shown.id] ?: FocusRequester.Default } }
                .focusGroup(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = muiGlowPadding(bottom = 24.dp),
        ) {
            items(entries, key = { it.id }) { e ->
                val req = remember { FocusRequester() }
                DisposableEffect(e.id) {
                    rowReqs[e.id] = req
                    onDispose { if (rowReqs[e.id] === req) rowReqs.remove(e.id) }
                }
                val keyword = (e as? MuiRuleEntry.Series)?.rule?.matchKeyword == true
                MuiTitleRow(
                    modifier = Modifier.then(if (e.id == entries.first().id) Modifier.focusRequester(firstRequester) else Modifier),
                    requester = req,
                    selected = e.id == shown.id,
                    poster = if (keyword) null else titlePosters[posterKey(e.title)],
                    logo = logoOf(e.channel),
                    logoName = e.channel.name,
                    title = e.title,
                    sub = lineOf(e),
                    onFocus = { focusedId = e.id },
                    onLong = { onOptions(e) },
                    onClick = { onOptions(e) },
                )
            }
        }

        // ---- The highlighted rule's card.
        val rule = (shown as? MuiRuleEntry.Series)?.rule
        val keyword = rule?.matchKeyword == true
        val art = if (keyword) null else titleArt[posterKey(shown.title)]
        val recorded = recordedCount(shown.title)
        val buttonReq = remember(shown.id) { FocusRequester() }
        // Stop takes its rule out of the list and the card moves on to another rule: the highlight goes
        // back to that rule's row, so a second OK can't stop a series nobody chose.
        var stoppedFromCard by remember { mutableStateOf(false) }
        androidx.compose.runtime.LaunchedEffect(shown.id) {
            if (stoppedFromCard) {
                stoppedFromCard = false
                kotlinx.coroutines.delay(60)
                runCatching { rowReqs[shown.id]?.requestFocus() }
            }
        }
        val backups by androidx.compose.runtime.produceState<Int?>(null, rule) {
            value = null
            if (rule != null && !rule.matchKeyword && !rule.backupsOff) value = runCatching { backupCount(rule) }.getOrNull()
        }
        Column(
            Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(20.dp)).background(Mui.Card)
                .focusProperties {
                    enter = { buttonReq }
                    exit = { d ->
                        if (d == androidx.compose.ui.focus.FocusDirection.Left) rowReqs[shown.id] ?: FocusRequester.Default
                        else FocusRequester.Default
                    }
                }
                .focusGroup(),
        ) {
            MuiTitleHero(
                backdrop = art?.backdrop,
                logo = art?.logo,
                title = shown.title,
                facts = listOfNotNull(
                    art?.genres?.take(3)?.takeIf { it.isNotEmpty() }?.joinToString(", "),
                    shown.channel.name.takeIf { it.isNotBlank() },
                    stringResource(R.string.iptv_rec_episodes_count, recorded).takeIf { recorded > 0 },
                ),
                description = art?.about,
                height = 170.dp,
                descriptionLines = 2,
                // Everything above the next two recordings is the hero.
                fill = true,
                modifier = Modifier.weight(1f),
            )
            // New buttons for each rule: a button of the rule just stopped never stays highlighted.
            androidx.compose.runtime.key(shown.id) {
            Row(
                Modifier.padding(horizontal = 26.dp).padding(top = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // The first button takes the highlight from the list; with nothing recorded yet that's Series options.
                if (recorded > 0) MuiActionRound(
                    androidx.compose.material.icons.Icons.Filled.VideoLibrary, stringResource(R.string.mui_rec_recorded_episodes, recorded), requester = buttonReq,
                    onClick = { onRecorded(shown.title) },
                )
                MuiActionRound(
                    androidx.compose.material.icons.Icons.Filled.Tune, stringResource(R.string.mui_rec_series_options),
                    requester = if (recorded > 0) null else buttonReq, onClick = { onOptions(shown) },
                )
                MuiActionRound(
                    androidx.compose.material.icons.Icons.Filled.Stop,
                    stringResource(
                        when {
                            rule == null -> R.string.iptv_rec_stop_repeating
                            keyword -> R.string.iptv_keyword_recording_stop
                            else -> R.string.iptv_rec_stop_series
                        }
                    ),
                    onClick = { stoppedFromCard = true; onStop(shown) },
                )
            }
            }
            // ---- The rule's settings, as tiles (OK on one: the options where it's changed).
            Row(Modifier.padding(horizontal = 26.dp).padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MuiRuleTile(stringResource(R.string.mui_record), lineOf(shown), Modifier.weight(1f)) { onOptions(shown) }
                MuiRuleTile(stringResource(R.string.mui_rec_tile_channel), shown.channel.name, Modifier.weight(1f)) { onOptions(shown) }
                if (rule != null) MuiRuleTile(stringResource(R.string.mui_rec_tile_extra), extraOf(rule), Modifier.weight(1f)) { onOptions(shown) }
                if (rule != null && !keyword) MuiRuleTile(
                    stringResource(R.string.iptv_series_backup_title),
                    when {
                        rule.backupsOff -> stringResource(R.string.iptv_series_backup_off)
                        backups == null -> stringResource(R.string.iptv_series_backup_automatic)
                        backups == 0 -> stringResource(R.string.iptv_series_backup_none)
                        else -> stringResource(R.string.iptv_series_backup_automatic_count, backups ?: 0)
                    },
                    Modifier.weight(1f),
                ) { onBackups(rule) }
            }
            // ---- What it will record next.
            val upcoming = remember(schedules, shown.id) { schedules.filter { it.seriesId == shown.id }.sortedBy { it.startMs }.take(2) }
            MuiText(
                stringResource(R.string.mui_rec_coming_up).uppercase(Locale.getDefault()), size = 12, strong = true, color = Mui.Dim,
                modifier = Modifier.padding(start = 26.dp, top = 16.dp, bottom = 4.dp),
            )
            if (upcoming.isEmpty()) MuiText(
                stringResource(R.string.mui_rec_nothing_coming), size = 14, color = Mui.Dim, maxLines = 2,
                modifier = Modifier.padding(horizontal = 26.dp),
            )
            else LazyColumn(
                // Room for the next two recordings (40 dp rows).
                Modifier.padding(horizontal = 12.dp).height(40.dp * 2 + 2.dp + 8.dp).muiGlowRoom(),
                verticalArrangement = Arrangement.spacedBy(2.dp),
                contentPadding = muiGlowPadding(bottom = 8.dp),
            ) {
                items(upcoming, key = { it.id }) { s ->
                    MuiFocusBox(Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp), scale = 1f, onClick = { onSchedule(s) }) { focused ->
                        Row(
                            Modifier.fillMaxWidth().height(40.dp).clip(RoundedCornerShape(12.dp))
                                .background(if (focused) Mui.Raised else androidx.compose.ui.graphics.Color.Transparent)
                                .padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            MuiText(shortDayLabel(context, s.startMs), size = 13, color = Mui.Dim, modifier = Modifier.width(110.dp))
                            MuiText(time.format(Date(s.startMs)), size = 13, color = Mui.Dim, modifier = Modifier.width(80.dp))
                            MuiText(listOfNotNull(s.title, s.episode?.takeIf { it.isNotBlank() }).joinToString(" · "), size = 15, strong = true, modifier = Modifier.weight(1f))
                            if (s.isNew == true) Box(Modifier.clip(RoundedCornerShape(4.dp)).background(Mui.accent).padding(horizontal = 6.dp, vertical = 2.dp)) {
                                MuiText(stringResource(R.string.iptv_rec_new_badge), size = 11, color = Mui.onAccent, strong = true)
                            }
                            MuiLogo(logoOf(s.channel), height = 22.dp, name = s.channel.name)
                        }
                    }
                }
            }
        }
    }
}

/** One of a rule's settings on its card: a small label and its value. */
@Composable
private fun MuiRuleTile(label: String, value: String, modifier: Modifier, onClick: () -> Unit) {
    MuiFocusBox(modifier, shape = RoundedCornerShape(12.dp), scale = 1f, onClick = onClick) { focused ->
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(if (focused) Mui.Raised else Mui.Raised.copy(alpha = 0.55f))
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            MuiText(label, size = 12, color = Mui.Dim)
            MuiText(value, size = 14, strong = true, maxLines = 2)
        }
    }
}
