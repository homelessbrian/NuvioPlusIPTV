package com.nuvio.tv.livetv.data

import android.app.ActivityManager
import android.content.Context
import com.nuvio.tv.livetv.player.LiveWatching
import com.nuvio.tv.livetv.startup.AppSettled
import com.nuvio.tv.ui.screens.player.NuvioExoPlayerPerformanceHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import okhttp3.Dispatcher
import java.util.concurrent.atomic.AtomicInteger

/**
 * A box with plenty of memory fitted whose limit for one app is still small (384 MB on a 4 GB
 * box). The app's limit puts it in the low-memory group, which also holds it to one or two jobs
 * at a time. Such a box can fetch pictures and Sports scores a few more at a time once Home has
 * loaded and while no video is playing. What it decodes at once and keeps in memory is unchanged.
 */
internal object RoomyBox {
    // A box sold with 3 GB reports about 2.8 GB; one sold with 2 GB, about 1.9 GB.
    private const val MIN_RAM_BYTES = 2_560L shl 20
    private const val MIN_HEAP_BYTES = 384L shl 20

    /** False until [init], so anything read earlier behaves as on a small box. */
    @Volatile
    var roomy = false
        private set

    /** A Live TV channel (the guide's preview too) or Nuvio's player is on. */
    val videoPlaying: Boolean
        get() = BackgroundWork.nuvioPlaying.value || LiveWatching.active.value != null

    // Home's own pictures load after it is first drawn. An app opened straight elsewhere never
    // draws Home, so the second limit counts from the start.
    private const val AFTER_HOME_MS = 8_000L
    private const val WITHOUT_HOME_MS = 15_000L

    /** How many pictures are downloaded at once, in all and from one server. */
    internal fun imageDownloads(lowTier: Boolean, roomy: Boolean, videoPlaying: Boolean, homeSettled: Boolean): Pair<Int, Int> = when {
        !lowTier -> 32 to 16
        roomy && homeSettled && !videoPlaying -> 6 to 6
        else -> 2 to 2
    }

    /**
     * Called as each picture download starts: a roomy box keeps the small limit while Home loads
     * and while video plays, and allows more the rest of the time. A large box is left alone.
     */
    internal fun paceImageDownloads(
        dispatcher: Dispatcher,
        lowTier: Boolean,
        roomy: Boolean = this.roomy,
        videoPlaying: () -> Boolean = { this.videoPlaying },
        homeSettled: () -> Boolean = { AppSettled.settledFor(AFTER_HOME_MS, WITHOUT_HOME_MS) },
    ) {
        if (!lowTier || !roomy) return
        val (all, perHost) = imageDownloads(true, true, videoPlaying(), homeSettled())
        if (dispatcher.maxRequests != all) dispatcher.maxRequests = all
        if (dispatcher.maxRequestsPerHost != perHost) dispatcher.maxRequestsPerHost = perHost
    }

    /** How many add-ons a small-limit box asks for streams at once. */
    internal fun addonsAtOnce(roomy: Boolean, videoPlaying: Boolean): Int = if (roomy && !videoPlaying) 6 else 2

    /** The stream search's limit, or null on a large box, which has none. */
    internal fun addonSlots(lowTier: Boolean): PacedSlots? =
        if (lowTier) PacedSlots { addonsAtOnce(roomy, videoPlaying) } else null

    /** Whether Sports asks for one league at a time. */
    internal fun oneLeagueAtATime(smallMemory: Boolean, roomy: Boolean, videoPlaying: Boolean): Boolean =
        smallMemory && (!roomy || videoPlaying)

    fun init(context: Context) {
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        roomy = isRoomy(
            manager.isLowRamDevice,
            NuvioExoPlayerPerformanceHelper.getDevicePhysicalRamBytes(context),
            Runtime.getRuntime().maxMemory()
        )
    }

    internal fun isRoomy(lowRamDevice: Boolean, physicalRamBytes: Long, maxHeapBytes: Long): Boolean =
        !lowRamDevice && physicalRamBytes >= MIN_RAM_BYTES && maxHeapBytes >= MIN_HEAP_BYTES
}

/**
 * A semaphore whose size is asked for each time a slot is wanted. When the size shrinks, work
 * already holding a slot finishes and nothing new starts until the count is back under it.
 */
internal class PacedSlots(private val limit: () -> Int) {
    private val held = AtomicInteger()
    // Only ever grows, so a waiter woken late still sees that a slot was freed meanwhile. The
    // held count itself can go down and back up before a waiter looks, which would hide it.
    private val freed = MutableStateFlow(0L)

    suspend fun acquire() {
        while (true) {
            val seen = freed.value
            val now = held.get()
            if (now >= limit()) freed.first { it != seen }
            else if (held.compareAndSet(now, now + 1)) return
        }
    }

    fun release() {
        held.decrementAndGet()
        freed.update { it + 1 }
    }
}
