package com.nuvio.tv.livetv.data

import android.os.SystemClock
import com.nuvio.tv.ui.screens.settings.MemoryBudget
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * Keeps Live TV and On Demand's heavy background jobs (playlist, guide and catalog downloads,
 * reading and saving them) out of the way while Nuvio's own player is on screen. On slower TV
 * boxes they competed with the video for the processor, storage and network, and movies and
 * episodes stuttered. Jobs already under way pause at their next step and carry on once the
 * player closes. Updates you start yourself (Update now) aren't held back.
 */
object BackgroundWork {
    // A large channel snapshot wakes several independent builders together. Share one
    // worker on small heaps so their temporary data doesn't all peak at the same time.
    // Only derived indexes use this dispatcher. Guide reads and playback stay independent.
    internal val channelIndexing by lazy {
        val cpu = kotlinx.coroutines.Dispatchers.Default
        if (MemoryBudget.isLowRamTier) cpu.limitedParallelism(1) else cpu
    }

    @Volatile private var liveTuneUntil: TimeMark? = null
    @Volatile private var lastRemoteInputAt = -REMOTE_QUIET_MS

    private const val REMOTE_QUIET_MS = 250L
    private const val MAX_REMOTE_HOLD_MS = 500L

    fun noteRemoteInput(at: Long) {
        lastRemoteInputAt = at
    }

    /** Let focused work run first, with a deadline so held keys cannot starve a refresh. */
    suspend fun awaitRemoteIdle(manual: kotlinx.coroutines.flow.StateFlow<Boolean>? = null) {
        if (!MemoryBudget.isLowRamTier || !remoteInputActive()) return
        val deadline = SystemClock.uptimeMillis() + MAX_REMOTE_HOLD_MS
        while (manual?.value != true) {
            val now = SystemClock.uptimeMillis()
            val remaining = minOf(deadline - now, lastRemoteInputAt + REMOTE_QUIET_MS - now)
            if (remaining <= 0) return
            if (manual == null) delay(remaining)
            else withTimeoutOrNull(remaining) { manual.first { it } }
        }
    }

    /**
     * Holds optional work until the remote has been still for a moment, on every box, so it does
     * not land between two presses. Bounded: a held key cannot put it off for good.
     */
    suspend fun awaitRemoteQuiet() {
        var waited = 0L
        while (waited < MAX_QUIET_WAIT_MS && remoteInputActive()) {
            delay(QUIET_STEP_MS)
            waited += QUIET_STEP_MS
        }
    }

    private const val MAX_QUIET_WAIT_MS = 1_500L
    private const val QUIET_STEP_MS = 50L

    /** Someone is moving around the app: a press in the last moment, with room for an unhurried next one. */
    private fun browsing(): Boolean = SystemClock.uptimeMillis() - lastRemoteInputAt < BROWSING_MS

    /**
     * Long searches on a background thread call this between small steps. While someone is moving
     * around, it works for a moment and then rests for longer, so the search's processor use and
     * memory churn don't land on every press. It always moves on, and runs flat out once the remote
     * is put down. Blocks its thread: never call it on the main thread.
     */
    internal class RemotePacer(
        private val active: () -> Boolean = { browsing() },
        private val clock: () -> Long = { SystemClock.uptimeMillis() },
        private val rest: (Long) -> Unit = { Thread.sleep(it) },
    ) {
        @Volatile private var workedFrom = 0L

        fun step() {
            if (!active()) { workedFrom = 0L; return }
            val now = clock()
            if (workedFrom == 0L) { workedFrom = now; return }
            if (now - workedFrom < WORK_MS) return
            rest(REST_MS)
            workedFrom = clock()
        }

        companion object {
            const val WORK_MS = 30L
            const val REST_MS = 150L
        }
    }

    private const val BROWSING_MS = 1_500L

    fun remoteInputActive(): Boolean = SystemClock.uptimeMillis() - lastRemoteInputAt < REMOTE_QUIET_MS

    /** Short foreground priority for opening a channel, including provider link resolution. */
    fun protectLiveTune() {
        liveTuneUntil = TimeSource.Monotonic.markNow() + 1_500.milliseconds
    }

