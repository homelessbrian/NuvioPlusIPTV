package com.nuvio.tv.livetv.sports.probe

import com.nuvio.tv.livetv.inAppLanguage
import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.decoder.DecoderInputBuffer
import androidx.media3.exoplayer.FormatHolder
import androidx.media3.exoplayer.LoadingInfo
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.media3.exoplayer.source.MediaPeriod
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MediaSourceEventListener
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.source.SampleStream
import androidx.media3.exoplayer.trackselection.ExoTrackSelection
import androidx.media3.exoplayer.trackselection.FixedTrackSelection
import androidx.media3.exoplayer.upstream.Allocation
import androidx.media3.exoplayer.upstream.Allocator
import androidx.media3.exoplayer.upstream.DefaultAllocator
import com.nuvio.tv.R
import com.nuvio.tv.core.network.retryAfterDelayMillis
import com.nuvio.tv.core.vpn.awaitVpnForPlayback
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.LiveTvLoadReport
import com.nuvio.tv.livetv.data.LiveTvRepository
import com.nuvio.tv.livetv.multiview.LiveTvMediaSourceBuilder
import com.nuvio.tv.livetv.player.LiveDns
import com.nuvio.tv.livetv.sports.probe.SportsProbeDiagnostics.Phase
import com.nuvio.tv.livetv.stalker.StalkerGateway
import com.nuvio.tv.livetv.stalker.StalkerPlayback
import com.nuvio.vpn.android.VpnHttpClient
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.URI
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.android.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import okhttp3.Response

