package com.nuvio.tv.livetv.ui

import com.nuvio.tv.livetv.data.LiveTvPreferences
import com.nuvio.tv.livetv.data.LiveTvRepository
import com.nuvio.tv.livetv.model.GuideChannelFilters
import com.nuvio.tv.livetv.model.GuideChannelLanguages
import com.nuvio.tv.livetv.model.GuideListings
import com.nuvio.tv.livetv.model.LiveChannel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch

internal data class GuideFilterCoverage(
    val listingByKey: Map<String, GuideListings>? = null,
    val checking: Boolean = false
) {
    fun includes(key: String, requested: GuideListings): Boolean =
        requested == GuideListings.ALL || listingByKey?.let { (it[key] ?: GuideListings.MISSING) == requested } == true
}

/** One set of filters and scan results for the guide and Settings, across navigation. */
internal class GuideFilterSession(repository: LiveTvRepository, private val prefs: LiveTvPreferences) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val filters = MutableStateFlow(GuideChannelFilters())
    val selection = filters.asStateFlow()

    init {
        // Kept until cleared (and synced like the other guide choices): follow what's saved.
        scope.launch {
            prefs.settings.map { it.guideChannelFilters() }.distinctUntilChanged().collect { filters.value = it }
        }
    }

    fun update(value: GuideChannelFilters) {
        filters.value = value
        scope.launch {
            prefs.updateSettings {
                it.copy(
                    guideFilterLanguage = value.language,
                    guideFilterIncludeUnknown = value.includeUnknown,
                    guideFilterListings = value.listings.name
                )
            }
        }
    }

    val languages = repository.channels.map { channels ->
        channels.asSequence().flatMap { channel ->
            GuideChannelLanguages.forFeed(channel.name, channel.group, channel.guideLanguage).asSequence()
        }.toSet() + GuideChannelLanguages.codes
    }.stateIn(scope, SharingStarted.WhileSubscribed(5_000), GuideChannelLanguages.codes)

    private class CoverageRequest(
        val enabled: Boolean, val channels: List<LiveChannel>, val loaded: Boolean, val offset: Int
    )

    // The guide's clock belongs to its screen. Align the coverage scan to half-hours even
    // when the Settings dialog is the only subscriber.
    private val halfHours = flow {
        val halfHourMs = 30 * 60_000L
        while (true) {
            val now = System.currentTimeMillis()
            emit(Unit)
            delay(halfHourMs - now % halfHourMs)
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    val coverage = combine(
        selection.map { it.listings != GuideListings.ALL }.distinctUntilChanged(),
        repository.channels,
        repository.guideGeneration,
        repository.status.map { it.loadedOnce }.distinctUntilChanged(),
        combine(halfHours, prefs.settings.map { it.epgOffsetMinutes }.distinctUntilChanged()) { _, offset -> offset }
    ) { enabled, channels, _, loaded, offset -> CoverageRequest(enabled, channels, loaded, offset) }
        .transformLatest<CoverageRequest, GuideFilterCoverage> { request ->
            emit(GuideFilterCoverage(checking = request.enabled))
            if (request.enabled && request.loaded) {
                val start = System.currentTimeMillis() - request.offset * 60_000L
                val listings = repository.providerGuideCoverage(request.channels, start, start + 24 * 3_600_000L)
                emit(GuideFilterCoverage(listingByKey = listings))
            }
        }.stateIn(scope, SharingStarted.WhileSubscribed(5_000, replayExpirationMillis = 0), GuideFilterCoverage())
}

internal fun com.nuvio.tv.livetv.model.LiveTvSettings.guideChannelFilters() = GuideChannelFilters(
    language = guideFilterLanguage,
    includeUnknown = guideFilterIncludeUnknown,
    listings = GuideListings.entries.firstOrNull { it.name == guideFilterListings } ?: GuideListings.ALL
)