    private val artworkPrefetchSlot = Semaphore(1)

    /** Drop overlapping speculative requests and leave visible artwork outside this slot. */
    internal suspend fun prefetchArtworkWhenIdle(load: suspend () -> Unit) {
        if (nuvioPlaying.value || liveHold.value || liveTuneUntil?.hasNotPassedNow() == true) return
        if (!artworkPrefetchSlot.tryAcquire()) return
        try {
            load()
        } finally {
            artworkPrefetchSlot.release()
        }
    }

    /** A bounded wait between optional stages. An explicit update can wake a waiting worker. */
    suspend fun awaitLiveTune(manual: kotlinx.coroutines.flow.StateFlow<Boolean>? = null) {
        val remainingMs = liveTuneUntil?.elapsedNow()?.inWholeMilliseconds ?: return
        if (remainingMs >= 0) return
        if (manual == null) delay(-remainingMs)
        else withTimeoutOrNull(-remainingMs) { manual.first { it } }
    }

    /** Published by the current UI lifecycle, including when the recorder is created after Resume. */
    val appResumed = MutableStateFlow(false)
    /** A visible idle conversion keeps the display awake until its work has stopped. */
    val recordingConversionActive = MutableStateFlow(false)

    /** Nuvio's player is open (set from the app's navigation). */
    val nuvioPlaying = MutableStateFlow(false)

    /** A movie/episode is open in Nuvio's player. Multiview keeps its own browsing work. */
    val onDemandPlaying = MutableStateFlow(false)

    /** Keep both holds in step when navigation changes, without a false gap between episodes. */
    fun updatePlaybackRoute(route: String, activeMultiview: Boolean = false) {
        val onDemand = route.startsWith("player/")
        onDemandPlaying.value = onDemand
        nuvioPlaying.value = onDemand || activeMultiview
    }

    /** Optional browsing work waits without polling; recordings and playback work don't use it. */
    suspend fun awaitOnDemandIdle() {
        onDemandPlaying.first { !it }
    }

    internal class ProjectionReleased : kotlinx.coroutines.CancellationException("Guide projection released")

    private class BrowsingReadDeferred : RuntimeException(null, null, false, false)

    /**
     * An optional database read can discard its unfinished result when a movie starts. The
     * checkpoint unwinds the cursor before waiting, so no database lock or partial guide is
     * retained. The read starts again after playback; mandatory recording reads don't use it.
     */
    suspend fun <T> browsingRead(
        discardOnTrim: Boolean = false,
        block: (checkpoint: () -> Unit) -> T
    ): T {
        val jobContext = currentCoroutineContext()
        while (true) {
            if (discardOnTrim && onDemandPlaying.value) {
                val trimmed = kotlinx.coroutines.flow.combine(onDemandPlaying, PlaybackMemory.compact) { playing, compact ->
                    playing to compact
                }.first { (playing, compact) -> !playing || compact }.second
                if (trimmed) throw ProjectionReleased()
            } else awaitOnDemandIdle()
            jobContext.ensureActive()
            try {
                return block {
                    jobContext.ensureActive()
                    if (onDemandPlaying.value) throw BrowsingReadDeferred()
                }
            } catch (_: BrowsingReadDeferred) {
                // Retry the whole read, never publish a partial result as complete.
            }
        }
    }

