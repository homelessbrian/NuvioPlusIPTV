package com.nuvio.tv.livetv.sports.probe

import com.nuvio.tv.livetv.model.LiveChannel

/** Transport evidence for one actual source, separate from the guide's game matching. */
enum class SportsProbeStatus { QUEUED, CHECKING, WORKING, UNAVAILABLE, UNVERIFIED, PROTECTED, DEFERRED }

internal const val SPORTS_PROBE_ACCOUNT_BUSY = "Busy · check later"

data class SportsProbeResult(
    val status: SportsProbeStatus,
    val width: Int = 0,
    val height: Int = 0,
    val checkedAtMs: Long = 0,
    /** Controlled, credential-free wording; never an exception message or stream URL. */
    val detail: String? = null,
    val playbackVerified: Boolean = false,
    /** Frames per second observed from video presentation timestamps. Zero means unknown. */
    val frameRate: Float = 0f,
    /** Playback left this source for an actual backup. */
    val failedOver: Boolean = false,
    /** Provider-requested pause for background checks, in milliseconds. */
    val retryAfterMs: Long = 0L,
    /** A queue-local hold waiting for capacity or account status. It is never stream-health evidence. */
    val waitingForAccount: Boolean = false,
)

internal fun SportsProbeResult?.needsRecheck(): Boolean {
    if (this?.waitingForAccount == true) return false
    return when (this?.status) {
        null, SportsProbeStatus.UNAVAILABLE, SportsProbeStatus.UNVERIFIED, SportsProbeStatus.QUEUED, SportsProbeStatus.DEFERRED -> true
        SportsProbeStatus.WORKING, SportsProbeStatus.PROTECTED, SportsProbeStatus.CHECKING -> false
    }
}

internal const val SPORTS_PROBE_TIMED_OUT = "Timed out"

fun interface SportsChannelProbe {
    /** Must release its network/media resources before cancellation completes. */
    suspend fun check(channel: LiveChannel): SportsProbeResult

    /** Manual retry of a source whose previous check timed out. */
    suspend fun recheckTimeout(channel: LiveChannel): SportsProbeResult = check(channel)
}