/** One decoder-free, cancellable stream-opening session; no player, surface or audio focus. */
@Singleton
@OptIn(UnstableApi::class)
class AndroidSportsChannelProbe @Inject constructor(
    @ApplicationContext private val context: Context,
    private val stalker: StalkerGateway,
) : SportsChannelProbe {
    private val cooldowns = SportsProbeCooldowns()

    override suspend fun check(channel: LiveChannel): SportsProbeResult = check(channel, timeoutRetry = false)

    override suspend fun recheckTimeout(channel: LiveChannel): SportsProbeResult = check(channel, timeoutRetry = true)

    private suspend fun check(channel: LiveChannel, timeoutRetry: Boolean): SportsProbeResult {
        var verified: SportsProbeResult? = null
        // Add-on links often go through a server that takes a few seconds to answer the first
        // time; normal playback waits for it, so the check does too.
        val addon = channel.sourceId == com.nuvio.tv.livetv.sports.SportsAddonSource.SOURCE_ID ||
            com.nuvio.tv.livetv.data.AddonChannels.isRef(channel.url)
        val timeoutMs = when {
            addon -> SPORTS_ADDON_PROBE_TIMEOUT_MS
            timeoutRetry -> SPORTS_PROBE_TIMEOUT_RECHECK_MS
            else -> SPORTS_PROBE_TIMEOUT_MS
        }
        val diagnostics = SportsProbeDiagnostics()
        return boundedSportsProbeCheck(
            timeoutMs = timeoutMs,
            verified = { verified },
        ) { preparationComplete ->
            serial.withLock {
                if (channel.drm != null) return@withLock result(SportsProbeStatus.PROTECTED)
                val provider = channel.url.toHttpUrlOrNull()?.host ?: channel.sourceId
                cooldowns.check(provider) {
                    checkStream(channel, timeoutMs, diagnostics, preparationComplete) { verified = it }
                }
            }
        }.also { diagnostics.report(it, timeoutMs) }
    }

    private suspend fun checkStream(
        channel: LiveChannel,
        timeoutMs: Long,
        diagnostics: SportsProbeDiagnostics,
        preparationComplete: () -> Unit,
        onVerified: (SportsProbeResult) -> Unit,
    ): SportsProbeResult {
        var prepared: StalkerPlayback? = null
        var requests: SportsProbeHttpSession? = null
        return try {
            diagnostics.phase = Phase.PROVIDER_LINK
            if (channel.stalkerRef != null) prepared = stalker.prepare(channel, probeMimeType = false)
            // An add-on channel: checked on the link the add-on gives for it.
            val addonLink = if (com.nuvio.tv.livetv.data.AddonChannels.isRef(channel.url)) com.nuvio.tv.livetv.data.AddonChannels.pick(channel) else null
            val headers = addonLink?.headers ?: prepared?.headers ?: channel.headers
            val url = addonLink?.url ?: prepared?.url ?: channel.url
            diagnostics.phase = Phase.VPN_READINESS
            awaitVpnForPlayback(context, url)
            preparationComplete()
            if (runCatching { URI(url).scheme?.lowercase() }.getOrNull() !in setOf("http", "https")) {
                return result(SportsProbeStatus.UNVERIFIED, context.inAppLanguage().getString(R.string.iptv_sports_probe_unsupported_format))
            }
            // A link that doesn't say what kind of stream it is: tried as HLS, then DASH, like
            // the player does, instead of being reported as not working.
            var forcedMime = prepared?.mimeType
            val guesses = (if (prepared?.mimeType == null) com.nuvio.tv.livetv.player.LiveStreamFormats.FORMAT_GUESSES else emptyList()).iterator()
            while (true) {
                val mediaRequests = prepared?.policy?.let { SportsProbeHttpSession(it.mediaCalls()) } ?: SportsProbeHttpSession()
                requests = mediaRequests
                val mime = forcedMime
                val observed = kotlinx.coroutines.coroutineScope {
                    // Drop the check's connection the moment it's cancelled (a channel was picked),
                    // instead of after the check's own clean-up, so the provider is free at once.
                    val cut = launch(Dispatchers.Default) {
                        try { kotlinx.coroutines.awaitCancellation() } finally { mediaRequests.close() }
                    }
                    try {
                        probeSportsMediaSource(
                            timeoutMs = timeoutMs,
                            onVerified = onVerified,
                            beforeClose = { mediaRequests.close(); prepared?.policy?.retire() },
                            diagnostics = diagnostics,
                        ) { decorate ->
                            LiveTvMediaSourceBuilder(
                                forcedMime = mime,
                                observeCaptions = false,
                                requireHttpSources = true,
                                stalkerPolicy = prepared?.policy,
                                continuousTs = true,
                                httpDecorator = decorate,
                                requireMediaPreparation = true,
                                httpFactoryOverride = mediaRequests.factory(if (prepared == null) headers else emptyMap()),
                            ).build(url, headers, isLive = true)
                        }
                    } finally { cut.cancel() }
                }
                mediaRequests.close()
                if (observed.detail != SPORTS_PROBE_UNKNOWN_FORMAT || !guesses.hasNext()) return observed
                forcedMime = guesses.next()
            }
            @Suppress("UNREACHABLE_CODE") result(SportsProbeStatus.UNVERIFIED)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            sportsProbeFailure(failure)
        } finally {
            requests?.close()
            prepared?.policy?.retire()
        }
    }

    private companion object {
        // Shared even when a test or a second host constructs another adapter.
        val serial = Mutex()
    }
}

/** Called under the shared probe mutex. Playback never waits for a probe cooldown. */
internal class SportsProbeCooldowns(private val elapsedMs: () -> Long = SystemClock::elapsedRealtime) {
    private val deadlines = androidx.collection.LruCache<String, Long>(128)

    suspend fun check(provider: String, probe: suspend () -> SportsProbeResult): SportsProbeResult {
        if ((deadlines[provider] ?: 0L) > elapsedMs()) {
            return result(SportsProbeStatus.DEFERRED, "Provider rate limited")
        }
        return probe().also { observed ->
            if (observed.retryAfterMs > 0) {
                val now = elapsedMs()
                deadlines.put(provider, now + minOf(observed.retryAfterMs, Long.MAX_VALUE - now))
            }
        }
    }
}