    /**
     * Two low-priority threads for work nobody is waiting on: automatic playlist and guide
     * updates, and finding channels for Sports games when the Sports page isn't open. Android
     * gives the screen and the video first claim on the processor over these, so on a slower box
     * scrolling and playback stay smooth while they run (they just take a little longer).
     */
    val quiet: kotlinx.coroutines.CoroutineDispatcher by lazy {
        val count = java.util.concurrent.atomic.AtomicInteger()
        java.util.concurrent.Executors.newFixedThreadPool(2) { r ->
            Thread({
                // Just short of Android's "background" class (10): that class is held to a small
                // slice of the processor whenever anything else is busy, which stretched a guide
                // update from a minute or two to ten on slower boxes. 9 still yields to the screen.
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND - 1)
                r.run()
            }, "nuvio-quiet-${count.incrementAndGet()}").apply { isDaemon = true }
        }.asCoroutineDispatcher()
    }

    /** Marks work started by an automatic update (see [quietUpdate] and [cpu]). */
    private class QuietMark : kotlin.coroutines.AbstractCoroutineContextElement(QuietMark) {
        companion object Key : kotlin.coroutines.CoroutineContext.Key<QuietMark>
    }

    /** Where an automatic update runs: the [quiet] threads, and everything it calls knows it (see [cpu]). */
    val quietUpdate: kotlin.coroutines.CoroutineContext get() = quiet + QuietMark()

    /**
     * Where the heavy reading in an update (playlists into channels, guide files into the guide)
     * runs: on the [quiet] threads when an automatic update asked for it, otherwise the usual ones.
     * These steps used to switch to the usual threads themselves, so an automatic update ran at
     * full priority after all, right alongside the video.
     */
    suspend fun cpu(): kotlinx.coroutines.CoroutineDispatcher =
        if (isAutomaticUpdate()) quiet else kotlinx.coroutines.Dispatchers.IO

    suspend fun isAutomaticUpdate(): Boolean = currentCoroutineContext()[QuietMark] != null

    /**
     * Reading listings out of the guide database for the channels (all of them, once the guide
     * opens; more as you scroll ahead). Big reads and lots of memory churn: at normal priority
     * they competed with the screen and made the guide stutter while they ran, so they get
     * their own low-priority threads, which the screen takes precedence over.
     */
    val reads: kotlinx.coroutines.CoroutineDispatcher by lazy {
        val count = java.util.concurrent.atomic.AtomicInteger()
        java.util.concurrent.Executors.newFixedThreadPool(2) { r ->
            Thread({
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
                r.run()
            }, "nuvio-reads-${count.incrementAndGet()}").apply { isDaemon = true }
        }.asCoroutineDispatcher()
    }

    /**
     * Only for people with "Start in Full Screen" on: true from the moment the app opens until
     * the last channel is playing full screen (at most 20 s), and then for as long as Live TV
     * stays full screen. Set from the app's navigation (LiveTvLoadingHost). The start-up work
     * used to run right while the channel was starting, which made it choppy on slower boxes.
     */
    val liveHold = MutableStateFlow(false)

    /** The 20 s hold at app start has been used up (it only happens once per app launch). */
    @Volatile var launchHoldDone = false

    /** Waits while Nuvio's player is open, or while the start-in-full-screen hold is on. */
    suspend fun awaitIdle() {
        if (nuvioPlaying.value || liveHold.value) {
            kotlinx.coroutines.flow.combine(nuvioPlaying, liveHold) { a, b -> !a && !b }.first { it }
        }
    }

    /** Waits only for the start-in-full-screen hold (Nuvio's player doesn't hold this work back). */
    suspend fun awaitLiveHold() {
        if (liveHold.value) liveHold.first { !it }
    }

    /**
     * Heavy jobs running now (building the guide, finding channels for Sports games). An automatic
     * On Demand import waits for them to finish instead of competing with them for the processor:
     * all at once, they slowed each other (and the video) right down.
     */
    val heavyJobs = MutableStateFlow(0)

    /** The guide is being built from the guide files right now. */
    val guideBuilding = MutableStateFlow(false)

    /** One heavy job at a time: the next one waits for the one under way, instead of both running together. */
    private val oneAtATime = kotlinx.coroutines.sync.Mutex()

    suspend fun <T> heavy(block: suspend () -> T): T {
        heavyJobs.update { it + 1 }
        try {
            // At start-up the guide and Sports' channel search both started within moments of
            // each other (often with the scores update too), and together they kept a slower box
            // busy for minutes. One after the other they take the same work, but never pile up.
            return oneAtATime.withLock { block() }
        } finally { heavyJobs.update { (it - 1).coerceAtLeast(0) } }
    }

    /** Waits (up to 10 minutes) until no heavy job is running. */
    suspend fun awaitNoHeavy() {
        if (heavyJobs.value == 0) return
        kotlinx.coroutines.withTimeoutOrNull(10 * 60_000L) { heavyJobs.first { it == 0 } }
    }
}
