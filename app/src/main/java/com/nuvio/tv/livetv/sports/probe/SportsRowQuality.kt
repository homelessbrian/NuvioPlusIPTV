package com.nuvio.tv.livetv.sports.probe

import com.nuvio.tv.livetv.sports.ChannelMatch
import com.nuvio.tv.livetv.sports.SportsAddonSource
import com.nuvio.tv.livetv.sports.reportedSportsQuality
import com.nuvio.tv.livetv.sports.sportsMatchQuality
import kotlin.math.roundToInt

/** What we can tell the viewer about this particular copy, including where each value came from. */
internal data class SportsRowQuality(
    val height: Int,
    val frameRate: Float,
    val label: String,
    val source: String,
    /** The picture size came from checking the stream itself (not the channel's name or a saved guess). */
    val sizeMeasured: Boolean = false,
    /** The frame rate came from checking the stream itself. */
    val rateMeasured: Boolean = false,
) {
    /** The short badge for the picture size: 4K, FHD, HD or SD; null when the size is unknown. */
    val tier: String?
        get() = when {
            height >= 1800 -> "4K"
            height >= 900 -> "FHD"
            height >= 650 -> "HD"
            height > 0 -> "SD"
            else -> null
        }

    /** The frame rate badge ("25fps", "30fps", "50fps", "60fps") whenever the rate is known. */
    val rateBadge: String?
        get() = frameRate.takeIf { it >= 10f && it <= 240f }?.let { "${it.roundToInt()}fps" }
}

// Keep full precision for ordering. Two different rates can have the same rounded badge.
internal val sportsQualityOrder = compareByDescending<SportsRowQuality?> { it?.height ?: 0 }
    .thenByDescending { it?.frameRate ?: 0f }

internal fun sportsRowQuality(match: ChannelMatch, probe: SportsProbeResult?): SportsRowQuality? {
    val advertised = reportedSportsQuality(match.channel.name)
    val fallback = sportsMatchQuality(match.channel.name, match.quality)
    val height = probe?.height ?: 0
    val measuredRate = probe?.frameRate?.takeIf { it in 1f..240f }
    if (height > 0) {
        // Sample dimensions alone cannot establish whether the stream is progressive or interlaced.
        val size = if (probe != null && probe.width > 0) "${probe.width}×$height" else "$height lines"
        val matchingReport = advertised?.takeIf { it.height == height && it.frameRate > 0 }
        val label = if (measuredRate == null) size else "$size · ${formatRate(measuredRate)} fps"
        val source = if (measuredRate == null && matchingReport != null)
            "${formatRate(matchingReport.frameRate)} fps reported" else "Measured"
        return SportsRowQuality(height, measuredRate ?: matchingReport?.frameRate ?: 0f, label, source,
            sizeMeasured = true, rateMeasured = measuredRate != null)
    }
    if (fallback == null) {
        return measuredRate?.let { SportsRowQuality(0, it, "${formatRate(it)} fps", "Measured", rateMeasured = true) }
    }
    val source = if (advertised == fallback || match.channel.sourceId == SportsAddonSource.SOURCE_ID) "Reported" else "Saved"
    return if (measuredRate == null) SportsRowQuality(fallback.height, fallback.frameRate, fallback.label, source)
    else SportsRowQuality(fallback.height, measuredRate, "${formatRate(measuredRate)} fps", "${fallback.label} ${source.lowercase()}", rateMeasured = true)
}

private fun formatRate(value: Float): String {
    val rounded = (value * 100f).roundToInt() / 100f
    return if (rounded == rounded.toInt().toFloat()) rounded.toInt().toString() else rounded.toString()
}
