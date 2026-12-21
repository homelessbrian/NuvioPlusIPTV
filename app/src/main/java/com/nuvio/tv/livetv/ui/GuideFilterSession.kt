package com.nuvio.tv.livetv.ui

import android.util.Log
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
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch
import java.io.IOException

/** Coverage is valid only for the playlist snapshot that was scanned. */
internal class GuideListingsSnapshot(
    private val channels: List<LiveChannel>,
    private val byKey: Map<String, GuideListings>,
) {
    fun forChannels(channels: List<LiveChannel>): GuideListingsSnapshot? =
        takeIf { this.channels === channels }

    fun listingsFor(key: String): GuideListings = byKey[key] ?: GuideListings.MISSING
}

// Pending or unavailable provider data leaves the language-filtered channels usable.
internal fun GuideListingsSnapshot?.allowsChannel(key: String, requested: GuideListings): Boolean =
    requested == GuideListings.ALL || this == null || listingsFor(key) == requested

internal data class GuideFilterCoverage(
    val result: GuideListingsSnapshot? = null,
    val checking: Boolean = true,
)

/** One set of filters and scan results for the guide and Settings, across navigation. */
internal class GuideFilterSession(
    repository: LiveTvRepository,
    private val prefs: LiveTvPreferences,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) {
    private val edits = Channel<(GuideChannelFilters) -> GuideChannelFilters>(Channel.UNLIMITED)
    val selection = prefs.guideChannelFilters.stateIn(scope, SharingStarted.Eagerly, GuideChannelFilters())

    init {
        // Apply rapid remote presses in order, with the saved filter as the source of truth.
        scope.launch {
            for (edit in edits) {
                try {
                    prefs.editGuideChannelFilters(edit)
                } catch (failure: IOException) {
                    Log.w("GuideFilterSession", "Couldn't save guide filters", failure)
                }
            }
        }
    }

    fun update(transform: (GuideChannelFilters) -> GuideChannelFilters) {
        edits.trySend(transform)
    }

    val languages = repository.guideChannels.map { channels ->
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

    private val coverageRequests = combine(
        selection.map { it.listings != GuideListings.ALL }.distinctUntilChanged(),
        repository.guideChannels,
        repository.guideGeneration,
        repository.status.map { it.loadedOnce && !it.loading }.distinctUntilChanged(),
        combine(halfHours, prefs.settings.map { it.epgOffsetMinutes }.distinctUntilChanged()) { _, offset -> offset }
    ) { enabled, channels, _, loaded, offset -> CoverageRequest(enabled, channels, loaded, offset) }

    @OptIn(ExperimentalCoroutinesApi::class)
    val coverage = flow {
        var lastResult: GuideListingsSnapshot? = null
        emitAll(coverageRequests.transformLatest<CoverageRequest, GuideFilterCoverage> { request ->
            // While rescanning the same playlist, keep the previous result. A new playlist can
            // show channels immediately, without treating unexamined ones as missing listings.
            lastResult = lastResult?.forChannels(request.channels).takeIf { request.enabled }
            emit(GuideFilterCoverage(lastResult))
            if (request.enabled && request.loaded) {
                val start = System.currentTimeMillis() - request.offset * 60_000L
                val listings = repository.providerGuideCoverage(request.channels, start, start + 24 * 3_600_000L)
                lastResult = listings?.let { GuideListingsSnapshot(request.channels, it) }
                emit(GuideFilterCoverage(lastResult, checking = false))
            }
        })
    }.stateIn(scope, SharingStarted.WhileSubscribed(5_000, replayExpirationMillis = 0), GuideFilterCoverage())
}