internal const val SPORTS_PROBE_TIMEOUT_MS = 10_000L
private const val SPORTS_PROBE_TIMEOUT_RECHECK_MS = 15_000L
/** Add-on links: their server may take a few seconds to hand over the stream. */
internal const val SPORTS_ADDON_PROBE_TIMEOUT_MS = 15_000L
/** The stream didn't say what kind it is (read as a plain file); another format may work. */
internal const val SPORTS_PROBE_UNKNOWN_FORMAT = "Unknown stream format"
// Enough for the first usable samples of a high-bitrate 4K segment in local fixtures.
internal const val SPORTS_PROBE_MAX_READ_BYTES = 1536L * 1024

/** One budget covers queue admission, provider/VPN preparation and media; it never resets per phase. */
internal suspend fun boundedSportsProbeCheck(
    timeoutMs: Long = SPORTS_PROBE_TIMEOUT_MS,
    verified: () -> SportsProbeResult? = { null },
    check: suspend (preparationComplete: () -> Unit) -> SportsProbeResult,
): SportsProbeResult {
    var prepared = false
    return withTimeoutOrNull(timeoutMs) { check { prepared = true } }
        ?: if (prepared) verified() ?: result(SportsProbeStatus.UNVERIFIED, SPORTS_PROBE_TIMED_OUT)
        else result(SportsProbeStatus.DEFERRED, "VPN or provider")
}

/** One report line per completed check, even when the outer deadline cancels the media attempt. */
internal class SportsProbeDiagnostics {
    enum class Phase(val label: String) {
        QUEUE("waiting for checker"),
        PROVIDER_LINK("resolving provider link"),
        VPN_READINESS("waiting for VPN readiness"),
        MEDIA_SETUP("preparing media"),
        MEDIA_RESPONSE("waiting for media response"),
        VIDEO_SAMPLES("waiting for video samples"),
        FRAME_RATE("measuring frame rate"),
    }

    private val started = SystemClock.elapsedRealtime()
    @Volatile var phase = Phase.QUEUE
    var protocol = "unknown"
        private set
    var bytesRead = 0L
        private set

    fun mediaProtocol(scheme: String?) {
        protocol = when {
            scheme.equals("http", ignoreCase = true) -> "http"
            scheme.equals("https", ignoreCase = true) -> "https"
            else -> "other"
        }
    }

    fun recordBytesRead(bytes: Long) { bytesRead += bytes }

    fun report(result: SportsProbeResult, timeoutMs: Long) {
        val reason = result.detail?.let { "; reason=$it" }.orEmpty()
        val elapsed = SystemClock.elapsedRealtime() - started
        LiveTvLoadReport.add(
            "Sports channel check: ${result.status}; $protocol; ${result.width}x${result.height}; " +
                "$bytesRead bytes; $elapsed ms; phase=${phase.label}; deadline=$timeoutMs ms$reason"
        )
    }
}

