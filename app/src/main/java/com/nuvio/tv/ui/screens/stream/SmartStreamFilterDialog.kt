@file:OptIn(androidx.tv.material3.ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.ui.screens.stream

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.withFrameNanos
import android.content.Context
import android.view.inputmethod.InputMethodManager
import androidx.tv.material3.Border
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.FilterChip
import androidx.tv.material3.FilterChipDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.core.streams.smart.SmartAudio
import com.nuvio.tv.core.streams.smart.SmartCodec
import com.nuvio.tv.core.streams.smart.SmartHdrFilter
import com.nuvio.tv.core.streams.smart.SmartResolution
import com.nuvio.tv.core.streams.smart.SmartSortMode
import com.nuvio.tv.core.streams.smart.SmartSource
import com.nuvio.tv.core.streams.smart.SmartStreamFilters
import com.nuvio.tv.core.streams.smart.SmartStreamSettings
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.theme.NuvioTheme

/**
 * Compact D-pad-friendly bar showing Smart Streams filter/sort trigger and active summary chips.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SmartStreamFilterBar(
    settings: SmartStreamSettings,
    connectionMbps: Double?,
    shownCount: Int,
    totalCount: Int,
    onSearchQueryChange: (String) -> Unit,
    onOpenFilters: () -> Unit,
    onReset: () -> Unit,
    modifier: Modifier = Modifier,
    searchBarFocusRequester: FocusRequester? = null,
) {
    val badgeCount = settings.badgeCount
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(46.dp)
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StreamSearchBox(
            query = settings.filters.searchQuery,
            onQueryChange = onSearchQueryChange,
            externalFocusRequester = searchBarFocusRequester,
            modifier = Modifier.widthIn(min = 240.dp, max = 350.dp),
        )

        FilterChip(
            selected = badgeCount > 0,
            onClick = onOpenFilters,
            leadingIcon = {
                Icon(
                    imageVector = Icons.Default.FilterList,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
            },
            colors = FilterChipDefaults.colors(
                containerColor = Color.White.copy(alpha = 0.08f),
                selectedContainerColor = Color.White.copy(alpha = 0.22f),
                focusedContainerColor = Color.White,
                focusedSelectedContainerColor = Color.White,
                contentColor = Color.White,
                selectedContentColor = Color.White,
                focusedContentColor = Color.Black,
                focusedSelectedContentColor = Color.Black,
            ),
            border = FilterChipDefaults.border(
                border = Border(
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
                    shape = RoundedCornerShape(999.dp),
                ),
                selectedBorder = Border(
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.55f)),
                    shape = RoundedCornerShape(999.dp),
                ),
                focusedBorder = Border(
                    border = BorderStroke(1.5.dp, Color.White),
                    shape = RoundedCornerShape(999.dp),
                ),
            ),
            shape = FilterChipDefaults.shape(shape = RoundedCornerShape(999.dp)),
        ) {
            val label = if (badgeCount > 0) "Filters ($badgeCount)" else "Filters & Sort"
            Text(text = label, style = MaterialTheme.typography.labelMedium)
        }

        if (badgeCount > 0) {
            FilterChip(
                selected = false,
                onClick = onReset,
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                    )
                },
                colors = FilterChipDefaults.colors(
                    containerColor = Color.White.copy(alpha = 0.06f),
                    focusedContainerColor = Color.White,
                    contentColor = Color.White.copy(alpha = 0.85f),
                    focusedContentColor = Color.Black,
                ),
                shape = FilterChipDefaults.shape(shape = RoundedCornerShape(999.dp)),
            ) {
                Text(text = "Reset", style = MaterialTheme.typography.labelMedium)
            }
        }

        val metaParts = buildList {
            if (settings.sortMode != SmartSortMode.SOURCE_ORDER) add(settings.sortMode.label)
            if (totalCount > 0 && shownCount != totalCount) {
                add("$shownCount / $totalCount shown")
            }
            if (connectionMbps != null) {
                add("~${connectionMbps.toInt()} Mbps fit")
            }
        }
        if (metaParts.isNotEmpty()) {
            Text(
                text = metaParts.joinToString("  •  "),
                style = MaterialTheme.typography.labelSmall,
                color = NuvioTheme.extendedColors.textSecondary,
                modifier = Modifier.padding(start = 6.dp),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SmartStreamFilterDialog(
    settings: SmartStreamSettings,
    onUpdate: ((SmartStreamSettings) -> SmartStreamSettings) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit,
) {
    val filters = settings.filters
    NuvioDialog(
        onDismiss = onDismiss,
        title = "Smart Stream Filters",
        subtitle = "Filter & rank sources for your Android TV (ported from NuvioMobile-Enhanced)",
        width = 640.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 420.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            FilterSection("Search streams") {
                StreamSearchBox(
                    query = filters.searchQuery,
                    onQueryChange = { q ->
                        onUpdate { it.copy(filters = it.filters.copy(searchQuery = q)) }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            FilterSection("Sort order") {
                SmartSortMode.entries.forEach { mode ->
                    ToggleChip(
                        label = mode.label,
                        selected = settings.sortMode == mode,
                        onClick = { onUpdate { it.copy(sortMode = mode) } },
                    )
                }
            }

            FilterSection("Quick toggles") {
                ToggleChip(
                    label = "Instant / Cached only",
                    selected = filters.instantOnly,
                    onClick = {
                        onUpdate { it.copy(filters = it.filters.copy(instantOnly = !it.filters.instantOnly)) }
                    },
                )
                ToggleChip(
                    label = "Hide CAM / TS / SCR",
                    selected = filters.hideLowQuality,
                    onClick = {
                        onUpdate { it.copy(filters = it.filters.copy(hideLowQuality = !it.filters.hideLowQuality)) }
                    },
                )
            }

            FilterSection("Resolution") {
                SmartResolution.entries.forEach { res ->
                    ToggleChip(
                        label = res.label,
                        selected = res in filters.resolutions,
                        onClick = {
                            onUpdate {
                                val next = it.filters.resolutions.toggle(res)
                                it.copy(filters = it.filters.copy(resolutions = next))
                            }
                        },
                    )
                }
            }

            FilterSection("HDR / Color") {
                SmartHdrFilter.entries.forEach { hdr ->
                    ToggleChip(
                        label = hdr.label,
                        selected = hdr in filters.hdr,
                        onClick = {
                            onUpdate {
                                val next = it.filters.hdr.toggle(hdr)
                                it.copy(filters = it.filters.copy(hdr = next))
                            }
                        },
                    )
                }
            }

            FilterSection("Codec") {
                SmartCodec.entries.forEach { codec ->
                    ToggleChip(
                        label = codec.label,
                        selected = codec in filters.codecs,
                        onClick = {
                            onUpdate {
                                val next = it.filters.codecs.toggle(codec)
                                it.copy(filters = it.filters.copy(codecs = next))
                            }
                        },
                    )
                }
            }

            FilterSection("Audio") {
                SmartAudio.entries.forEach { audio ->
                    ToggleChip(
                        label = audio.label,
                        selected = audio in filters.audio,
                        onClick = {
                            onUpdate {
                                val next = it.filters.audio.toggle(audio)
                                it.copy(filters = it.filters.copy(audio = next))
                            }
                        },
                    )
                }
            }

            FilterSection("Source") {
                SmartSource.entries.forEach { source ->
                    ToggleChip(
                        label = source.label,
                        selected = source in filters.sources,
                        onClick = {
                            onUpdate {
                                val next = it.filters.sources.toggle(source)
                                it.copy(filters = it.filters.copy(sources = next))
                            }
                        },
                    )
                }
            }

            FilterSection("Max file size") {
                listOf(null to "Any", 2 to "2 GB", 5 to "5 GB", 10 to "10 GB", 20 to "20 GB", 40 to "40 GB").forEach { (gb, label) ->
                    ToggleChip(
                        label = label,
                        selected = filters.maxSizeGb == gb,
                        onClick = {
                            onUpdate { it.copy(filters = it.filters.copy(maxSizeGb = gb)) }
                        },
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
        ) {
            Button(
                onClick = onReset,
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
                colors = ButtonDefaults.colors(
                    containerColor = Color.White.copy(alpha = 0.1f),
                    contentColor = Color.White,
                    focusedContainerColor = Color.White,
                    focusedContentColor = Color.Black,
                ),
            ) {
                Text("Reset all")
            }
            Button(
                onClick = onDismiss,
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                colors = ButtonDefaults.colors(
                    containerColor = Color.White.copy(alpha = 0.22f),
                    contentColor = Color.White,
                    focusedContainerColor = Color.White,
                    focusedContentColor = Color.Black,
                ),
            ) {
                Text("Done")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FilterSection(
    title: String,
    content: @Composable () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            color = NuvioTheme.extendedColors.textSecondary,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            content()
        }
    }
}

@Composable
private fun ToggleChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        colors = FilterChipDefaults.colors(
            containerColor = Color.White.copy(alpha = 0.08f),
            selectedContainerColor = Color.White.copy(alpha = 0.28f),
            focusedContainerColor = Color.White,
            focusedSelectedContainerColor = Color.White,
            contentColor = Color.White,
            selectedContentColor = Color.White,
            focusedContentColor = Color.Black,
            focusedSelectedContentColor = Color.Black,
        ),
        border = FilterChipDefaults.border(
            border = Border(
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
                shape = RoundedCornerShape(999.dp),
            ),
            selectedBorder = Border(
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.65f)),
                shape = RoundedCornerShape(999.dp),
            ),
            focusedBorder = Border(
                border = BorderStroke(1.5.dp, Color.White),
                shape = RoundedCornerShape(999.dp),
            ),
        ),
        shape = FilterChipDefaults.shape(shape = RoundedCornerShape(999.dp)),
    ) {
        Text(text = label, style = MaterialTheme.typography.labelMedium)
    }
}

private fun <T> Set<T>.toggle(value: T): Set<T> =
    if (value in this) this - value else this + value

/**
 * Bigger TV-friendly stream search box that NEVER auto-opens the IME keyboard on D-pad hover/focus.
 * You can smoothly glide Left/Right across Search -> Filters & Sort -> Reset, and pressing OK/Enter
 * enters edit mode and opens the keyboard explicitly.
 */
@Composable
private fun StreamSearchBox(
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    externalFocusRequester: FocusRequester? = null,
) {
    var focused by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var fieldEverFocused by remember { mutableStateOf(false) }
    var pressingConfirm by remember { mutableStateOf(false) }
    val fieldFocusRequester = remember { FocusRequester() }
    val buttonFocusRequester = externalFocusRequester ?: remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val context = LocalContext.current
    val view = LocalView.current

    LaunchedEffect(editing) {
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        if (editing) {
            fieldEverFocused = false
            // Wait until BasicTextField is actually composed and attached before requesting focus + IME!
            repeat(2) { withFrameNanos { } }
            runCatching { fieldFocusRequester.requestFocus() }
            withFrameNanos { }
            keyboard?.show()
            runCatching { imm?.showSoftInput(view, InputMethodManager.SHOW_FORCED) }
        } else {
            fieldEverFocused = false
            keyboard?.hide()
            runCatching { imm?.hideSoftInputFromWindow(view.windowToken, 0) }
        }
    }

    Row(
        modifier = modifier
            .height(42.dp)
            .background(
                color = when {
                    editing -> Color.White.copy(alpha = 0.22f)
                    focused -> Color.White
                    else -> Color.White.copy(alpha = 0.08f)
                },
                shape = RoundedCornerShape(999.dp),
            )
            .border(
                width = if (focused || editing) 1.5.dp else 1.dp,
                color = if (focused || editing) Color.White else Color.White.copy(alpha = 0.18f),
                shape = RoundedCornerShape(999.dp),
            )
            .then(
                if (!editing) {
                    Modifier
                        .focusRequester(buttonFocusRequester)
                        .onFocusChanged { focused = it.isFocused }
                        .onPreviewKeyEvent { ev ->
                            val isConfirm = ev.key == Key.DirectionCenter ||
                                ev.key == Key.Enter ||
                                ev.key == Key.NumPadEnter
                            if (isConfirm) {
                                if (ev.type == KeyEventType.KeyDown) {
                                    pressingConfirm = true
                                } else if (ev.type == KeyEventType.KeyUp && pressingConfirm) {
                                    pressingConfirm = false
                                    editing = true
                                }
                                true
                            } else {
                                false
                            }
                        }
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { editing = true }
                } else {
                    Modifier.onPreviewKeyEvent { ev ->
                        if (ev.key == Key.Back && ev.type == KeyEventType.KeyUp) {
                            editing = false
                            runCatching { buttonFocusRequester.requestFocus() }
                            true
                        } else {
                            false
                        }
                    }
                }
            )
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val iconTint = if (focused && !editing) Color.Black else Color.White.copy(alpha = 0.78f)
        Icon(
            imageVector = Icons.Default.Search,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(18.dp),
        )
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (editing) {
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = TextStyle(color = Color.White, fontSize = 14.sp),
                    cursorBrush = SolidColor(Color.White),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(
                        onSearch = {
                            editing = false
                            runCatching { buttonFocusRequester.requestFocus() }
                        },
                        onDone = {
                            editing = false
                            runCatching { buttonFocusRequester.requestFocus() }
                        },
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(fieldFocusRequester)
                        .onFocusChanged { state ->
                            if (state.isFocused) {
                                fieldEverFocused = true
                            } else if (fieldEverFocused && editing) {
                                editing = false
                            }
                        },
                )
            } else {
                Text(
                    text = query.ifEmpty { "Search streams…" },
                    color = when {
                        focused -> Color.Black
                        query.isNotEmpty() -> Color.White
                        else -> Color.White.copy(alpha = 0.52f)
                    },
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (query.isNotEmpty()) {
            FilterChip(
                selected = false,
                onClick = {
                    onQueryChange("")
                    editing = false
                },
                shape = FilterChipDefaults.shape(shape = RoundedCornerShape(999.dp)),
                colors = FilterChipDefaults.colors(
                    containerColor = Color.Transparent,
                    focusedContainerColor = Color.White,
                    contentColor = if (focused && !editing) Color.Black else Color.White.copy(alpha = 0.85f),
                    focusedContentColor = Color.Black,
                ),
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Clear search",
                    modifier = Modifier.size(14.dp),
                )
            }
        }
    }
}
