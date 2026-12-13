package com.nuvio.tv.livetv.multiview

import com.nuvio.tv.livetv.model.ChannelPlacement

/** Keeps each launch selection in its original pane until the channel can be assigned. */
internal class MultiviewInitialChannels(primary: String?, queued: List<String>) {
    val keys = (listOfNotNull(primary) + queued).map(ChannelPlacement::baseKeyOf)
        .distinct().take(MultiviewQueue.MAX)
    private val pending = keys.withIndex().associate { (pane, key) -> pane to key }.toMutableMap()

    fun layout(preferred: MultiviewLayout, minimumPanes: Int): MultiviewLayout {
        val count = maxOf(keys.size, minimumPanes.coerceIn(1, MultiviewQueue.MAX))
        return if (keys.isEmpty() || preferred.paneCount == count) preferred
        else MultiviewLayout.entries.first { it.paneCount == count }
    }

    fun cancel(pane: Int) {
        pending.remove(pane)
    }

    fun cancelFrom(firstPane: Int) {
        pending.keys.removeAll { it >= firstPane }
    }

    fun assignReady(assign: (pane: Int, key: String) -> Boolean): Set<Int> {
        if (pending.isEmpty()) return emptySet()
        return buildSet {
            val iterator = pending.entries.iterator()
            while (iterator.hasNext()) {
                val (pane, key) = iterator.next()
                if (assign(pane, key)) {
                    add(pane)
                    iterator.remove()
                }
            }
        }
    }
}