/** Real Media3 periods and sample queues; the source factory remains injectable for loopback tests. */
@OptIn(UnstableApi::class)
internal suspend fun probeSportsMediaSource(
    timeoutMs: Long = SPORTS_PROBE_TIMEOUT_MS,
    maxReadBytes: Long = SPORTS_PROBE_MAX_READ_BYTES,
    beforeClose: () -> Unit = {},
    onVerified: (SportsProbeResult) -> Unit = {},
    diagnostics: SportsProbeDiagnostics? = null,
    createSource: ((HttpDataSource.Factory) -> HttpDataSource.Factory) -> MediaSource,
): SportsProbeResult {
    val thread = HandlerThread("SportsChannelCheck").apply { start() }
    val handler = Handler(thread.looper)
    val budget = ProbeRequestBudget(maxReadBytes, diagnostics)
    return try {
        withContext(handler.asCoroutineDispatcher()) {
            diagnostics?.phase = Phase.MEDIA_SETUP
            val source = createSource(budget::wrap)
            diagnostics?.mediaProtocol(source.mediaItem.localConfiguration?.uri?.scheme)
            var mediaPeriod: MediaPeriod? = null
            var periodStartUs = 0L
            var prepared = false
            var sourcePrepared = false
            var loadFailure: IOException? = null
            var working: SportsProbeResult? = null
            val timestamps = LongArray(24)
            var samples = 0
            fun completed() = working?.copy(frameRate = probeFrameRate(timestamps, samples))
            val allocations = ProbeAllocator(8 * 1024 * 1024)
            val caller = MediaSource.MediaSourceCaller { _, timeline ->
                if (mediaPeriod == null && !timeline.isEmpty) {
                    val position = timeline.getPeriodPositionUs(Timeline.Window(), Timeline.Period(), 0, C.TIME_UNSET)
                    val uid = position?.first ?: timeline.getUidOfPeriod(0)
                    val startUs = position?.second ?: 0L
                    periodStartUs = startUs
                    mediaPeriod = source.createPeriod(MediaSource.MediaPeriodId(uid), allocations, startUs)
                    mediaPeriod!!.prepare(object : MediaPeriod.Callback {
                        override fun onPrepared(period: MediaPeriod) { prepared = true }
                        override fun onContinueLoadingRequested(period: MediaPeriod) = Unit
                    }, startUs)
                }
            }
            val events = object : MediaSourceEventListener {
                override fun onLoadError(
                    windowIndex: Int,
                    mediaPeriodId: MediaSource.MediaPeriodId?,
                    loadEventInfo: LoadEventInfo,
                    mediaLoadData: MediaLoadData,
                    error: IOException,
                    wasCanceled: Boolean,
                ) { if (!wasCanceled) loadFailure = error }
            }
            try {
                source.addEventListener(handler, events)
                sourcePrepared = true
                source.prepareSource(caller, null, PlayerId.UNSET)
                withTimeoutOrNull(timeoutMs) {
                    var stream: SampleStream? = null
                    var selected = false
                    var format: Format? = null
                    val holder = FormatHolder()
                    // Samples are inspected in the queue without copying frame payloads to another buffer.
                    val sample = DecoderInputBuffer.newNoDataInstance()
                    var firstTimeUs: Long? = null
                    var lastTimeUs: Long? = null
                    var rateDeadline = Long.MAX_VALUE
                    while (true) {
                        ensureActive()
                        val limitFailure = budget.failure.get()
                        val stopped = limitFailure != null || loadFailure != null
                        val period = mediaPeriod
                        if (period != null) {
                            if (prepared && !selected) {
                                val groups = period.trackGroups
                                val group = (0 until groups.length).map(groups::get)
                                    .firstOrNull { it.type == C.TRACK_TYPE_VIDEO }
                                    ?: return@withTimeoutOrNull result(SportsProbeStatus.UNVERIFIED, "No video track")
                                if (group.getFormat(0).drmInitData != null) {
                                    return@withTimeoutOrNull result(SportsProbeStatus.PROTECTED)
                                }
                                val streams = arrayOfNulls<SampleStream>(1)
                                period.selectTracks(
                                    arrayOf<ExoTrackSelection?>(FixedTrackSelection(group, 0)),
                                    booleanArrayOf(false), streams, booleanArrayOf(false), periodStartUs,
                                )
                                stream = streams[0]
                                selected = true
                            }
                            if (prepared) period.readDiscontinuity()
                            val video = stream
                            if (video != null) {
                                for (read in 0 until 64) {
                                    sample.clear()
                                    when (video.readData(holder, sample, SampleStream.FLAG_OMIT_SAMPLE_DATA)) {
                                        C.RESULT_FORMAT_READ -> {
                                            if (holder.format?.drmInitData != null) return@withTimeoutOrNull result(SportsProbeStatus.PROTECTED)
                                            if (format != holder.format) {
                                                completed()?.let { return@withTimeoutOrNull it }
                                                firstTimeUs = null
                                                lastTimeUs = null
                                                samples = 0
                                            }
                                            format = holder.format
                                        }
                                        C.RESULT_BUFFER_READ -> {
                                            if (sample.isEndOfStream) return@withTimeoutOrNull completed()
                                                ?: result(SportsProbeStatus.UNVERIFIED, "Too little video")
                                            if (sample.isEncrypted) return@withTimeoutOrNull result(SportsProbeStatus.PROTECTED)
                                            val timestamp = sample.timeUs
                                            if (timestamp != C.TIME_UNSET && timestamp != C.TIME_END_OF_SOURCE) {
                                                firstTimeUs = firstTimeUs?.let { minOf(it, timestamp) } ?: timestamp
                                                lastTimeUs = lastTimeUs?.let { maxOf(it, timestamp) } ?: timestamp
                                                if (samples < timestamps.size && (0 until samples).none { timestamps[it] == timestamp }) {
                                                    timestamps[samples++] = timestamp
                                                }
                                            }
                                            if (working == null && samples >= 3 && lastTimeUs!! - firstTimeUs!! >= 40_000L) {
                                                val observed = SportsProbeResult(
                                                    SportsProbeStatus.WORKING,
                                                    width = format?.width?.coerceAtLeast(0) ?: 0,
                                                    height = format?.height?.coerceAtLeast(0) ?: 0,
                                                    checkedAtMs = System.currentTimeMillis(),
                                                )
                                                working = observed
                                                diagnostics?.phase = Phase.FRAME_RATE
                                                onVerified(observed)
                                                // A short extra window for sparse live delivery stays inside the original check deadline.
                                                rateDeadline = SystemClock.elapsedRealtime() + 400L
                                            }
                                            if (working != null && samples >= 9) {
                                                val measured = checkNotNull(completed())
                                                val hasSizeAndRate = measured.width > 0 && measured.height > 0 && measured.frameRate > 0f
                                                if (hasSizeAndRate || samples == timestamps.size) {
                                                    return@withTimeoutOrNull measured
                                                }
                                            }
                                        }
                                        else -> break
                                    }
                                }
                                lastTimeUs?.let { period.discardBuffer(it, false) }
                            }
                        }
                        // A failed read may have left usable video in the extractor's queue.
                        // Give its callbacks a turn before reporting a limit during preparation.
                        loadFailure?.let { throw limitFailure ?: it }
                        if (limitFailure != null && (period == null || prepared)) throw limitFailure
                        if (SystemClock.elapsedRealtime() >= rateDeadline) completed()?.let { return@withTimeoutOrNull it }
                        // Drain available samples before asking for more. A progressive load can
                        // resume the same response to collect cadence up to the shared byte limit.
                        if (!stopped) {
                            source.maybeThrowSourceInfoRefreshError()
                            period?.maybeThrowPrepareError()
                            stream?.maybeThrowError()
                            if (period != null && (working == null || source is ProgressiveMediaSource)) {
                                period.continueLoading(LoadingInfo.Builder().setPlaybackPositionUs(lastTimeUs ?: periodStartUs).build())
                            }
                        }
                        delay(10L)
                    }
                    @Suppress("UNREACHABLE_CODE") result(SportsProbeStatus.UNVERIFIED)
                } ?: completed() ?: budget.failure.get()?.let(::sportsProbeFailure)
                    ?: result(SportsProbeStatus.UNVERIFIED, SPORTS_PROBE_TIMED_OUT)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                val problem = sportsProbeFailure(failure)
                completed()?.copy(retryAfterMs = problem.retryAfterMs) ?: problem
            } finally {
                // Cancel this check's Calls first. Closing a URLConnection/response alone can
                // wait behind a blocked body read and delay Back or the next channel start.
                completed()?.let(onVerified)
                runCatching { beforeClose() }
                // Cancel the loader before closing its stream; a blocked read may otherwise
                // hold the input stream's close lock until its normal network timeout.
                mediaPeriod?.let { runCatching { source.releasePeriod(it) } }
                if (sourcePrepared) runCatching { source.releaseSource(caller) }
                budget.close()
                source.removeEventListener(events)
                allocations.reset()
            }
        }
    } finally {
        thread.quitSafely()
        withContext(NonCancellable + Dispatchers.IO) {
            thread.join(2_000L)
            diagnostics?.recordBytesRead(budget.bytes.get())
        }
    }
}

