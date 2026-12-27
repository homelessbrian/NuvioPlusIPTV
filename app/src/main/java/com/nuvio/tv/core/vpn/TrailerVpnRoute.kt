package com.nuvio.tv.core.vpn

import android.content.Context
import android.content.SharedPreferences
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.okhttp.OkHttpDataSource
import com.nuvio.tv.livetv.data.AroundVpn
import com.nuvio.tv.livetv.data.OutsideVpn
import com.nuvio.vpn.android.VpnPlaybackProtection
import com.nuvio.vpn.android.VpnStartupGate
import com.nuvio.vpn.android.VpnStartupGate.Tunnel
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asContextElement
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * "Trailers outside the VPN": for people whose Full app VPN gets turned away by YouTube. Off until
 * chosen, per Nuvio profile, and kept on this device only (not synced or backed up).
 *
 * Only finding a trailer on YouTube and playing it take the normal connection. The two have to go
 * the same way, because YouTube's video links only work from the address that asked for them.
 * The HTTP VPN modes never carried trailers, so this changes nothing there.
 *
 * With the option off and [AroundVpn] at "When it fails", a trailer that does not load inside the
 * VPN is looked up again, and played, over the normal connection for the next ten minutes.
 */
object TrailerVpnRoute {
    private const val PREFS = "nuvio_trailer_vpn_route"

    @Volatile
    private var prefs: SharedPreferences? = null

    internal var activeProfile: () -> Int = { VpnPlaybackProtection.activeUserProfile() }

    fun initialize(context: Context) {
        prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }

    private fun key() = "outside_vpn_${activeProfile()}"

    /** The switch as set. */
    fun chosen(): Boolean = prefs?.getBoolean(key(), false) == true

    /** Whether trailers take the normal connection now: chosen, or a moment after they failed. */
    fun outsideVpn(): Boolean = chosen() || (now() < fallbackUntil && AroundVpn.whenItFails())

    @Volatile
    private var fallbackUntil = 0L

    internal var tunnel: () -> Tunnel = VpnStartupGate::tunnel
    internal var startTunnel: (String) -> Unit = VpnStartupGate::startTunnel
    internal var now: () -> Long = System::currentTimeMillis

    internal fun forgetFailure() { fallbackUntil = 0L }

    private fun fallBack() { fallbackUntil = now() + REMEMBER_MS }

    fun setOutsideVpn(value: Boolean) {
        prefs?.edit()?.putBoolean(key(), value)?.apply()
        forgetFailure()
    }

    /** One trailer lookup: which way it goes, and whether YouTube could not be reached on it. */
    private class Lookup(val outside: Boolean, val watched: Boolean = false) {
        @Volatile var failed = false
    }

    /** Set on the threads that are looking up a trailer. */
    private val lookingUp = ThreadLocal<Lookup?>()

    /**
     * Runs a trailer lookup. In Full app mode with the switch off, one that finds nothing because
     * requests failed or were turned away is run again outside the VPN.
     */
    suspend fun <T : Any> lookUp(block: suspend CoroutineScope.() -> T?): T? {
        // Part of a lookup already running: that one decides.
        if (lookingUp.get() != null) return withContext(Dispatchers.IO, block)
        if (!outsideVpn() && AroundVpn.whenItFails()) {
            val state = withContext(Dispatchers.IO) { tunnel() }
            if (state == Tunnel.DOWN && !cameUp()) {
                startTunnel(YOUTUBE)
                fallBack()
            } else if (state == Tunnel.UP || state == Tunnel.DOWN) {
                val first = Lookup(outside = false, watched = true)
                val found = runLookup(first, block)
                if (found != null || !first.failed) return found
                fallBack()
                return runLookup(Lookup(outside = true), block).also { if (it == null) forgetFailure() }
            }
        }
        return runLookup(Lookup(outsideVpn()), block)
    }

