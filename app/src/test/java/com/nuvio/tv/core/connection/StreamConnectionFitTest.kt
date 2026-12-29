package com.nuvio.tv.core.connection

import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.domain.model.StreamBehaviorHints
import org.junit.Assert.assertEquals
import org.junit.Test

class StreamConnectionFitTest {
    private fun stream(name: String, sizeGb: Double?): Stream = Stream(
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
        addonLogo = null
    )

    @Test
    fun movesHeavyStreamsToBottomAndKeepsUnknownInPlace() {
        // 120 min movie on 30 Mbps connection => maxBitrate = 20 Mbps (~18 GB max)
        val heavy = stream("remux-60gb", 60.0)   // ~66 Mbps
        val unknown = stream("unknown", null)    // stays in place
        val light = stream("webdl-6gb", 6.0)     // ~6.6 Mbps

        val result = StreamConnectionFit(runtimeMinutes = 120, connectionMbps = 30.0)
            .apply(listOf(heavy, unknown, light))

        assertEquals(listOf("unknown", "webdl-6gb", "remux-60gb"), result.map { it.name })
    }
}
