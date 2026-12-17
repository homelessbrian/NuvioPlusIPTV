package com.nuvio.tv.livetv.ui

import com.nuvio.tv.livetv.data.isExplicitGuidePlaceholder
import com.nuvio.tv.livetv.guide.GuideEventTitles
import com.nuvio.tv.livetv.model.EpgProgram
import com.nuvio.tv.livetv.model.LiveChannel

internal data class EnglishEventLabel(val replaceName: Boolean, val englishName: String?)

internal enum class EventName { READABLE, NON_ENGLISH, SLOT_NUMBER }

/** A provider can accidentally label a non-English translation as English. */
internal fun EpgProgram.preferredEnglishEventTitle(): String? {
    val alternative = englishTitle
    if (alternative != null && !GuideEventTitles.isClearlyNonEnglish(alternative)) return alternative
    return title.takeUnless { onlyNonEnglishTitles || alternative == it || GuideEventTitles.isClearlyNonEnglish(it) }
}

/** Text and visibility for the guide. The provider programme is still used for tuning and recordings. */
internal data class GuidePresentation(
    val programOverrides: Map<String, List<EpgProgram>> = emptyMap(),
    val eventLabels: Map<String, EnglishEventLabel> = emptyMap(),
    val hiddenEventKeys: Set<String> = emptySet(),
)

/** Both the guide schedule and the language filter use the same parsed playlist snapshot. */
internal class GuideEventChannels(private val channels: List<LiveChannel>) {
    val slots = EventGuidePrograms.slots(channels)

    fun eventNames(): Map<String, EventName> = buildMap {
        for (channel in channels) {
            val title = GuideEventTitles.dedicatedTitle(channel.name, channel.group, slots[channel.key]?.title) ?: continue
            put(channel.key, when {
                GuideEventTitles.isClearlyNonEnglish(title) -> EventName.NON_ENGLISH
                GuideEventTitles.isGenericSlotTitle(title) -> EventName.SLOT_NUMBER
                else -> EventName.READABLE
            })
        }
    }
}

internal fun englishEventGuide(
    eventNames: Map<String, EventName>,
    provider: Map<String, List<EpgProgram>>,
    inferredOverrides: Map<String, List<EpgProgram>>,
    offscreenHidden: Set<String>? = null,
): GuidePresentation {
    val overrides = inferredOverrides.toMutableMap()
    val hidden = mutableSetOf<String>()
    val labels = mutableMapOf<String, EnglishEventLabel>()
    for ((key, name) in eventNames) {
        if (offscreenHidden != null && key !in inferredOverrides && key !in provider) {
            if (key in offscreenHidden) hidden += key
            continue
        }
        val programs = inferredOverrides[key] ?: provider[key].orEmpty()
        val visible = programs.filter { it.preferredEnglishEventTitle() != null }
        val removed = visible.size != programs.size
        if (removed) overrides[key] = visible
        if (name == EventName.NON_ENGLISH || (removed && name == EventName.SLOT_NUMBER)) {
            val titles = visible.asSequence().mapNotNull { it.preferredEnglishEventTitle() }
                .filterNot(::isExplicitGuidePlaceholder).distinct().take(2).toList()
            if (titles.isEmpty()) {
                hidden += key
                continue
            }
            if (name == EventName.NON_ENGLISH) {
                // A reusable event feed may carry several different games. Only rename it to a
                // particular game when there is a single candidate in the available schedule.
                labels[key] = EnglishEventLabel(replaceName = true, englishName = titles.singleOrNull())
                continue
            }
        }
        if (visible.any { it.englishTitle != null }) {
            labels[key] = EnglishEventLabel(replaceName = false, englishName = null)
        }
    }
    return GuidePresentation(overrides, labels, hidden)
}
