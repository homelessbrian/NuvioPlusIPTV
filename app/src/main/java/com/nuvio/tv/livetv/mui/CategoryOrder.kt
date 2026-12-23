package com.nuvio.tv.livetv.mui

import com.nuvio.tv.livetv.model.ChannelGroup

/** Match muiGroupEntries, including folded playlists, but omit built-in rows from storage. */
internal class CategoryOrder(groups: List<ChannelGroup>, headings: Boolean, id: String) {
    private val sections = run {
        val regular = groups.filterNot { it.special }
        if (!headings || regular.mapNotNull { it.sourceId }.distinct().size <= 1) {
            listOf(regular.map { it.id })
        } else {
            // First appearance determines heading order. Rejoin split runs before moving.
            val bySection = regular.groupBy({ it.section }, { it.id })
            listOf(bySection[null].orEmpty()) + bySection.filterKeys { it != null }.values
        }
    }
    val peers = sections.firstOrNull { id in it }.orEmpty()
    val index = peers.indexOf(id)

    fun moveTo(target: Int): List<String> {
        require(index >= 0 && target in peers.indices)
        return sections.flatMap { ids ->
            if (ids !== peers) ids else ids.toMutableList().apply { add(target, removeAt(index)) }
        }
    }
}
