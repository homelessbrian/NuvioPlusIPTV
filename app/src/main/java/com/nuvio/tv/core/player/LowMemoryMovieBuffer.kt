package com.nuvio.tv.core.player

import com.nuvio.tv.data.local.PlayerSettings
import com.nuvio.tv.livetv.data.RoomyBox
import com.nuvio.tv.livetv.model.LiveTvLoadReport

/**
 * On a box with little memory, a movie's buffer follows the memory that is free even when the
 * "adaptive buffer" switch is off. A large film fills the standard buffer with several times the
 * data a small one does, and on a box sold with 2 GB or less that left Android short of memory
 * while it played. The buffer then only shrinks when memory really runs short, and grows back
 * when there is room. Boxes with more memory, and anyone who set up their own buffers or
 * performance mode, are left exactly as they were.
 */
internal object LowMemoryMovieBuffer {
    fun followsMemory(settings: PlayerSettings, roomy: Boolean = RoomyBox.roomy): Boolean {
        if (settings.adaptiveVodBufferEnabled) return true
        val guarded = guards(roomy, settings.bufferEngineEnabled, settings.nuvioPerformanceModeEnabled)
        if (guarded) LiveTvLoadReport.add("Movie buffer follows free memory (low-memory box, standard buffer settings)")
        return guarded
    }

    /** Only a low-memory box on the standard buffer settings. */
    internal fun guards(roomy: Boolean, customBuffers: Boolean, performanceMode: Boolean): Boolean =
        !roomy && !customBuffers && !performanceMode
}
