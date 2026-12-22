package com.nuvio.tv.ui.components

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.structuralEqualityPolicy

/**
 * Which items are on screen, for a row's focus restorer. The restorer's fallback is evaluated
 * during composition, and reading layoutInfo there recomposes the row on every measure pass.
 */
@Composable
internal fun rememberVisibleFocusIndices(state: LazyListState): State<List<Int>> =
    remember(state) {
        derivedStateOf(structuralEqualityPolicy()) {
            state.layoutInfo.visibleItemsInfo.map { it.index }
        }
    }
