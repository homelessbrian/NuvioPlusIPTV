package com.nuvio.tv.livetv.player

import kotlin.math.abs

/** Local downloaded media, rather than a provider's live-edge estimate, controls the rate. */
internal class AdaptiveLiveBufferPolicy {
    private var lastSampleMs: Long? = null
    private var lowSinceMs: Long? = null
    private var filling = false
    private var recovering = false
    private var reachedTarget = false
    private var speed = 1f
    private var memoryLimited = false

    fun reset(rearm: Boolean = false) {
        lastSampleMs = null
        lowSinceMs = null
        filling = false
        recovering = false
        reachedTarget = false
        speed = 1f
        if (rearm) memoryLimited = false
    }

    fun byteCap(bufferedMs: Long) {
        if (bufferedMs > 0) memoryLimited = bufferedMs < TARGET_BUFFER_MS
    }

    fun sample(bufferedMs: Long, nowMs: Long, heapPressure: Boolean = false): Float {
        val previous = lastSampleMs
        if (bufferedMs < 0 || (previous != null && nowMs < previous)) {
            reset()
            return 1f
        }
        if (previous != null && nowMs - previous > 2_500) {
            lowSinceMs = null
        }
        lastSampleMs = nowMs
        if (bufferedMs >= TARGET_BUFFER_MS) reachedTarget = true
        if (bufferedMs >= TARGET_BUFFER_MS) memoryLimited = false
        if (memoryLimited || heapPressure) {
            // A byte cap or the heap safeguard can keep the buffer below the ordinary target.
            // Recover toward normal speed until the limiting condition clears.
            lowSinceMs = null
            filling = false
            recovering = false
        } else if (!filling) {
            if (bufferedMs < TARGET_BUFFER_MS) {
                if (lowSinceMs == null) lowSinceMs = nowMs
                // Once the buffer is established, allow a normal gap between segment arrivals.
                // A critically low reserve still uses the short startup delay.
                val entryDelay = if (reachedTarget && bufferedMs > CRITICAL_BUFFER_MS) REENTRY_DELAY_MS else ENTRY_DELAY_MS
                if (nowMs - lowSinceMs!! >= entryDelay) filling = true
            } else lowSinceMs = null
        }
        if (filling) {
            // A user-configured maximum of exactly 20 seconds can be reached for just one sample.
            if (bufferedMs >= TARGET_BUFFER_MS) recovering = true
            else if (bufferedMs <= CRITICAL_BUFFER_MS) recovering = false
        }
        val target = if (filling && !recovering) refillSpeed(bufferedMs) else 1f
        val changePerSecond = if (target < speed) .025f else .015f
        // A late sample gives us no evidence about the buffer during the missed interval.
        val elapsedMs = nowMs - (previous ?: nowMs)
        val step = if (elapsedMs <= 2_500) elapsedMs.coerceAtMost(1_000) / 1_000f * changePerSecond else 0f
        speed = when {
            abs(target - speed) <= step -> target
            target < speed -> speed - step
            else -> speed + step
        }.coerceIn(CRITICAL_SPEED, 1f)
        if (recovering && speed == 1f) {
            filling = false
            recovering = false
            lowSinceMs = null
        }
        return speed
    }

    // Interpolate between anchors so a chunk arriving at a boundary cannot flip speed tiers.
    private fun refillSpeed(bufferedMs: Long): Float = when {
        bufferedMs <= CRITICAL_BUFFER_MS -> CRITICAL_SPEED
        bufferedMs < LOW_RESERVE_MS -> CRITICAL_SPEED + (LOW_SPEED - CRITICAL_SPEED) *
            (bufferedMs - CRITICAL_BUFFER_MS) / (LOW_RESERVE_MS - CRITICAL_BUFFER_MS)
        bufferedMs < MILD_RESERVE_MS -> LOW_SPEED + (MILD_SPEED - LOW_SPEED) *
            (bufferedMs - LOW_RESERVE_MS) / (MILD_RESERVE_MS - LOW_RESERVE_MS)
        else -> MILD_SPEED
    }

    companion object {
        const val TARGET_BUFFER_MS = 20_000L
        private const val ENTRY_DELAY_MS = 1_000L
        private const val REENTRY_DELAY_MS = 7_000L
        private const val MILD_RESERVE_MS = 19_000L
        private const val LOW_RESERVE_MS = 15_000L
        const val CRITICAL_BUFFER_MS = 10_000L
        private const val MILD_SPEED = .97f
        private const val LOW_SPEED = .95f
        const val CRITICAL_SPEED = .90f
    }
}

internal data class AdaptiveLiveRate(val speed: Float = 1f, val pitch: Float = 1f)

/** Owns only rates written here. An external speed or pitch choice wins for this channel. */
internal class AdaptiveLiveBufferSession {
    private val policy = AdaptiveLiveBufferPolicy()
    private var owned: AdaptiveLiveRate? = null
    private val expectedEvents = ArrayDeque<AdaptiveLiveRate>()
    private var manual = false

    fun ownsFloor(rate: AdaptiveLiveRate): Boolean = owned == rate && rate.speed == AdaptiveLiveBufferPolicy.CRITICAL_SPEED

    fun byteCap(bufferedMs: Long) { policy.byteCap(bufferedMs) }

    fun onParametersChanged(value: AdaptiveLiveRate) {
        val expected = expectedEvents.indexOf(value)
        if (expected >= 0) {
            repeat(expected + 1) { expectedEvents.removeFirst() }
            return
        }
        if (owned == null && expectedEvents.isEmpty() && value == NORMAL && !manual) return
        manual = true
        owned = null
        expectedEvents.clear()
        policy.reset()
    }

    fun sample(
        current: AdaptiveLiveRate,
        eligible: Boolean,
        bufferedMs: Long,
        nowMs: Long,
        heapPressure: Boolean = false,
    ): AdaptiveLiveRate? {
        if (owned != null && current != owned) {
            // The player's value can change before its listener callback is delivered.
            manual = true
            owned = null
            policy.reset()
        }
        if (!eligible) return suspend(current)
        if (manual || (owned == null && current != NORMAL)) {
            manual = true
            return null
        }
        val next = AdaptiveLiveRate(policy.sample(bufferedMs, nowMs, heapPressure))
        return if (next == current) null else next
    }

    /** Pause, disable or unsupported output: return only an adaptive-owned rate to normal. */
    fun suspend(current: AdaptiveLiveRate): AdaptiveLiveRate? {
        policy.reset()
        val restore = owned != null && current == owned && current != NORMAL
        if (!restore) owned = null
        return if (restore) NORMAL else null
    }

    fun newChannel(current: AdaptiveLiveRate): AdaptiveLiveRate? {
        val restore = suspend(current)
        policy.reset(rearm = true)
        manual = false
        return restore
    }

    /** Commit only when the player actually accepts writes, before its synchronous callback. */
    fun onApplied(value: AdaptiveLiveRate) {
        owned = value.takeUnless { it == NORMAL }
        // ExoPlayer may coalesce events. Retain a small ordered history across a quick switch.
        if (expectedEvents.size == 16) expectedEvents.removeFirst()
        expectedEvents.addLast(value)
    }

    fun release() {
        owned = null
        manual = false
        expectedEvents.clear()
        policy.reset(rearm = true)
    }

    companion object { private val NORMAL = AdaptiveLiveRate() }
}
