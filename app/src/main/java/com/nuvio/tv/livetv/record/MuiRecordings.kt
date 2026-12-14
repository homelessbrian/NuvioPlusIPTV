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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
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
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.nuvio.tv.R
import com.nuvio.tv.livetv.mui.Mui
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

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
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        MuiText(stringResource(R.string.home_rows_recordings_title), size = 24, strong = true, modifier = Modifier.padding(end = 10.dp))
        // Coming in from above or below lands on the tab you're on; highlighting a tab opens it.
        Row(
            Modifier.focusProperties { enter = { tabReqs[tab] } }.focusGroup(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            fun label(base: String, count: Int) = if (count > 0) "$base · $count" else base
            listOf(
                label(stringResource(R.string.iptv_rec_tab_recorded), 0) to TAB_RECORDED,
                label(stringResource(R.string.iptv_rec_tab_scheduled), scheduledCount) to TAB_SCHEDULED,
                label(stringResource(R.string.iptv_rec_tab_series), seriesCount) to TAB_SERIES,
            ).forEach { (text, index) ->
                MuiPill(
                    text = text,
                    selected = tab == index,
                    requester = tabReqs[index],
                    height = MuiTopBarHeight,
                    onFocusChange = { if (it && tab != index) onTab(index) },
                    onClick = { onTab(index) },
                )
            }
        }
        Spacer(Modifier.weight(1f))
        if (freeText != null) MuiText(freeText, size = 14, color = Mui.Dim)
        // A plain round ⚙ like the other round buttons; its name shows beside it while highlighted.
        MuiTopRound(Icons.Default.Settings, stringResource(R.string.iptv_rec_settings_cd), onClick = onSettings)
        MuiPill(
            text = stringResource(R.string.iptv_rec_new_button),
            selected = false,
            requester = newRequester,
            height = MuiTopBarHeight,
            onClick = onNew,
        )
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
    /** Watch's highlight handle, so Up from the list below lands here (not on the tabs above). */
    watchRequester: FocusRequester? = null,
    /** Up from Watch / Stop: the tab you're on. */
    upTo: FocusRequester? = null,
) {
    val context = LocalContext.current
    val time = remember { SimpleDateFormat("h:mm a", Locale.getDefault()) }
    val upMod = if (upTo != null) Modifier.focusProperties { up = upTo } else Modifier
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
        MuiPill(stringResource(R.string.iptv_rec_watch), selected = true, modifier = upMod, requester = watchRequester, height = 32.dp, onLong = onMenu, onClick = onWatch)
        MuiPill(stringResource(R.string.iptv_rec_stop), selected = false, modifier = upMod, height = 32.dp, onLong = onMenu, onClick = onStop)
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
) {
    if (entries.isEmpty()) return
    val context = LocalContext.current
    var focusedKey by rememberSaveable { mutableStateOf<String?>(null) }
    val shown = entries.firstOrNull { it.key == focusedKey } ?: entries.first()
    // Requesters for what's on screen, so crossing over lands on something that exists.
    val rowReqs = remember { HashMap<String, FocusRequester>() }
    val episodeReqs = remember(shown.key) { LinkedHashMap<String, FocusRequester>() }
    var lastEpisodeId by remember(shown.key) { mutableStateOf<String?>(null) }

    Row(Modifier.fillMaxSize().padding(bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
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
                MuiTitleRow(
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

        // ---- The highlighted show's episodes.
        val eps = episodesOf(shown)
        val states = remember(shown, resumeTick) { eps.associate { it.id to (isWatched(it) to resumeOf(it)) } }
        val listState = rememberLazyListState()
        val rule = if (shown is RecordedShow) seriesRuleFor(shown.title) else null
        Column(
            Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(20.dp)).background(Mui.Card)
                .padding(horizontal = 20.dp, vertical = 18.dp)
                .focusProperties {
                    enter = { (lastEpisodeId?.let { episodeReqs[it] } ?: episodeReqs.values.firstOrNull()) ?: FocusRequester.Default }
                }
                .focusGroup()
                .onPreviewKeyEvent { e ->
                    if (e.type == KeyEventType.KeyDown && e.key == Key.DirectionLeft) {
                        (rowReqs[shown.key] ?: rowReqs.values.firstOrNull())?.let { runCatching { it.requestFocus() } }
                        true
                    } else false
                },
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MuiText(if (shown is RecordedShow) shown.title else eps.first().title, size = 20, strong = true, modifier = Modifier.weight(1f))
                if (rule != null) MuiPill(stringResource(R.string.mui_rec_series_options), selected = false, height = 32.dp, onClick = { onSeriesOptions(rule) })
            }
            LazyColumn(
                Modifier.weight(1f).muiGlowRoom().muiRememberFocus(),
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
                        single = shown !is RecordedShow,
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
            MuiText(stringResource(R.string.mui_rec_hold_hint), size = 12, color = Mui.Dim)
        }
    }
}

/** One episode: a line, and when it's highlighted its description, where it came from and how big it is. */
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
            Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(RoundedCornerShape(12.dp))
                .background(if (focused) Mui.Raised else androidx.compose.ui.graphics.Color.Transparent)
                .padding(horizontal = 14.dp, vertical = if (focused) 10.dp else 0.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val label = if (single) null else episodeLabel(context, rec)
                MuiText(
                    name ?: label ?: rec.title, size = 16, strong = true,
                    color = if (watched) Mui.Dim else Mui.Text,
                    modifier = Modifier.weight(1f, fill = false).alpha(if (watched) 0.8f else 1f),
                )
                if (name != null && label != null) MuiText(label, size = 13, color = Mui.Dim)
                Spacer(Modifier.weight(1f))
                when {
                    failed -> {}
                    watched -> MuiText(stringResource(R.string.iptv_rec_watched_label), size = 12, color = Mui.Dim)
                    minutesLeft != null -> MuiText(stringResource(R.string.iptv_rec_minutes_left, minutesLeft), size = 12, color = Mui.Text)
                    else -> Box(Modifier.clip(RoundedCornerShape(4.dp)).background(Mui.accent).padding(horizontal = 6.dp, vertical = 2.dp)) {
                        MuiText(stringResource(R.string.iptv_rec_new_badge), size = 11, color = Mui.onAccent, strong = true)
                    }
                }
            }
            if (focused) {
                if (!failed && about != null) MuiText(about, size = 13, color = Mui.Text.copy(alpha = 0.75f), maxLines = 2, modifier = Modifier.padding(top = 4.dp))
                MuiText(
                    if (failed) rec.problem ?: stringResource(R.string.iptv_rec_couldnt_record)
                    else listOfNotNull(
                        dateLabel(context, airedOf(rec)),
                        rec.channelName,
                        durationLabel(context, rec.durationSec).takeIf { rec.durationSec > 0 },
                        sizeLabel(rec.sizeBytes).takeIf { rec.sizeBytes > 0 },
                    ).joinToString(" · "),
                    size = 12, color = if (failed) Mui.Live else Mui.Dim, modifier = Modifier.padding(top = 4.dp),
                )
                CommercialStatusLine(rec)
            }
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
            Modifier.fillMaxWidth().height(76.dp).clip(RoundedCornerShape(14.dp))
                .background(if (focused || selected) Mui.Raised else Mui.Card)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(Modifier.width(44.dp).height(60.dp).clip(RoundedCornerShape(6.dp)).background(Mui.LogoBg), contentAlignment = Alignment.Center) {
                if (poster != null) AsyncImage(model = poster, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                else MuiLogo(logo, height = 32.dp, name = logoName)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                MuiText(title, size = 16, strong = true)
                MuiText(sub, size = 12, color = Mui.Dim)
            }
        }
    }
}
