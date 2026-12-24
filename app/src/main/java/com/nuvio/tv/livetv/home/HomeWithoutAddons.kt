package com.nuvio.tv.livetv.home

import androidx.compose.foundation.focusable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import com.nuvio.tv.ui.screens.home.HomeUiState
import kotlinx.coroutines.delay

/*
 * Home with no add-ons installed, for someone who only uses a playlist.
 */

/** Nuvio's "no add-ons" message gives way to Continue Watching when there is something to continue. */
internal fun HomeUiState.showingContinueWatching(noAddonsError: String): HomeUiState =
    if (error == noAddonsError && catalogRows.isEmpty() && continueWatchingEnabled && continueWatchingItems.isNotEmpty()) {
        copy(error = null)
    } else this

@Composable
fun rememberHomeShowingContinueWatching(loaded: State<HomeUiState>): State<HomeUiState> {
    val noAddonsError = stringResource(R.string.home_empty_no_sources_title)
    return remember(loaded, noAddonsError) { derivedStateOf { loaded.value.showingContinueWatching(noAddonsError) } }
}

/**
 * For Home's message when there's nothing to show: it takes the focus, so the remote's arrows
 * still reach the side menu (with nothing focused, key presses went nowhere).
 */
@Composable
fun rememberHomeMessageFocus(): Modifier {
    val requester = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(80); runCatching { requester.requestFocus() } }
    return Modifier.focusRequester(requester).focusable()
}
