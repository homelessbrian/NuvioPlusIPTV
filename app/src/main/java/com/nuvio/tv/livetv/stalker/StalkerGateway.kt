package com.nuvio.tv.livetv.stalker

import android.content.Context
import androidx.annotation.StringRes
import com.nuvio.stalker.StalkerClient
import com.nuvio.stalker.StalkerConfig
import com.nuvio.stalker.StalkerContentKind
import com.nuvio.stalker.StalkerError
import com.nuvio.stalker.StalkerException
import com.nuvio.stalker.StalkerHttpResponse
import com.nuvio.stalker.StalkerGuideHttpResponse
import com.nuvio.stalker.StalkerGuideReader
import com.nuvio.stalker.StalkerGuideRow
import com.nuvio.stalker.StalkerStreamingGuideTransport
import com.nuvio.stalker.StalkerResolvedStream
import com.nuvio.stalker.StalkerStreamRef
import com.nuvio.tv.R
import com.nuvio.tv.livetv.data.LiveTvPreferences
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.PlaylistSource
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.data.local.ProfileDataStore
import com.nuvio.vpn.android.VpnHttpClient
import com.nuvio.vpn.android.VpnPlaybackProtection
import com.nuvio.vpn.core.ProtectionMode
import com.nuvio.vpn.core.StreamRoutePolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.DisposableHandle
import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.io.Closeable
import java.net.URI
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import java.util.concurrent.TimeUnit
import java.security.MessageDigest
import java.lang.ref.WeakReference
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.coroutineContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** One in-memory, shared session per configured source; temporary links are never cached. */
@Singleton
class StalkerGateway @Inject constructor(
    private val prefs: LiveTvPreferences,
    private val profiles: ProfileManager,
    private val profileDataStore: ProfileDataStore,
) {
    private class OwnedPolicy(val source: PlaylistSource, val policy: WeakReference<StalkerMediaPolicy>)
    private class Session(val config: StalkerConfig, val routing: String, val client: StalkerClient)
    private val mutex = Mutex()
    private val sessions = mutableMapOf<String, Session>()
    private val policies = mutableMapOf<String, MutableList<OwnedPolicy>>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val http = OkHttpClient.Builder()
        // Portal identity headers may only follow a redirect to the same origin.
        .followRedirects(false).followSslRedirects(false)
        .connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS)
        .dns(com.nuvio.tv.livetv.data.ForkDns.provider)
        .build()

    init {
        // Backup restores also edit sources without going through the settings ViewModel.
        scope.launch { prefs.playlists.collect {
            mutex.withLock {
                val current = prefs.currentPlaylists().associateBy { it.id }
                sessions.keys.toList().forEach { id ->
                    val source = current[id]
                    if (source == null || !source.enabled || !source.isStalker || source.stalkerConfig != sessions[id]?.config) retire(id)
                }
                policies.entries.removeAll { (id, owned) ->
                    val latest = current[id]
                    owned.removeAll { entry ->
                        val policy = entry.policy.get()
                        val changed = latest == null || !latest.enabled || !latest.isStalker ||
                            latest.stalkerConfig != entry.source.stalkerConfig || latest.importLive != entry.source.importLive ||
                            latest.importVod != entry.source.importVod
                        if (changed) policy?.retire()
                        changed || policy == null
                    }
                    owned.isEmpty()
                }
            }
        } }
    }

    suspend fun client(source: PlaylistSource): StalkerClient = withContext(Dispatchers.IO) {
        awaitProfile()
        val config = source.stalkerConfig?.takeIf { source.isStalker }
            ?: throw StalkerException(StalkerError.INVALID_CONFIG)
        val routing = VpnPlaybackProtection.requireUniformHttpRouting()
        assertCurrent(source)
        mutex.withLock {
            assertCurrent(source)
            val existing = sessions[source.id]
            if (existing != null && existing.config == config && existing.routing == routing) return@withLock existing.client
            retire(source.id)
            // Two source rows for one identity must not handshake over one another.
            sessions.values.firstOrNull { it.config == config && it.routing == routing }?.let {
                sessions[source.id] = it
                return@withLock it.client
            }
            val created = StalkerClient(
                config, object : StalkerStreamingGuideTransport {
                    override suspend fun get(url: String, headers: Map<String, String>) = request(url, headers, routing)
                    override suspend fun getGuide(url: String, headers: Map<String, String>, onRow: (String?, StalkerGuideRow) -> Unit) =
                        guideRequest(url, headers, routing, onRow)
                },
                System::currentTimeMillis, ::parsePortalTime,
            )
            sessions[source.id] = Session(config, routing, created)
            created
        }
    }

    suspend fun invalidate(sourceId: String) {
        withContext(Dispatchers.IO) { mutex.withLock {
            policies.remove(sourceId)?.forEach { it.policy.get()?.retire() }
            retire(sourceId)
        } }
    }

    private suspend fun retire(sourceId: String) {
        val removed = sessions.remove(sourceId) ?: return
        if (sessions.values.none { it === removed }) removed.client.invalidate()
    }

    suspend fun assertCurrent(source: PlaylistSource) {
        val current = prefs.currentPlaylists().firstOrNull { it.id == source.id }
        if (current == null || !current.isStalker || !current.enabled ||
            current.stalkerConfig != source.stalkerConfig || current.importLive != source.importLive ||
            current.importVod != source.importVod
        ) throw StalkerException(StalkerError.STALE_SESSION)
    }

    suspend fun resolve(sourceId: String, ref: StalkerStreamRef): StalkerResolvedStream {
        awaitProfile()
        val source = prefs.currentPlaylists().firstOrNull { it.id == sourceId && it.isStalker && it.enabled }
            ?: throw StalkerException(StalkerError.STALE_SESSION)
        if (ref.sourceIdentity == null || ref.sourceIdentity != identity(source))
            throw StalkerException(StalkerError.STALE_SESSION)
        if (ref.kind in setOf(StalkerContentKind.LIVE, StalkerContentKind.ARCHIVE)) {
            if (!source.liveEnabled) throw StalkerException(StalkerError.STALE_SESSION)
        } else if (!source.importVod) throw StalkerException(StalkerError.STALE_SESSION)
        val routing = withContext(Dispatchers.IO) { VpnPlaybackProtection.requireUniformHttpRouting() }
        val stream = client(source).resolve(ref)
        if (!consistentRoutes(routing, source.stalkerConfig!!.portalUrl, stream.url))
            throw IOException(ROUTE_MISMATCH_MESSAGE)
        val latest = prefs.currentPlaylists().firstOrNull { it.id == sourceId && it.isStalker }
        if (latest?.stalkerConfig != source.stalkerConfig ||
            withContext(Dispatchers.IO) { VpnPlaybackProtection.requireUniformHttpRouting() } != routing
        ) {
            invalidate(sourceId)
            throw StalkerException(StalkerError.STALE_SESSION)
        }
        // The resolved CDN link receives only stream headers, never portal Cookie/Bearer.
        withContext(Dispatchers.IO) { VpnPlaybackProtection.beforeRequest(stream.url) }
        assertCurrent(source)
        if (withContext(Dispatchers.IO) { VpnPlaybackProtection.requireUniformHttpRouting() } != routing)
            throw StalkerException(StalkerError.STALE_SESSION)
        return stream
    }

    suspend fun resolve(channel: LiveChannel): StalkerResolvedStream = channel.stalkerRef?.let {
        resolve(channel.sourceId, it)
    } ?: StalkerResolvedStream(channel.url, channel.headers)

    private suspend fun awaitProfile() = withTimeout(10_000L) {
        val savedId = VpnPlaybackProtection.activeUserProfile().takeIf { it > 0 }
            ?: profileDataStore.activeProfileId.first()
        VpnPlaybackProtection.initializeActiveUserProfile(savedId)
        // ProfileManager starts with a placeholder; do not read another profile's sources.
        profiles.activeProfileId.first { it == savedId }
    }

    suspend fun prepare(channel: LiveChannel): StalkerPlayback = prepare(channel, probeMimeType = true)

    suspend fun prepare(channel: LiveChannel, probeMimeType: Boolean): StalkerPlayback {
        val ref = channel.stalkerRef ?: throw StalkerException(StalkerError.INVALID_CONFIG)
        return prepare(channel.sourceId, ref, probeMimeType)
    }

    suspend fun prepare(sourceId: String, ref: StalkerStreamRef): StalkerPlayback = prepare(sourceId, ref, probeMimeType = true)

    suspend fun prepare(sourceId: String, ref: StalkerStreamRef, probeMimeType: Boolean): StalkerPlayback {
        val stream = resolve(sourceId, ref)
        val source = prefs.currentPlaylists().firstOrNull { it.id == sourceId && it.isStalker && it.enabled }
            ?: throw StalkerException(StalkerError.STALE_SESSION)
        if (ref.sourceIdentity != identity(source)) throw StalkerException(StalkerError.STALE_SESSION)
        val routing = withContext(Dispatchers.IO) { VpnPlaybackProtection.requireUniformHttpRouting() }
        val authorization = client(source).mediaAuthorization()
        assertCurrent(source)
        val policy = StalkerMediaPolicy(authorization,
            URI(stream.url).scheme.equals("https", true), requestGate = { address, cancelled ->
                VpnPlaybackProtection.beforeRequest(address) { cancelled() }
            }) { actualUrl ->
            // Called on the HTTP worker, including every redirected/child request.
            if (VpnPlaybackProtection.requireUniformHttpRouting() != routing ||
                !consistentRoutes(routing, source.stalkerConfig!!.portalUrl, actualUrl)
            ) throw IOException("The Stalker source or VPN route changed. Retry playback.")
            runBlocking { assertCurrent(source) }
        }
        mutex.withLock {
            assertCurrent(source)
            val owned = policies.getOrPut(sourceId) { mutableListOf() }
            owned.removeAll { it.policy.get() == null }
            owned += OwnedPolicy(source, WeakReference(policy))
        }
        try {
            val mimeType = StalkerMimeProbe.mimeFromUrl(stream.url) ?: if (probeMimeType) policy.probeMimeType(stream.url) else null
            assertCurrent(source)
            if (withContext(Dispatchers.IO) { VpnPlaybackProtection.requireUniformHttpRouting() } != routing)
                throw StalkerException(StalkerError.STALE_SESSION)
            return StalkerPlayback(stream.url, stream.headers, policy, mimeType)
        } catch (failure: Exception) {
            policy.retire()
            throw failure
        }
    }

    private suspend fun request(url: String, headers: Map<String, String>, routing: String): StalkerHttpResponse =
        withContext(Dispatchers.IO) {
            try {
                open(url, headers, routing).use { opened ->
                    val response = opened.response
                    val body = response.body ?: throw StalkerException(StalkerError.INVALID_RESPONSE)
                    val text = StringBuilder()
                    body.charStream().use { reader ->
                        val buffer = CharArray(8 * 1024)
                        while (true) {
                            coroutineContext.ensureActive()
                            val count = reader.read(buffer)
                            if (count < 0) break
                            if (text.length + count > MAX_RESPONSE_CHARS) throw StalkerException(StalkerError.TOO_LARGE)
                            text.append(buffer, 0, count)
                        }
                    }
                    checkRouting(routing)
                    StalkerHttpResponse(response.code, text.toString(), finalUrl = opened.address)
                }
            } catch (failure: Exception) {
                // Cancelling the owned socket may interrupt read() with IOException.
                // Preserve coroutine cancellation instead of reporting a provider failure.
                coroutineContext.ensureActive()
                throw failure
            }
        }

    private suspend fun guideRequest(url: String, headers: Map<String, String>, routing: String,
        onRow: (String?, StalkerGuideRow) -> Unit): StalkerGuideHttpResponse = withContext(Dispatchers.IO) {
        try {
            open(url, headers, routing).use { opened ->
                val response = opened.response
                val body = response.body ?: throw StalkerException(StalkerError.INVALID_RESPONSE)
                val context = coroutineContext
                val error = body.charStream().use { reader -> StalkerGuideReader.read(reader) { id, row ->
                    context.ensureActive()
                    onRow(id, row)
                } }
                checkRouting(routing)
                StalkerGuideHttpResponse(response.code, error, finalUrl = opened.address)
            }
        } catch (failure: Exception) {
            coroutineContext.ensureActive()
            throw failure
        }
    }

    private fun checkRouting(routing: String) {
        if (VpnPlaybackProtection.requireUniformHttpRouting() != routing) throw StalkerException(StalkerError.STALE_SESSION)
    }

    private class PortalResponse(
        val response: Response,
        val address: String,
        private val call: Call,
        private val cancellation: DisposableHandle?,
    ) : Closeable {
        override fun close() {
            // Cancel this request before closing its body, including unread redirect/error bodies.
            // The client and connection pool may also belong to unrelated requests.
            try { call.cancel() } finally {
                try { response.close() } finally { cancellation?.dispose() }
            }
        }
    }

    /** The caller's IO job owns the Call until its JSON/guide body has been fully consumed. */
    @kotlin.OptIn(InternalCoroutinesApi::class)
    private suspend fun open(url: String, headers: Map<String, String>, routing: String): PortalResponse {
        checkRouting(routing)
        val origin = URI(url)
        var address = url
        repeat(6) { hop ->
            coroutineContext.ensureActive()
            checkRouting(routing)
            val request = Request.Builder().url(address).apply { headers.forEach { (name, value) -> header(name, value) } }.build()
            val call = VpnHttpClient.wrap(http).newCall(request)
            // Completion-only handlers are too late for a blocking body read. The
            // cancelling phase must close its socket while the IO job is still running.
            val cancellation = coroutineContext[Job]?.invokeOnCompletion(onCancelling = true, invokeImmediately = true) {
                if (it != null) call.cancel()
            }
            var response: Response? = null
            var handedOff = false
            try {
                val received = call.await().also { response = it }
                coroutineContext.ensureActive()
                val location = received.header("Location")
                if (received.code in setOf(301, 302, 303, 307, 308)) {
                    if (location.isNullOrBlank()) throw StalkerException(StalkerError.INVALID_RESPONSE)
                    if (hop == 5) throw StalkerException(StalkerError.TOO_MANY_REDIRECTS)
                    val target = try { URI(address).resolve(location) } catch (_: Exception) {
                        throw StalkerException(StalkerError.INVALID_RESPONSE)
                    }
                    // Many portals hand the box on to another server (load balancing, a new domain);
                    // MAG boxes follow, so do we. Never to a non-web address, a login-in-the-link
                    // address, or from https down to http.
                    if (!sameOrigin(origin, target) && !portalHandOff(URI(address), target)) {
                        throw StalkerException(StalkerError.INVALID_RESPONSE)
                    }
                    address = target.toString()
                } else {
                    checkRouting(routing)
                    return PortalResponse(received, address, call, cancellation).also { handedOff = true }
                }
            } finally {
                if (!handedOff) {
                    try { call.cancel() } finally {
                        try { response?.close() } finally { cancellation?.dispose() }
                    }
                }
            }
        }
        throw StalkerException(StalkerError.NETWORK)
    }

    private suspend fun Call.await(): Response = suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation { cancel() }
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) continuation.resumeWithException(StalkerException(connectionError(e)))
            }
            override fun onResponse(call: Call, response: Response) {
                if (continuation.isActive) continuation.resume(response) { _, value, _ -> value.close() }
                else response.close()
            }
        })
    }

    companion object {
        private const val MAX_RESPONSE_CHARS = 32 * 1024 * 1024
        private const val ROUTE_MISMATCH_MESSAGE = "The Stalker portal and stream use different VPN routes. Use a remote portal and consistent VPN protection, then retry."
        fun identity(source: PlaylistSource): String = source.stalkerConfig?.let(::configIdentity).orEmpty()
        fun configIdentity(config: StalkerConfig): String = MessageDigest.getInstance("SHA-256")
            .digest(config.toJson().toString().toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it.toInt() and 255) }
        fun failureMessage(failure: Throwable): String = when {
            failure is StalkerException -> failure.message.orEmpty()
            failure is IOException && failure.message == "Stalker portals require HTTP + HTTPS or Full app VPN protection. Change the VPN protection mode and retry." -> failure.message.orEmpty()
            failure is IOException && failure.message == ROUTE_MISMATCH_MESSAGE -> ROUTE_MISMATCH_MESSAGE
            failure is IOException && failure.message == StalkerMimeProbe.DASH_RECORDING_UNAVAILABLE -> StalkerMimeProbe.DASH_RECORDING_UNAVAILABLE
            failure is IOException && failure.message == "VPN user profile is not ready. Reopen the app before using a Stalker portal." -> failure.message.orEmpty()
            else -> "The Stalker stream could not be opened. Check VPN protection and retry."
        }

        /**
         * Display wording for a Stalker failure, resolved to the user's language at the call site.
         * The English [failureMessage]/[safeUpdateError] text stays the stored value (recorded
         * problems, reports); this carries only which sentence to show.
         */
        data class StalkerErrorText(@StringRes val res: Int, val args: List<Any> = emptyList()) {
            fun resolve(context: Context): String =
                if (args.isEmpty()) context.getString(res) else context.getString(res, *args.toTypedArray())
        }

        /** Same classification as [failureMessage], but as a resource to resolve where shown. */
        fun failureMessageRes(failure: Throwable): StalkerErrorText = when {
            failure is StalkerException -> errorRes(failure.error, failure.httpCode)
            failure is IOException && failure.message == "Stalker portals require HTTP + HTTPS or Full app VPN protection. Change the VPN protection mode and retry." -> StalkerErrorText(R.string.iptv_stalker_err_vpn_protection)
            failure is IOException && failure.message == ROUTE_MISMATCH_MESSAGE -> StalkerErrorText(R.string.iptv_stalker_err_route_mismatch)
            failure is IOException && failure.message == StalkerMimeProbe.DASH_RECORDING_UNAVAILABLE -> StalkerErrorText(R.string.iptv_stalker_err_dash_recording)
            failure is IOException && failure.message == "VPN user profile is not ready. Reopen the app before using a Stalker portal." -> StalkerErrorText(R.string.iptv_stalker_err_vpn_profile)
            else -> StalkerErrorText(R.string.iptv_stalker_err_stream_open)
        }

        /** Same classification as [safeUpdateError], but as a resource to resolve where shown. */
        fun safeUpdateErrorRes(failure: Throwable): StalkerErrorText = when (failure) {
            is StalkerException -> errorRes(failure.error, failure.httpCode)
            is java.net.UnknownHostException, is java.net.ConnectException -> StalkerErrorText(R.string.iptv_stalker_err_network)
            is java.net.SocketTimeoutException -> StalkerErrorText(R.string.iptv_stalker_err_timed_out)
            is java.io.FileNotFoundException -> StalkerErrorText(R.string.iptv_stalker_err_save_failed)
            is IOException -> when (failure.message) {
                "Stalker portals require HTTP + HTTPS or Full app VPN protection. Change the VPN protection mode and retry." -> StalkerErrorText(R.string.iptv_stalker_err_vpn_protection)
                ROUTE_MISMATCH_MESSAGE -> StalkerErrorText(R.string.iptv_stalker_err_route_mismatch)
                "VPN user profile is not ready. Reopen the app before using a Stalker portal." -> StalkerErrorText(R.string.iptv_stalker_err_vpn_profile)
                "Could not save the Stalker channel cache." -> StalkerErrorText(R.string.iptv_stalker_err_channel_cache)
                else -> StalkerErrorText(R.string.iptv_stalker_err_connection_failed_generic)
            }
            else -> StalkerErrorText(R.string.iptv_stalker_err_update_failed, listOf(failure.javaClass.simpleName))
        }

        /**
         * The resource for a Stalker error message that was stored in English (a source's
         * lastError), so Settings can show it in the user's language. Null when the text is not
         * a known Stalker sentence; the caller then shows it as-is.
         */
        fun errorTextForMessage(message: String): StalkerErrorText? {
            StalkerError.entries.firstOrNull { StalkerException(it).message == message }?.let {
                return errorRes(it, null)
            }
            // The server-error sentence carries its code; pull it back out for the template.
            Regex("""^The Stalker portal answered with an error \(code (\d+)\)\.$""").find(message)?.let {
                return StalkerErrorText(R.string.iptv_stalker_err_server_error, listOf(it.groupValues[1].toInt()))
            }
            return when (message) {
                "Stalker portals require HTTP + HTTPS or Full app VPN protection. Change the VPN protection mode and retry." -> StalkerErrorText(R.string.iptv_stalker_err_vpn_protection)
                ROUTE_MISMATCH_MESSAGE -> StalkerErrorText(R.string.iptv_stalker_err_route_mismatch)
                StalkerMimeProbe.DASH_RECORDING_UNAVAILABLE -> StalkerErrorText(R.string.iptv_stalker_err_dash_recording)
                "VPN user profile is not ready. Reopen the app before using a Stalker portal." -> StalkerErrorText(R.string.iptv_stalker_err_vpn_profile)
                "Could not save the Stalker channel cache." -> StalkerErrorText(R.string.iptv_stalker_err_channel_cache)
                else -> null
            }
        }

        private fun errorRes(error: StalkerError, httpCode: Int?): StalkerErrorText = when (error) {
            StalkerError.INVALID_CONFIG -> StalkerErrorText(R.string.iptv_stalker_err_invalid_config)
            StalkerError.NETWORK -> StalkerErrorText(R.string.iptv_stalker_err_network)
            StalkerError.INVALID_RESPONSE -> StalkerErrorText(R.string.iptv_stalker_err_invalid_response)
            StalkerError.AUTHENTICATION_REQUIRED -> StalkerErrorText(R.string.iptv_stalker_err_auth_required)
            StalkerError.ACCOUNT_BLOCKED -> StalkerErrorText(R.string.iptv_stalker_err_account_blocked)
            StalkerError.DEVICE_AUTH_REQUIRED -> StalkerErrorText(R.string.iptv_stalker_err_device_auth)
            StalkerError.AUTHENTICATION_FAILED -> StalkerErrorText(R.string.iptv_stalker_err_auth_failed)
            StalkerError.UNSUPPORTED -> StalkerErrorText(R.string.iptv_stalker_err_unsupported)
            StalkerError.AMBIGUOUS_MEDIA_FILES -> StalkerErrorText(R.string.iptv_stalker_err_ambiguous_files)
            StalkerError.PAGINATION_FAILED -> StalkerErrorText(R.string.iptv_stalker_err_pagination)
            StalkerError.TOO_LARGE -> StalkerErrorText(R.string.iptv_stalker_err_too_large)
            StalkerError.STALE_SESSION -> StalkerErrorText(R.string.iptv_stalker_err_stale_session)
            StalkerError.LINK_UNAVAILABLE -> StalkerErrorText(R.string.iptv_stalker_err_link_unavailable)
            StalkerError.GUIDE_TIMEZONE_UNSUPPORTED -> StalkerErrorText(R.string.iptv_stalker_err_guide_timezone)
            StalkerError.PORTAL_NOT_FOUND -> StalkerErrorText(R.string.iptv_stalker_err_portal_not_found)
            StalkerError.CONNECTION_FAILED -> StalkerErrorText(R.string.iptv_stalker_err_connection_failed)
            StalkerError.TIMED_OUT -> StalkerErrorText(R.string.iptv_stalker_err_timed_out)
            StalkerError.SECURE_CONNECTION_FAILED -> StalkerErrorText(R.string.iptv_stalker_err_secure_connection)
            StalkerError.SERVER_ERROR -> if (httpCode != null) StalkerErrorText(R.string.iptv_stalker_err_server_error, listOf(httpCode)) else StalkerErrorText(R.string.iptv_stalker_err_server_error_nocode)
            StalkerError.TOO_MANY_REDIRECTS -> StalkerErrorText(R.string.iptv_stalker_err_too_many_redirects)
        }

        /**
         * What went wrong updating a Stalker portal (channels, guide, movies, series), safe to show
         * and share. Other errors can carry file names made from the account, web addresses or
         * server text, so only the portal's own fixed messages are passed through.
         */
        fun safeUpdateError(failure: Throwable): String = when (failure) {
            is StalkerException -> failure.message.orEmpty()
            is java.net.UnknownHostException, is java.net.ConnectException -> "The Stalker portal could not be reached."
            is java.net.SocketTimeoutException -> "The Stalker portal took too long to answer. Try again later."
            is java.io.FileNotFoundException -> "The portal's data couldn't be saved on this device. Try again."
            is IOException -> if (failure.message in SAFE_IO_MESSAGES) failure.message.orEmpty()
                else "The connection to the Stalker portal failed. Try again."
            else -> "The Stalker portal couldn't be updated (${failure.javaClass.simpleName}). Try again."
        }
        private val SAFE_IO_MESSAGES = setOf(
            "Stalker portals require HTTP + HTTPS or Full app VPN protection. Change the VPN protection mode and retry.",
            ROUTE_MISMATCH_MESSAGE,
            "VPN user profile is not ready. Reopen the app before using a Stalker portal.",
            "Could not save the Stalker channel cache.",
        )
        /** Which kind of connection failure, without any address or server text. */
        internal fun connectionError(e: IOException): StalkerError = when (e) {
            is java.net.UnknownHostException -> StalkerError.PORTAL_NOT_FOUND
            is java.net.ConnectException, is java.net.NoRouteToHostException, is java.net.PortUnreachableException -> StalkerError.CONNECTION_FAILED
            is java.net.SocketTimeoutException, is java.io.InterruptedIOException -> StalkerError.TIMED_OUT
            is javax.net.ssl.SSLException -> StalkerError.SECURE_CONNECTION_FAILED
            else -> StalkerError.NETWORK
        }

        internal fun portalHandOff(from: URI, target: URI): Boolean =
            target.scheme?.lowercase() in setOf("http", "https") && !target.host.isNullOrBlank() &&
                target.userInfo == null && !(from.scheme.equals("https", true) && target.scheme.equals("http", true))

        internal fun sameOrigin(origin: URI, target: URI): Boolean =
            target.scheme?.lowercase() in setOf("http", "https") &&
                origin.scheme.equals(target.scheme, true) && origin.host.equals(target.host, true) &&
                port(origin) == port(target) && target.userInfo == null && target.fragment == null

        private fun port(uri: URI): Int = if (uri.port != -1) uri.port else if (uri.scheme.equals("https", true)) 443 else 80

        internal fun consistentRoutes(
            routing: String, portalUrl: String, mediaUrl: String,
            route: (URI, ProtectionMode) -> StreamRoutePolicy.Route = VpnPlaybackProtection::playbackRoute,
        ): Boolean = runCatching {
            val mode = ProtectionMode.valueOf(routing.substringBefore(':'))
            val portal = route(URI(portalUrl), mode)
            val media = route(URI(mediaUrl), mode)
            portal != StreamRoutePolicy.Route.BLOCK && portal == media
        }.getOrDefault(false)

        private fun parsePortalTime(value: String, timezone: String): Long? = runCatching {
            val formatter = if ('T' in value) DateTimeFormatter.ISO_LOCAL_DATE_TIME else DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss").withResolverStyle(ResolverStyle.STRICT)
            LocalDateTime.parse(value, formatter).atZone(ZoneId.of(timezone)).toInstant().toEpochMilli()
        }.getOrNull()
    }
}
