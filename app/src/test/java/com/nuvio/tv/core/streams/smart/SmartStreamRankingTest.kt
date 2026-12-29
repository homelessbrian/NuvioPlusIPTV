package com.nuvio.tv.core.streams.smart

import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.domain.model.StreamBehaviorHints
import com.nuvio.tv.domain.model.StreamDebridCacheState
import com.nuvio.tv.domain.model.StreamDebridCacheStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartStreamRankingTest {
    private fun stream(
        name: String,
        sizeGb: Double? = null,
        cached: Boolean = false
    ): Stream = Stream(
        name = name,
        title = name,
        description = null,
        url = "https://cdn.example.com/$name.mkv",
        ytId = null,
        infoHash = null,
        fileIdx = null,
        externalUrl = null,
        behaviorHints = sizeGb?.let {
            StreamBehaviorHints(
                notWebReady = false,
                bingeGroup = null,
                countryWhitelist = null,
                proxyHeaders = null,
                videoSize = (it * 1_000_000_000.0).toLong()
            )
        },
        addonName = "Test",
        addonLogo = null,
        debridCacheStatus = if (cached) {
            StreamDebridCacheStatus(
                providerId = "rd",
                providerName = "Real-Debrid",
                state = StreamDebridCacheState.CACHED
            )
        } else null
    )

    @Test
    fun parsesQualityAndFiltersLowQualityAndResolution() {
        val cam = stream("Movie.2026.1080p.HDCAM.x264")
        val fhd = stream("Movie.2026.1080p.WEB-DL.x264", sizeGb = 5.0, cached = true)
        val uhd = stream("Movie.2026.2160p.BluRay.REMUX.DV.HEVC.Atmos", sizeGb = 55.0, cached = true)

        val uhdInfo = SmartStreamQuality.read(uhd)
        assertEquals(SmartResolution.UHD4K, uhdInfo.resolution)
        assertEquals(SmartHdr.DOLBY_VISION, uhdInfo.hdr)
        assertEquals(SmartCodec.HEVC, uhdInfo.codec)
        assertEquals(SmartSource.REMUX, uhdInfo.source)
        assertTrue(SmartAudio.ATMOS in uhdInfo.audio)

        val filtered = SmartStreamRanking.apply(
            streams = listOf(cam, fhd, uhd),
            settings = SmartStreamSettings(
                sortMode = SmartSortMode.BEST_MATCH,
                filters = SmartStreamFilters(
                    resolutions = setOf(SmartResolution.UHD4K),
                    hideLowQuality = true,
                    instantOnly = true,
                )
            ),
            runtimeMinutes = 120,
            isEpisode = false,
        )
        assertEquals(listOf(uhd.name), filtered.map { it.name })

        val searched = SmartStreamRanking.apply(
            streams = listOf(cam, fhd, uhd),
            settings = SmartStreamSettings(
                filters = SmartStreamFilters(searchQuery = "web-dl 1080p", hideLowQuality = true)
            ),
            runtimeMinutes = 120,
            isEpisode = false,
        )
        assertEquals(listOf(fhd.name), searched.map { it.name })
    }
}