private fun result(status: SportsProbeStatus, detail: String? = null) =
    SportsProbeResult(status, checkedAtMs = System.currentTimeMillis(), detail = detail)

@OptIn(UnstableApi::class)
internal fun sportsProbeFailure(failure: Exception): SportsProbeResult {
    val causes = generateSequence(failure as Throwable?) { it.cause }.take(12).toList()
    val http = causes.filterIsInstance<HttpDataSource.InvalidResponseCodeException>().firstOrNull()
    return when {
        http?.responseCode == 429 -> {
            val header = http.headerFields.entries.firstOrNull { it.key.equals("Retry-After", ignoreCase = true) }?.value?.firstOrNull()
            val now = System.currentTimeMillis()
            SportsProbeResult(SportsProbeStatus.DEFERRED, checkedAtMs = now, detail = "Provider rate limited (HTTP 429)",
                retryAfterMs = retryAfterDelayMillis(header, now, fallbackDelayMs = 30_000L))
        }
        http != null -> result(SportsProbeStatus.UNAVAILABLE, "HTTP ${http.responseCode}")
        causes.any { it is ProbeBudgetExceeded || it is SocketTimeoutException } -> result(SportsProbeStatus.UNVERIFIED, "Check limit reached")
        causes.any { it is androidx.media3.exoplayer.source.UnrecognizedInputFormatException ||
            (it is androidx.media3.common.ParserException && it.message?.contains("ontainer", true) == true) } ->
            result(SportsProbeStatus.UNVERIFIED, SPORTS_PROBE_UNKNOWN_FORMAT)
        else -> result(SportsProbeStatus.UNVERIFIED)
    }
}

