package com.nuvio.tv.livetv.data

import android.app.ActivityManager
import android.content.Context
import com.nuvio.tv.core.image.PlaybackImageCache
import com.nuvio.tv.ui.screens.settings.MemoryBudget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * Navigation owns this session. A seek, pause, panel or replacement player has no
 * lifecycle of its own here. Cache owners subscribe in their own scope, so eviction
 * never constructs a screen or repository that the user has not opened.
 */
internal object PlaybackMemory {
    private val trimming = MutableStateFlow(false)
    val compact = trimming.asStateFlow()

    // Home has explicit row keys. Quick channels and guide filters also use offscreen pairs.
    enum class Destination { OTHER, HOME, GUIDE, PLAYER }
    val destination = MutableStateFlow(Destination.OTHER)

    fun navigate(next: Destination) {
        if (next != Destination.PLAYER) trimming.value = false
        destination.value = next
    }

    internal fun constrained(lowTier: Boolean, lowRam: Boolean, total: Long, available: Long, threshold: Long) =
        lowTier || lowRam || total in 1..(2L shl 30) || (threshold > 0 && available <= threshold)

    /** Called in a route-keyed effect, cancelled on exit, including host disposal. */
    suspend fun watch(context: Context) {
        delay(2_000)
        val small = withContext(Dispatchers.Default) {
            val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val ram = ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
            constrained(MemoryBudget.isLowRamTier, manager.isLowRamDevice || ram.lowMemory,
                ram.totalMem, ram.availMem, ram.threshold)
        }
        if (!small) MemoryPressure.events.first { it != MemoryPressure.Reason.LEFT_SCREEN }
        if (destination.value != Destination.PLAYER || !BackgroundWork.onDemandPlaying.value) return
        trimming.value = true
        PlaybackImageCache.trimForPlayback()
    }
}
