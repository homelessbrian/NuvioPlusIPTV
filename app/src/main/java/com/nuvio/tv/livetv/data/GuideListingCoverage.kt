package com.nuvio.tv.livetv.data

import com.nuvio.tv.livetv.model.GuideListings
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.ChannelPlacement

private val otherGuidePlaceholders = setOf(
    "", "schedule unavailable", "no schedule", "check back later", "no event",
    "no scheduled event", "no scheduled events", "no event scheduled", "no events scheduled",
)

internal fun isExplicitGuidePlaceholder(title: String): Boolean =
    LiveTvRepository.isPlaceholderTitle(title) || title.trim().removeSuffix(".").lowercase() in otherGuidePlaceholders

/** A small amount of evidence per feed, never a retained copy of its programme rows. */
internal class GuideListingCoverage(channels: List<LiveChannel>) {
    private val names = channels.associateBy(LiveChannel::key)
    private val entries = HashMap<String, GuideListings>()
    private val channelLabels = HashMap<String, Set<String>>()

    fun add(keys: List<String>, title: String, hasShowDetails: Boolean) {
        if (keys.none { entries[it] != GuideListings.AVAILABLE && ChannelPlacement.baseKeyOf(it) in names }) return
        val placeholder = isExplicitGuidePlaceholder(title)
        val titleLabel = if (placeholder || hasShowDetails) "" else label(title)
        for (key in keys) {
            val channel = names[ChannelPlacement.baseKeyOf(key)] ?: continue
            if (entries[key] == GuideListings.AVAILABLE) continue
            val nameOnly = !placeholder && !hasShowDetails && titleLabel in channelLabels.getOrPut(key) {
                listOfNotNull(channel.name, channel.tvgName).mapTo(HashSet(), ::label)
            }
            entries[key] = if (placeholder || nameOnly) GuideListings.PLACEHOLDER else GuideListings.AVAILABLE
        }
    }

    fun result(): Map<String, GuideListings> = entries

    private fun label(value: String): String =
        ChannelNameCleaner.clean(value).lowercase().replace(nonWord, " ").trim()

    private companion object {
        val nonWord = Regex("""[^\p{L}\p{N}]+""")
    }
}