/** Cancels only the Calls opened by this check, including redirects, HLS media and keys. */
@OptIn(UnstableApi::class)
internal class SportsProbeHttpSession(
    private val upstream: Call.Factory = VpnHttpClient.wrap(LiveDns.client),
) : Call.Factory, AutoCloseable {
    private val calls = HashSet<Call>()
    private var closed = false

    override fun newCall(request: Request): Call = track(upstream.newCall(request))

    private fun track(call: Call): Call {
        synchronized(calls) {
            if (closed) call.cancel() else calls += call
        }
        val rangeStart = call.request().header("Range")?.substringAfter("bytes=", "")?.substringBefore('-')?.toLongOrNull()
        if (rangeStart == null || rangeStart <= 0) return call
        return object : Call by call {
            private fun rejectIgnoredRange(response: Response): Boolean {
                if (response.code != 200) return false
                // Media3 would otherwise read and discard the prefix inside open(),
                // outside the probe's byte accounting, when the server ignores Range.
                call.cancel()
                response.close()
                return true
            }

            override fun execute(): Response {
                val response = call.execute()
                if (rejectIgnoredRange(response)) throw ProbeBudgetExceeded()
                return response
            }

            override fun enqueue(responseCallback: Callback) {
                val checkedCall = this
                call.enqueue(object : Callback {
                    override fun onResponse(call: Call, response: Response) {
                        if (rejectIgnoredRange(response)) responseCallback.onFailure(checkedCall, ProbeBudgetExceeded())
                        else responseCallback.onResponse(checkedCall, response)
                    }

                    override fun onFailure(call: Call, e: IOException) = responseCallback.onFailure(checkedCall, e)
                })
            }

            override fun clone(): Call = track(call.clone())
        }
    }

    fun factory(headers: Map<String, String>): HttpDataSource.Factory = OkHttpDataSource.Factory(this)
        .setUserAgent(headers.entries.firstOrNull { it.key.equals("User-Agent", true) }?.value ?: LiveTvRepository.DEFAULT_UA)
        .setDefaultRequestProperties(headers.filterKeys { !it.equals("User-Agent", true) })

    override fun close() {
        val owned = synchronized(calls) { closed = true; calls.toList().also { calls.clear() } }
        owned.forEach { it.cancel() }
    }
}

