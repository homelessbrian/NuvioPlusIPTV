package com.nuvio.tv.livetv.ui

import com.nuvio.tv.livetv.data.boundedCache
import com.nuvio.tv.livetv.model.EpgProgram

internal data class GuideDetailsVersion(val generation: Int, val offsetMinutes: Int)

/** Poster prefetch and the visible guide share this cache. A read started before a new guide
 * was published must never replace that guide's details, even if it finishes afterwards. */
internal class GuideDetailsCache(private val load: suspend (String, Long) -> EpgProgram?) {
    private data class Key(val channel: String, val start: Long, val version: GuideDetailsVersion)
    private val entries = boundedCache<Key, EpgProgram>(800)

    suspend fun get(channel: String, program: EpgProgram, version: GuideDetailsVersion): EpgProgram {
        val key = Key(channel, program.startMs, version)
        entries[key]?.let { return it }
        val full = load(channel, program.startMs - version.offsetMinutes * 60_000L) ?: return program
        val merged = program.copy(
            description = full.description,
            category = full.category,
            year = full.year,
            people = full.people,
            episode = program.episode ?: full.episode,
            icon = program.icon ?: full.icon
        )
        entries[key] = merged
        return merged
    }
}
