package com.nuvio.tv.livetv.sports.probe

import com.nuvio.tv.livetv.model.LiveChannel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withTimeoutOrNull

/** Call on the owning scope's dispatcher. Only the engine switches dispatchers. */
internal class SportsProbeQueue(
    scope: CoroutineScope,
    private val engine: SportsChannelProbe,
    private val canCheck: suspend (LiveChannel) -> Boolean,
    private val busy: () -> Boolean,
    private val observation: (LiveChannel) -> SportsProbeResult? = { null },
    private val epoch: () -> Any = { 0 },
    private val now: () -> Long = System::currentTimeMillis,
    private val publishable: (LiveChannel) -> Boolean = { true },
    private val playingChannelKey: () -> String? = { null },
    private val cache: SportsProbeCache = SportsProbeCache(),
    private val profileId: Int = 0,
    private val accountHoldReason: (LiveChannel) -> String? = { null },
) {
    private data class Key(val channel: LiveChannel, val epoch: Any)
    private data class Work(val key: Key, val generation: Long)
    private val completed = mutableMapOf<Key, SportsProbeResult>()
    private val changed = Channel<Unit>(Channel.CONFLATED)
    private val _results = MutableStateFlow<Map<String, SportsProbeResult>>(emptyMap())
    val results: StateFlow<Map<String, SportsProbeResult>> = _results.asStateFlow()
    private val _blockedByPlayback = MutableStateFlow(false)
    val blockedByPlayback: StateFlow<Boolean> = _blockedByPlayback.asStateFlow()
    private val _rechecking = MutableStateFlow(false)
    val rechecking: StateFlow<Boolean> = _rechecking.asStateFlow()
    private var event: String? = null
    private var channels = linkedMapOf<String, LiveChannel>()
    private var historyKeys = emptyMap<String, String>()
    private var priority = emptyList<String>()
    private var automatic = false
    private var requested = false
    private var probeTimeoutMs: Long? = null
    // The value records whether the previous result calls for the longer probe.
    private val pendingRecheck = mutableMapOf<String, Boolean>()
    private var closed = false
    private var generation = 0L
    private var pageEpoch: Any = epoch()
    private var active: Deferred<SportsProbeResult>? = null
    private var activeWork: Work? = null
    private var cancelledForPriority = false
    val isProbeRunning: Boolean get() = activeWork != null

    // This actor never gets replaced. A cancelled child must finish before its next iteration.
    private val worker: Job = scope.launch {
        for (signal in changed) {
            while (isActive && !closed) {
                syncEpoch()
                seed()
                val channel = (priority + channels.keys).asSequence().distinct()
                    .mapNotNull { channels[it] }.firstOrNull { _results.value[it.key]?.status == SportsProbeStatus.QUEUED }
                    ?: break
                val work = Work(Key(channel, pageEpoch), generation)
                val permitted = permitted(channel)
                if (!current(work)) continue
                if (!permitted) {
                    pendingRecheck.remove(channel.key)
                    completed[work.key] = deferred("Channel is no longer available")
                    continue
                }
                val historyKey = historyKeys.getValue(channel.key)
                val saved = if (channel.key in pendingRecheck) null else cache.find(historyKey, now())
                if (saved != null) {
                    completed[work.key] = saved
                    continue
                }
                if (busy()) { seed(); break }
                if (channel.key == playingChannelKey() || accountHoldReason(channel) != null) continue
                val retryTimeout = pendingRecheck[channel.key] == true
                _results.value = _results.value + (channel.key to SportsProbeResult(SportsProbeStatus.CHECKING))
                val timeLimit = probeTimeoutMs
                var budgetExpired = false
                val result = try {
                    supervisorScope {
                        val child = async(start = CoroutineStart.LAZY) {
                            when {
                                retryTimeout -> engine.recheckTimeout(channel)
                                timeLimit == null -> engine.check(channel)
                                else -> withTimeoutOrNull(timeLimit) { engine.check(channel) } ?: run {
                                    budgetExpired = true
                                    SportsProbeResult(SportsProbeStatus.UNVERIFIED, detail = SPORTS_PROBE_TIMED_OUT)
                                }
                            }
                        }
                        cancelledForPriority = false
                        active = child
                        activeWork = work
                        try { child.start(); child.await() } finally {
                            // Awaiting cancellation must not allow a later check to overlap cleanup.
                            if (!child.isCompleted) child.cancel()
                            child.join()
                            active = null
                            activeWork = null
                        }
                    }
                } catch (cancelled: CancellationException) {
                    currentCoroutineContext().ensureActive()
                    if (current(work) && !busy() && !cancelledForPriority && accountHoldReason(channel) == null) {
                        pendingRecheck.remove(channel.key)
                        completed[work.key] = deferred("Check cancelled")
                    }
                    continue
                } catch (_: Exception) {
                    SportsProbeResult(SportsProbeStatus.UNVERIFIED)
                }
                if (!current(work) || !permitted(channel) || !current(work)) {
                    if (current(work)) {
                        pendingRecheck.remove(channel.key)
                        completed[work.key] = deferred("Channel changed; check again")
                    }
                    continue
                }
                // Capacity admission applies before opening a stream. Once it closes, a
                // fresh status request must not discard the evidence the stream returned.
                if (cancelledForPriority) continue
                val observed = result.copy(checkedAtMs = result.checkedAtMs.takeIf { it > 0 } ?: now())
                val rechecked = pendingRecheck.remove(channel.key) != null
                // A shortened autoplay check is not a full probe result for future pages.
                completed[work.key] = if (budgetExpired) observed
                    else cache.remember(historyKey, observed, now(), refreshAge = rechecked)
                seed()
            }
        }
    }

    fun open(eventId: String, channels: List<LiveChannel>, automatic: Boolean, probeTimeoutMs: Long? = null) {
        if (closed) return
        val next = channels.distinctBy { it.key }.associateByTo(linkedMapOf()) { it.key }
        val newPage = event != eventId
        val changedChannels = this.channels != next
        val changedAutomatic = this.automatic != automatic || this.probeTimeoutMs != probeTimeoutMs
        if (newPage || changedChannels || changedAutomatic) {
            cancelCurrent()
            completed.clear()
            if (newPage) priority = emptyList()
            if (newPage || changedAutomatic) {
                pendingRecheck.clear()
                requested = automatic
            } else {
                pendingRecheck.keys.removeAll { key -> this.channels[key] != next[key] }
            }
            event = eventId
            if (changedChannels) historyKeys = next.mapValues { (key, channel) ->
                historyKeys[key]?.takeIf { this.channels[key] == channel } ?: SportsProbeCache.key(profileId, channel)
            }
            this.channels = next
            this.automatic = automatic
            this.probeTimeoutMs = probeTimeoutMs
        }
        refresh()
    }

    /** Retry the current game's failed, unverified and unchecked streams. */
    fun recheck(eventId: String): Boolean {
        if (closed || event != eventId || _rechecking.value) return false
        val checks = _results.value
        var added = false
        for (channel in channels.values) {
            val previous = checks[channel.key]
            if (previous.needsRecheck() && publishable(channel)) {
                val newlyQueued = channel.key !in pendingRecheck
                pendingRecheck[channel.key] =
                    previous?.status == SportsProbeStatus.UNVERIFIED && previous.detail == SPORTS_PROBE_TIMED_OUT
                if (newlyQueued) {
                    completed.remove(Key(channel, pageEpoch))
                }
                if (newlyQueued || previous?.waitingForAccount == true) added = true
            }
        }
        if (!added) return false
        // An active check is already reading a fresh result. Keep it, then recheck the other streams in order.
        refresh()
        return true
    }

    fun close(eventId: String) {
        if (event != eventId) return
        cancelCurrent()
        event = null
        channels.clear()
        historyKeys = emptyMap()
        priority = emptyList()
        requested = false
        pendingRecheck.clear()
        completed.clear()
        seed()
    }

    fun prioritize(keys: List<String>) {
        if (closed) return
        priority = keys.distinct().filter { it in channels }
        changed.trySend(Unit)
    }

    fun refresh() {
        if (closed) return
        syncEpoch()
        val checking = activeWork?.key?.channel
        if (checking != null && (busy() || checking.key == playingChannelKey() || accountHoldReason(checking) != null)) {
            cancelledForPriority = true
            active?.cancel()
        }
        if (activeWork?.let { !publishable(it.key.channel) } == true) active?.cancel()
        seed()
        changed.trySend(Unit)
    }

    fun invalidate() {
        if (closed) return
        cancelCurrent()
        completed.clear()
        pageEpoch = epoch()
        refresh()
    }

    fun stop() {
        requested = false
        pendingRecheck.clear()
        cancelCurrent()
        seed()
    }

    /**
     * Stop for playback. The check drops its connection as soon as it's cancelled; its own
     * clean-up can take longer on a slow box, so playback waits at most [HANDOFF_WAIT_MS].
     */
    suspend fun stopAndJoin() {
        val previous = active
        stop()
        if (previous != null) withTimeoutOrNull(HANDOFF_WAIT_MS) { previous.join() }
    }

    /** Resume an in-page check after the preview has taken over its provider connection. */
    fun resume(eventId: String) {
        if (closed || event != eventId || !automatic) return
        requested = true
        refresh()
    }

    fun close() {
        if (closed) return
        stop()
        closed = true
        event = null
        channels.clear()
        historyKeys = emptyMap()
        completed.clear()
        _results.value = emptyMap()
        changed.close()
        worker.cancel()
    }

    private fun cancelCurrent() { generation++; active?.cancel() }

    private fun syncEpoch() {
        val next = epoch()
        if (pageEpoch != next) {
            cancelCurrent()
            pageEpoch = next
            completed.clear()
        }
    }

    private fun current(work: Work): Boolean = !closed && (requested || work.key.channel.key in pendingRecheck) && event != null &&
        work.generation == generation && work.key.epoch == epoch() &&
        channels[work.key.channel.key] == work.key.channel && publishable(work.key.channel)

    private suspend fun permitted(channel: LiveChannel): Boolean = try {
        canCheck(channel)
    } catch (cancelled: CancellationException) {
        currentCoroutineContext().ensureActive()
        false
    } catch (_: Exception) { false }

    private fun seed() {
        val waiting = (requested || pendingRecheck.isNotEmpty()) && busy()
        val playing = playingChannelKey()
        val time = now()
        val values = linkedMapOf<String, SportsProbeResult>()
        var blocked = false
        for (channel in channels.values) {
            val key = Key(channel, pageEpoch)
            if (!publishable(channel)) {
                pendingRecheck.remove(channel.key)
                completed.remove(key)
                continue
            }
            val historyKey = historyKeys.getValue(channel.key)
            val pageResult = completed[key]
            val sharedResult = if (channel.key in pendingRecheck) null else cache.find(historyKey, time)
            val previous = if (sharedResult != null && (sharedResult.failedOver || pageResult?.failedOver == true)) {
                sharedResult
            } else pageResult ?: sharedResult
            if (previous != null) completed[key] = previous
            val observed = observation(channel)?.let { live ->
                val savedRate = previous?.takeIf { it.width == live.width && it.height == live.height }?.frameRate
                live.copy(
                    checkedAtMs = live.checkedAtMs.takeIf { it > 0 } ?: time,
                    frameRate = live.frameRate.takeIf { it > 0f } ?: savedRate ?: 0f
                )
            }
            if (observed?.status == SportsProbeStatus.WORKING) {
                pendingRecheck.remove(channel.key)
                completed[key] = cache.remember(historyKey, observed, time)
            }
            val value = observed?.takeIf { previous?.failedOver != true || it.playbackVerified } ?: previous
                ?: when {
                    !requested && channel.key !in pendingRecheck -> null
                    waiting -> deferred("Video playing").also { blocked = true }
                    channel.key == playing -> deferred("Video info pending")
                    else -> accountHoldReason(channel)?.let { reason ->
                        SportsProbeResult(SportsProbeStatus.DEFERRED, detail = reason, waitingForAccount = true)
                    } ?: SportsProbeResult(
                        if (activeWork?.let { current(it) && it.key == key } == true) SportsProbeStatus.CHECKING
                        else SportsProbeStatus.QUEUED
                    )
                }
            if (value != null) values[channel.key] = value
        }
        _results.value = values
        _blockedByPlayback.value = blocked
        _rechecking.value = pendingRecheck.keys.any { values[it]?.waitingForAccount != true }
    }

    private fun deferred(message: String) = SportsProbeResult(SportsProbeStatus.DEFERRED, detail = message)

    companion object {
        /** How long a picked channel waits for a cancelled check before it starts anyway. */
        const val HANDOFF_WAIT_MS = 1_000L
    }
}
