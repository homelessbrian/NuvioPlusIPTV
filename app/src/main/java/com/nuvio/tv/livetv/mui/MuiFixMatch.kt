package com.nuvio.tv.livetv.mui

import androidx.compose.foundation.background
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.nuvio.tv.R
import com.nuvio.tv.livetv.data.TitleMatchFixes
import kotlinx.coroutines.delay

/**
 * "Fix match" in the Modern look: a panel on the right with a search box (and a year), All / Shows / Movies, and the
 * results as rows with a poster. Same search and same actions as the classic dialog, which passes everything in.
 */
@Composable
internal fun MuiFixMatchPanel(
    title: String,
    initialQuery: String,
    initialSeries: Boolean?,
    initialYear: Int?,
    scopeNote: String,
    hasFix: Boolean,
    current: Triple<String, Int?, Boolean>?,
    search: suspend (text: String, series: Boolean?, year: Int?) -> List<TitleMatchFixes.Candidate>,
    onPick: (TitleMatchFixes.Candidate) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf(initialQuery) }
    var yearText by remember { mutableStateOf(initialYear?.toString().orEmpty()) }
    var series by remember { mutableStateOf(initialSeries) }
    var tick by remember { mutableIntStateOf(0) }
    var results by remember { mutableStateOf<List<TitleMatchFixes.Candidate>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var searched by remember { mutableStateOf(false) }
    val fieldFocus = remember { FocusRequester() }
    val firstResult = remember { FocusRequester() }
    // Where the highlight waits while the first search is still running (or finds nothing), so it is never left behind the panel.
    val searchButton = remember { FocusRequester() }
    val listState = rememberLazyListState()

    LaunchedEffect(tick, series) {
        val q = query.trim()
        if (q.isEmpty()) { results = emptyList(); searching = false; searched = false; return@LaunchedEffect }
        searching = true
        val found = foundOrNone { search(q, series, yearText.trim().toIntOrNull()) }
        results = found
        searching = false
        searched = true
        listState.scrollToItem(0)
        if (found.isNotEmpty()) { delay(60); muiTakeFocus(firstResult, firstDelayMs = 0L) }
    }
    // The panel takes the highlight from the menu that opened it straight away.
    LaunchedEffect(Unit) {
        if (query.isBlank()) muiTakeFocus(fieldFocus, firstDelayMs = 80L) else muiTakeFocus(searchButton)
    }

    MuiSidePanel(
        title = stringResource(R.string.iptv_fix_match_title),
        subtitle = title + "  ·  " + scopeNote,
        onClose = onDismiss,
        width = 640.dp,
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            MuiField(query, { query = it }, stringResource(R.string.iptv_fix_match_query_hint), Modifier.weight(1f), fieldFocus) { tick++ }
            MuiField(yearText, { v -> yearText = v.filter { it.isDigit() }.take(4) }, stringResource(R.string.iptv_fix_match_year_hint), Modifier.width(110.dp), numeric = true) { tick++ }
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            listOf<Pair<String, Boolean?>>(
                stringResource(R.string.iptv_fix_match_filter_all) to null,
                stringResource(R.string.iptv_fix_match_filter_shows) to true,
                stringResource(R.string.iptv_fix_match_filter_movies) to false,
            ).forEach { (label, value) -> MuiPill(label, series == value, height = 38.dp, onClick = { series = value }) }
            MuiPill(stringResource(R.string.remote_action_search), false, height = 38.dp, requester = searchButton, onClick = { tick++ })
        }
        Spacer(Modifier.height(14.dp))
        when {
            searching && results.isEmpty() -> MuiText(stringResource(R.string.iptv_settings_support_poster_searching), color = Mui.Dim)
            results.isEmpty() && searched -> MuiText(stringResource(R.string.iptv_fix_match_no_results), color = Mui.Dim, maxLines = 3)
            results.isEmpty() -> Unit
            else -> LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxWidth().height(470.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 4.dp),
            ) {
                itemsIndexed(results, key = { _, c -> (if (c.series) "tv" else "mv") + c.tmdbId }) { i, c ->
                    val isCurrent = current != null && current.first.equals(c.name, ignoreCase = true) && current.second == c.year && current.third == c.series
                    MuiFocusBox(
                        Modifier.fillMaxWidth().then(if (i == 0) Modifier.focusRequester(firstResult) else Modifier),
                        shape = RoundedCornerShape(14.dp), scale = 1f, onClick = { onPick(c) },
                    ) { focused ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (focused) Mui.Focus else Mui.Card).padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            Box(Modifier.size(width = 48.dp, height = 72.dp).clip(RoundedCornerShape(6.dp)).background(Mui.Raised)) {
                                if (c.poster != null) AsyncImage(model = c.poster, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth().height(72.dp))
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                MuiText(c.name, size = 17, strong = true, maxLines = 2)
                                MuiText(
                                    listOfNotNull(
                                        if (c.series) stringResource(R.string.iptv_fix_match_show) else stringResource(R.string.iptv_fix_match_movie),
                                        c.year?.toString(), c.countries.take(2).joinToString("/").ifBlank { null },
                                    ).joinToString(" · "),
                                    size = 13, color = Mui.Dim,
                                )
                            }
                            if (isCurrent) Box(Modifier.clip(RoundedCornerShape(5.dp)).background(Mui.accent).padding(horizontal = 8.dp, vertical = 3.dp)) {
                                MuiText(stringResource(R.string.iptv_fix_match_current).uppercase(), size = 11, strong = true, color = Mui.onAccent)
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (hasFix) MuiPill(stringResource(R.string.iptv_fix_match_back_to_automatic), false, height = 42.dp, onClick = onReset)
            MuiPill(stringResource(R.string.action_cancel), false, height = 42.dp, onClick = onDismiss)
        }
    }
}

/**
 * What [search] found, or nothing when it failed. A search replaced by a newer one stops here: its empty list was
 * written over what the newer one had found.
 */
internal suspend fun <T> foundOrNone(search: suspend () -> List<T>): List<T> =
    try {
        search()
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (_: Exception) {
        emptyList()
    }

/** A text box in the Modern look. */
@Composable
private fun MuiField(
    value: String,
    onValueChange: (String) -> Unit,
    hint: String,
    modifier: Modifier = Modifier,
    requester: FocusRequester? = null,
    numeric: Boolean = false,
    onDone: () -> Unit,
) {
    // The box itself takes no highlight: it was a second stop on the way to the text, where typing did nothing.
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(14.dp)
    Box(modifier) {
        Box(
            Modifier.fillMaxWidth().clip(shape).background(Mui.Card)
                .then(if (focused) Modifier.border(2.5.dp, Mui.accent, shape) else Modifier)
                .padding(horizontal = 16.dp, vertical = 13.dp)
        ) {
            if (value.isEmpty()) MuiText(hint, size = 16, color = Mui.Dim)
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = TextStyle(color = Mui.Text, fontSize = 16.sp),
                cursorBrush = SolidColor(Mui.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done, keyboardType = if (numeric) KeyboardType.Number else KeyboardType.Text),
                keyboardActions = KeyboardActions(onDone = { onDone() }),
                modifier = Modifier.fillMaxWidth().then(if (requester != null) Modifier.focusRequester(requester) else Modifier)
                    .onFocusChanged { focused = it.isFocused },
            )
        }
    }
}