    private suspend fun <T> runLookup(lookup: Lookup, block: suspend CoroutineScope.() -> T): T =
        withContext(Dispatchers.IO + lookingUp.asContextElement(lookup), block)

    private suspend fun cameUp(): Boolean = withContext(Dispatchers.IO) {
        repeat(30) {
            delay(100)
            if (tunnel() == Tunnel.UP) return@withContext true
        }
        false
    }

    /** Passes the current lookup on to work started in a scope of its own. */
    fun carry(): CoroutineContext = lookingUp.asContextElement(lookingUp.get())

    /** Own connection pool: a connection opened inside the VPN must never be reused for these. */
    private val outsideClients = ConcurrentHashMap<OkHttpClient, OkHttpClient>()

    private fun outside(base: OkHttpClient): OkHttpClient = outsideClients.getOrPut(base) {
        OutsideVpn.skipVpn(base.newBuilder())
            .connectionPool(ConnectionPool())
            .build()
    }

    /** [base] for everyone, except trailer lookups going outside, or being watched for failure. */
    fun client(base: OkHttpClient): OkHttpClient {
        val lookup = lookingUp.get() ?: return base
        if (lookup.outside) return outside(base)
        if (!lookup.watched) return base
        val watch = Interceptor { chain ->
            try {
                chain.proceed(chain.request()).also { if (it.code in TURNED_AWAY) lookup.failed = true }
            } catch (e: IOException) {
                if (!chain.call().isCanceled()) lookup.failed = true
                throw e
            }
        }
        // First, so it also sees what the client's own steps turn down.
        return base.newBuilder().apply { interceptors().add(0, watch) }.build()
    }

    private val playbackBase by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    /** For trailer players only: [normal] unless the option is on. */
    @androidx.annotation.OptIn(UnstableApi::class)
    fun dataSource(normal: DataSource.Factory): DataSource =
        if (!outsideVpn()) {
            val source = normal.createDataSource()
            if (AroundVpn.whenItFails()) watched(source) else source
        } else {
            OkHttpDataSource.Factory(outside(playbackBase))
                .setUserAgent(System.getProperty("http.agent"))
                .createDataSource()
        }

    /**
     * A trailer whose first load fails inside the VPN sends the next try outside. That one has to
     * look the video up again, as YouTube's links only work from the address that asked.
     */
    @androidx.annotation.OptIn(UnstableApi::class)
    private fun watched(source: DataSource): DataSource = object : DataSource by source {
        override fun open(dataSpec: DataSpec): Long = try {
            source.open(dataSpec)
        } catch (e: IOException) {
            if (AroundVpn.whenItFails() && tunnel() != Tunnel.NOT_NEEDED) fallBack()
            throw e
        }

        override fun getResponseHeaders(): Map<String, List<String>> = source.responseHeaders
    }

    private const val YOUTUBE = "https://www.youtube.com/"
    private const val REMEMBER_MS = 10 * 60_000L
    private val TURNED_AWAY = setOf(403, 429, 451, 503)

    /**
     * For a player that is kept between trailers: the option is read again each time a source is
     * opened, not once when the player was built.
     */
    @androidx.annotation.OptIn(UnstableApi::class)
    fun playerDataSourceFactory(normal: DataSource.Factory): DataSource.Factory = DataSource.Factory {
        object : DataSource {
            private val listeners = mutableListOf<TransferListener>()
            private var current: DataSource? = null

            override fun addTransferListener(transferListener: TransferListener) {
                listeners += transferListener
                current?.addTransferListener(transferListener)
            }

            override fun open(dataSpec: DataSpec): Long {
                val source = dataSource(normal)
                listeners.forEach(source::addTransferListener)
                current = source
                return source.open(dataSpec)
            }

            override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
                checkNotNull(current).read(buffer, offset, length)

            override fun getUri() = current?.uri

            override fun getResponseHeaders(): Map<String, List<String>> =
                current?.responseHeaders ?: emptyMap()

            override fun close() {
                current?.close()
                current = null
            }
        }
    }
}