private class ProbeBudgetExceeded : IOException("Channel check budget reached")

@OptIn(UnstableApi::class)
private class ProbeAllocator(private val limit: Int) : Allocator {
    private val delegate = DefaultAllocator(true, 64 * 1024)
    @Synchronized override fun allocate(): Allocation {
        if (delegate.totalBytesAllocated >= limit) throw ProbeBudgetExceeded()
        return delegate.allocate()
    }
    override fun release(allocation: Allocation) = delegate.release(allocation)
    override fun release(node: Allocator.AllocationNode) = delegate.release(node)
    override fun trim() = delegate.trim()
    override fun getTotalBytesAllocated(): Int = delegate.totalBytesAllocated
    override fun getIndividualAllocationLength(): Int = delegate.individualAllocationLength
    fun reset() = delegate.reset()
}

@OptIn(UnstableApi::class)
private class ProbeRequestBudget(
    private val maxBytes: Long,
    private val diagnostics: SportsProbeDiagnostics?,
) : AutoCloseable {
    val bytes = AtomicLong()
    val failure = AtomicReference<IOException?>()
    private val active = HashSet<HttpDataSource>()
    @Volatile private var closed = false

    fun wrap(factory: HttpDataSource.Factory): HttpDataSource.Factory = object : HttpDataSource.Factory {
        override fun setDefaultRequestProperties(properties: Map<String, String>): HttpDataSource.Factory {
            factory.setDefaultRequestProperties(properties)
            return this
        }
        override fun createDataSource(): HttpDataSource {
            val upstream = factory.createDataSource()
            return object : HttpDataSource by upstream {
                override fun open(dataSpec: DataSpec): Long {
                    synchronized(active) {
                        checkOpen()
                        if (bytes.get() >= maxBytes) throw limitReached()
                        active += upstream
                    }
                    return try {
                        diagnostics?.phase = Phase.MEDIA_RESPONSE
                        upstream.open(dataSpec).also {
                            checkOpen()
                            diagnostics?.phase = Phase.VIDEO_SAMPLES
                        }
                    } catch (http: HttpDataSource.InvalidResponseCodeException) {
                        // Media3 can reopen immediately, before its load-error callback reaches us.
                        if (http.responseCode == 429) failure.compareAndSet(null, http)
                        throw http
                    }
                }
                override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                    checkOpen()
                    val allowed = reserve(length)
                    var consumed = 0
                    return try {
                        upstream.read(buffer, offset, allowed).also { consumed = it.coerceAtLeast(0) }
                    } finally {
                        // Return unused reservation, including EOF and failed reads.
                        bytes.addAndGet(consumed.toLong() - allowed)
                    }
                }
                override fun close() {
                    synchronized(active) { active -= upstream }
                    upstream.close()
                }
            }
        }
    }

    private fun checkOpen() {
        if (closed) throw IOException("Channel check closed")
        failure.get()?.let { throw it }
    }
    private fun reserve(requested: Int): Int {
        if (requested == 0) return 0
        while (true) {
            val used = bytes.get()
            val allowed = minOf(requested.toLong(), maxBytes - used).toInt()
            if (allowed <= 0) throw limitReached()
            if (bytes.compareAndSet(used, used + allowed)) return allowed
        }
    }
    private fun limitReached(): IOException = ProbeBudgetExceeded().also { failure.compareAndSet(null, it) }
    override fun close() {
        closed = true
        val sources = synchronized(active) { active.toList().also { active.clear() } }
        sources.forEach { runCatching { it.close() } }
    }
}
