package com.nuvio.tv.livetv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.outlined.FilterAlt
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.tv.R
import com.nuvio.tv.livetv.model.GuideChannelFilters
import com.nuvio.tv.livetv.model.GuideChannelLanguages
import com.nuvio.tv.livetv.model.GuideListings
import java.util.Locale

private enum class FilterPage { FILTERS, LANGUAGE, LISTINGS }

@Composable
internal fun GuideFiltersPanel(
    state: GuideFilterSession,
    onDismiss: () -> Unit
) {
    val filters by state.selection.collectAsStateWithLifecycle()
    val languages by state.languages.collectAsStateWithLifecycle()
    val coverage by state.coverage.collectAsStateWithLifecycle()
    var page by remember { mutableStateOf(FilterPage.FILTERS) }
    val selectedFocus = remember(page) { FocusRequester() }
    val languageName = guideLanguageLabel(filters.language)
    val listingsName = guideListingsLabel(filters.listings)

    LiveDialog(onDismiss = { if (page == FilterPage.FILTERS) onDismiss() else page = FilterPage.FILTERS }) {
        LaunchedEffect(page) {
            androidx.compose.runtime.withFrameNanos { }
            runCatching { selectedFocus.requestFocus() }
        }
        val title = when (page) {
            FilterPage.FILTERS -> R.string.livetv_guide_filters
            FilterPage.LANGUAGE -> R.string.livetv_guide_filter_language
            FilterPage.LISTINGS -> R.string.livetv_guide_filter_listings
        }
        LiveText(stringResource(title), size = 20.sp, weight = FontWeight.Bold)
        when (page) {
            FilterPage.FILTERS -> {
                filterRow(Modifier.focusRequester(selectedFocus), stringResource(R.string.livetv_guide_filter_language), languageName) {
                    page = FilterPage.LANGUAGE
                }
                if (filters.language.isNotEmpty() && filters.language != GuideChannelLanguages.UNKNOWN) {
                    filterRow(label = stringResource(R.string.livetv_guide_filter_include_unknown), value = stringResource(
                        if (filters.includeUnknown) R.string.livetv_guide_filter_on else R.string.livetv_guide_filter_off
                    )) { state.update(filters.copy(includeUnknown = !filters.includeUnknown)) }
                }
                filterRow(label = stringResource(R.string.livetv_guide_filter_listings), value = listingsName) {
                    page = FilterPage.LISTINGS
                }
                guideListingFilterStatus(filters, coverage)?.let { LiveText(it, size = 12.sp) }
                if (filters.active) filterRow(label = stringResource(R.string.livetv_guide_filter_clear)) {
                    state.update(GuideChannelFilters())
                    runCatching { selectedFocus.requestFocus() }
                }
            }
            FilterPage.LANGUAGE -> {
                LiveText(stringResource(R.string.livetv_guide_filter_language_help), size = 12.sp)
                val names = (languages + filters.language).filter { it.isNotEmpty() && it != GuideChannelLanguages.UNKNOWN }
                    .map { it to guideLanguageLabel(it) }.sortedBy { it.second }
                val choices = listOf("" to guideLanguageLabel(""), GuideChannelLanguages.UNKNOWN to guideLanguageLabel(GuideChannelLanguages.UNKNOWN)) + names
                Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    choices.forEach { (code, name) ->
                        key(code) {
                            val selected = code == filters.language
                            filterRow(if (selected) Modifier.focusRequester(selectedFocus) else Modifier, name, if (selected) "✓" else "") {
                                state.update(filters.copy(language = code))
                                page = FilterPage.FILTERS
                            }
                        }
                    }
                }
            }
            FilterPage.LISTINGS -> {
                LiveText(stringResource(R.string.livetv_guide_filter_listings_help), size = 12.sp)
                GuideListings.entries.forEach { choice ->
                    val selected = choice == filters.listings
                    filterRow(if (selected) Modifier.focusRequester(selectedFocus) else Modifier, guideListingsLabel(choice), if (selected) "✓" else "") {
                        state.update(filters.copy(listings = choice))
                        page = FilterPage.FILTERS
                    }
                }
            }
        }
    }
}

@Composable
private fun filterRow(modifier: Modifier = Modifier, label: String, value: String = "", onClick: () -> Unit) {
    LiveFocusRow(modifier.fillMaxWidth(), onClick = onClick) { focused ->
        LiveText(label, color = focusedTextColor(focused), modifier = Modifier.weight(1f))
        if (value.isNotEmpty()) LiveText(value, color = focusedTextColor(focused), size = 13.sp)
    }
}

@Composable
internal fun guideListingFilterStatus(filters: GuideChannelFilters, coverage: GuideFilterCoverage): String? = when {
    filters.listings == GuideListings.ALL -> null
    coverage.checking -> stringResource(R.string.livetv_guide_filter_checking)
    coverage.result == null -> stringResource(R.string.livetv_guide_filter_unavailable)
    else -> null
}

@Composable
internal fun guideFilterMessage(filters: GuideChannelFilters, coverage: GuideFilterCoverage): String =
    guideListingFilterStatus(filters, coverage) ?: stringResource(R.string.livetv_guide_filter_empty)

@Composable
internal fun guideLanguageLabel(code: String): String = when (code) {
    "" -> stringResource(R.string.livetv_guide_filter_all)
    GuideChannelLanguages.UNKNOWN -> stringResource(R.string.livetv_guide_filter_unknown)
    else -> Locale.forLanguageTag(code).displayLanguage.replaceFirstChar { it.titlecase(Locale.getDefault()) }
}

@Composable
private fun guideListingsLabel(value: GuideListings): String = stringResource(when (value) {
    GuideListings.ALL -> R.string.livetv_guide_filter_all
    GuideListings.AVAILABLE -> R.string.livetv_guide_filter_has_listings
    GuideListings.MISSING -> R.string.livetv_guide_filter_no_listings
    GuideListings.PLACEHOLDER -> R.string.livetv_guide_filter_placeholder
})

/**
 * The small tag after the day above the channel list while Channel filters are on, so channels a
 * filter leaves out aren't mistaken for missing ones. Names the language when that's the only
 * filter, else just "Filtered". In the theme's highlight colors.
 */
@Composable
internal fun GuideFilteredTag(filters: GuideChannelFilters, coverage: GuideFilterCoverage, scale: Float, modifier: Modifier = Modifier) {
    if (!filters.active) return
    val text = guideListingFilterStatus(filters, coverage)
        ?: if (filters.listings == GuideListings.ALL) guideLanguageLabel(filters.language)
        else stringResource(R.string.livetv_guide_filtered)
    val color = com.nuvio.tv.ui.theme.NuvioTheme.colors.FocusRing
    androidx.compose.foundation.layout.Row(
        modifier = modifier
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(50))
            .background(com.nuvio.tv.ui.theme.NuvioTheme.colors.FocusBackground)
            .padding(horizontal = 8.dp, vertical = 2.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
    ) {
        androidx.compose.material3.Icon(
            androidx.compose.material.icons.Icons.Outlined.FilterAlt, contentDescription = null,
            tint = color, modifier = Modifier.size((12f * scale).dp)
        )
        androidx.compose.foundation.layout.Spacer(Modifier.width(3.dp))
        LiveText(text, color = color, size = (11f * scale).sp, weight = FontWeight.Bold, maxLines = 1)
    }
}
