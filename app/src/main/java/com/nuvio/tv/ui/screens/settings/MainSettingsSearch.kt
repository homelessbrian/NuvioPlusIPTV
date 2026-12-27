package com.nuvio.tv.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.nuvio.tv.R
import com.nuvio.tv.livetv.ui.TextInputDialog
import com.nuvio.tv.ui.screens.detail.requestFocusAfterFrames
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.flow.first

internal data class SettingsSearchDestination(
    val category: SettingsCategory,
    val section: String? = null,
    val livePage: LiveTvPage? = null,
)

internal data class SettingsSearchResult(
    val category: SettingsCategory,
    val title: String,
    val breadcrumb: String,
    val description: String = "",
    val destination: SettingsSearchDestination? = null,
    /** An earlier name of this row. */
    val was: String = "",
)

internal class SettingsSearchJump(val destination: SettingsSearchDestination, val title: String) {
    var placed by mutableStateOf(false)
    var landed by mutableStateOf(false)
}

internal val LocalSettingsSearchJump = staticCompositionLocalOf<SettingsSearchJump?> { null }

/** Some settings screens compose options by card. Visit each card at most once, stopping at the row. */
@Composable
internal fun rememberSettingsSearchListState(): LazyListState {
    val state = rememberLazyListState()
    val jump = LocalSettingsSearchJump.current
    if (jump != null) {
        LaunchedEffect(jump, state) {
            val count = snapshotFlow { state.layoutInfo.totalItemsCount }.first { it > 0 }
            val originalIndex = state.firstVisibleItemIndex
            val originalOffset = state.firstVisibleItemScrollOffset
            if (originalIndex != 0 && !jump.placed) state.scrollToItem(0)
            var next = 0
            while (!jump.placed && next < count) {
                withFrameNanos { }
                if (jump.placed) break
                val last = state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: next
                next = maxOf(next, last) + 1
                if (next < count) state.scrollToItem(next)
            }
            if (!jump.placed) state.scrollToItem(originalIndex, originalOffset)
        }
    }
    return state
}

@Composable
internal fun Modifier.settingsSearchTarget(title: String, enabled: Boolean): Modifier {
    val jump = LocalSettingsSearchJump.current
    if (jump == null || jump.title != title) return this
    val focus = remember { FocusRequester() }
    val scroll = remember { BringIntoViewRequester() }
    var placed by remember(jump) { mutableStateOf(false) }
    LaunchedEffect(jump, placed) {
        if (placed && !jump.landed) {
            scroll.bringIntoView()
            if (enabled) focus.requestFocusAfterFrames()
            jump.landed = true
        }
    }
    return this.focusRequester(focus).bringIntoViewRequester(scroll).onGloballyPositioned {
        placed = true
        jump.placed = true
    }
}

@Composable
internal fun MainSettingsSearch(
    query: String,
    onQueryChange: (String) -> Unit,
    categories: Map<SettingsCategory, String>,
    essentialMode: Boolean,
    initialFocusRequester: FocusRequester,
    onResult: (SettingsSearchResult) -> Unit,
) {
    val context = LocalContext.current
    val catalogue = remember(context, categories, essentialMode) {
        settingsSearchCatalogue(categories, essentialMode, context::getString)
    }
    val results = remember(catalogue, query) { findSettings(catalogue, query) }
    val list = rememberLazyListState()
    var editing by remember { mutableStateOf(false) }
    val title = stringResource(R.string.main_settings_search_title)
    val hint = stringResource(R.string.main_settings_search_hint)
    val search = stringResource(R.string.main_settings_search_submit)
    LaunchedEffect(query) { list.scrollToItem(0) }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)) {
        SettingsDetailHeader(title = title, subtitle = hint)
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxSize(),
            state = list,
            contentPadding = PaddingValues(bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)
        ) {
            item(key = "search") {
                SettingsActionRow(
                    title = title,
                    subtitle = query.ifBlank { null },
                    leadingIcon = Icons.Default.Search,
                    modifier = Modifier.focusRequester(initialFocusRequester),
                    onClick = { editing = true }
                )
            }
            if (query.isNotBlank() && results.isEmpty()) item(key = "empty") {
                SettingsNote(stringResource(R.string.main_settings_search_empty))
            }
            items(results) { result ->
                SettingsActionRow(
                    title = result.title,
                    subtitle = result.breadcrumb.ifBlank { result.description },
                    onClick = { onResult(result) }
                )
            }
        }
    }
    if (editing) {
        TextInputDialog(
            title = title,
            initial = query,
            hint = hint,
            confirmLabel = search,
            onDismiss = { editing = false },
            onConfirm = { value ->
                onQueryChange(value.trim())
                editing = false
            }
        )
    }
}

internal fun findSettings(catalogue: List<SettingsSearchResult>, query: String): List<SettingsSearchResult> {
    val normalizedQuery = query.trim().lowercase()
    if (normalizedQuery.isEmpty()) return emptyList()
    val words = normalizedQuery.split(Regex("\\s+"))
    return catalogue.mapNotNull { entry ->
        val title = entry.title.lowercase()
        val was = entry.was.lowercase()
        val context = "${entry.breadcrumb} ${entry.description}".lowercase()
        val rank = when {
            title == normalizedQuery || was == normalizedQuery -> 0
            title.startsWith(normalizedQuery) || was.startsWith(normalizedQuery) -> 1
            words.all(title::contains) || words.all(was::contains) -> 2
            words.all { it in title || it in context } -> 3
            else -> return@mapNotNull null
        }
        entry to rank
    }.sortedWith(compareBy({ it.second }, { it.first.title }, { it.first.breadcrumb }))
        .map { it.first }
}
