package com.nuvio.tv.livetv.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.tv.R
import com.nuvio.tv.livetv.model.EpgProgram
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.sports.ChannelMatch
import com.nuvio.tv.livetv.sports.MatchReason
import com.nuvio.tv.livetv.sports.SportsChannelRow
import com.nuvio.tv.livetv.sports.probe.checkSummary
import com.nuvio.tv.livetv.sports.probe.sportsGameChannelRows
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.launch

/** The Sports stream rows, with the feeds belonging to one station in the current guide group. */
@Composable
internal fun GroupedGuideChannelPicker(
    viewModel: LiveTvViewModel,
    station: LiveChannel,
    feeds: List<LiveChannel>,
    programs: Map<String, List<EpgProgram>>,
    playingKey: String?,
    now: Long,
    use24h: Boolean,
    onDismiss: () -> Unit,
    onPick: (LiveChannel) -> Unit,
) {
    if (feeds.size < 2) {
        LaunchedEffect(station.key) { onDismiss() }
        return
    }
    val automatic by viewModel.automaticStationChecks.collectAsStateWithLifecycle(initialValue = false)
    val checks = stationChecks(viewModel, station.key, feeds, showResults = true)
    val currentFeed = remember(station.key) { playingKey?.takeIf { key -> feeds.any { it.key == key } } ?: station.key }
    val focus = remember(station.key) { FocusRequester() }
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var starting by remember(station.key) { mutableStateOf<String?>(null) }
    val matches = remember(feeds, programs, now) {
        feeds.map { feed ->
            val program = programs[feed.key]?.firstOrNull { now >= it.startMs && now < it.stopMs }
            listOf(ChannelMatch(feed, 100, MatchReason.Legacy(""), program, null, false))
        }
    }
    val rows = remember(matches, automatic, checks) {
        // The guide already ordered these feeds using Channel Order. Keep that order within each
        // health group, just as Sports keeps its original order with Best Channel First off.
        sportsGameChannelRows(matches, checks, automatic, bestChannelFirst = false).map { it.first() }
    }
    val guideSettings by viewModel.settings.collectAsStateWithLifecycle()
    val block by remember(list) { androidx.compose.runtime.derivedStateOf { list.firstVisibleItemIndex / 8 } }
    ChannelGuideWindow(viewModel, remember(rows) { rows.map { it.channel } }, block * 8, now, guideSettings.epgOffsetMinutes)
    val focusKey = currentFeed.takeIf { key -> rows.any { it.channel.key == key } } ?: rows.first().channel.key
    val initialIndex by rememberUpdatedState(rows.indexOfFirst { it.channel.key == focusKey })
    LiveDialog(onDismiss = onDismiss, width = 600.dp) {
        LaunchedEffect(station.key) {
            list.scrollToItem(initialIndex)
            withFrameNanos { }
            runCatching { focus.requestFocus() }
        }
        LiveText(station.name, size = 21.sp, weight = FontWeight.Bold, maxLines = 1)
        LiveText(
            pluralStringResource(R.plurals.iptv_grouped_stream_count, feeds.size, feeds.size),
            size = 12.sp, color = NuvioTheme.colors.TextSecondary,
        )
        if (automatic) {
            checkSummary(feeds.map { checks[it.key] }, now)?.let { (label, color) ->
                LiveText(label, size = 11.sp, color = color, modifier = Modifier.padding(top = 3.dp))
            }
        }
        LazyColumn(
            modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp).padding(top = 10.dp),
            state = list,
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            itemsIndexed(rows, key = { _, match -> match.channel.key }) { index, match ->
                val key = match.channel.key
                SportsChannelRow(
                    m = match, finished = false, playing = playingKey == key, now = now,
                    use24h = use24h,
                    probe = checks[key],
                    showProbe = automatic,
                    probePosition = index.takeIf { automatic },
                    modifier = if (key == focusKey) Modifier.focusRequester(focus) else Modifier,
                    starting = starting == key,
                    showMatchConfidence = false,
                    onClick = {
                        if (starting == null) {
                            starting = key
                            scope.launch {
                                try {
                                    val chosen = viewModel.prepareStationFeed(station.key, key)
                                    if (chosen == null) onDismiss() else onPick(chosen)
                                } finally {
                                    starting = null
                                }
                            }
                        }
                    },
                )
            }
        }
    }
}
