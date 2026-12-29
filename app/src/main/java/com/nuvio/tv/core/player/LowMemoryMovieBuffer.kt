package com.nuvio.tv.core.player

import android.content.Context
import com.nuvio.tv.data.local.PlayerSettings
import com.nuvio.tv.livetv.model.LiveTvLoadReport
import com.nuvio.tv.ui.screens.player.NuvioExoPlayerPerformanceHelper

/**
 * On a box with little memory, a movie's buffer follows the memory that is free even when the
 * "adaptive buffer" switch is off. A large film fills the standard buffer with several times the
 * data a small one does, and on a box sold with 2 GB or less that left Android short of memory
 * while it played. The buffer then only shrinks when memory really runs short, and grows back
 * when there is room. Boxes with more memory, and anyone who set up their own buffers or
 * performance mode, are left exactly as they were.
 */
internal object LowMemoryMovieBuffer {
    // Under 2 GB: a box sold with 2 GB reports about 1.7 to 1.9 GB, so it is inside, and one sold
    // with 3 GB (about 2.8 GB) is not. Only the box's own memory counts: the app's memory limit
    // says nothing about how much the box has.
    internal const val MAX_RAM_BYTES = 2_048L shl 20

    /**
     * The guard never shrinks the buffer below this. The switch's own smallest size (12 MB) is
     * about two seconds of a 40 GB film, which would trade a hitch for a buffering circle; this is
     * about twelve seconds of one, and over six of the heaviest films.
     */
    internal const val FLOOR_BYTES = 64L shl 20

    fun followsMemory(settings: PlayerSettings, context: Context): Boolean {
        if (settings.adaptiveVodBufferEnabled) return true
        val ram = runCatching { NuvioExoPlayerPerformanceHelper.getDevicePhysicalRamBytes(context) }.getOrDefault(0L)
        val guarded = guards(ram, settings.bufferEngineEnabled, settings.nuvioPerformanceModeEnabled)
        if (guarded) LiveTvLoadReport.add("Movie buffer follows free memory (low-memory box, standard buffer settings)")
        return guarded
    }

    /** The switch itself keeps its standard smallest size; only the guard uses the higher one. */
    fun floorBytes(settings: PlayerSettings): Long? = if (settings.adaptiveVodBufferEnabled) null else FLOOR_BYTES

    /** Only a box known to have little memory, on the standard buffer settings. */
    internal fun guards(ramBytes: Long, customBuffers: Boolean, performanceMode: Boolean): Boolean =
        ramBytes in 1 until MAX_RAM_BYTES && !customBuffers && !performanceMode
}
