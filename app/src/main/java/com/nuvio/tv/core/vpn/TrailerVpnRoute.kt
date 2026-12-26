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
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asContextElement
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * "Trailers outside the VPN": for people whose Full app VPN gets turned away by YouTube. Off until
 * chosen, per Nuvio profile, and kept on this device only (not synced or backed up).
 *
 * Only finding a trailer on YouTube and playing it take the normal connection. The two have to go
 * the same way, because YouTube's video links only work from the address that asked for them.
 * The HTTP VPN modes never carried trailers, so this changes nothing there.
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

    fun outsideVpn(): Boolean = prefs?.getBoolean(key(), false) == true && AroundVpn.whenItFails()

    fun setOutsideVpn(value: Boolean) {
        prefs?.edit()?.putBoolean(key(), value)?.apply()
    }

    /** Set on the threads that are looking up a trailer while the option is on. */
    private val lookingUp = ThreadLocal<Boolean>()

    /** The context a trailer lookup runs in: its requests then follow the option. */
    fun lookupContext(): CoroutineContext = Dispatchers.IO + lookingUp.asContextElement(outsideVpn())

    /** Passes the current lookup on to work started in a scope of its own. */
    fun carry(): CoroutineContext = lookingUp.asContextElement(lookingUp.get() == true)

    /** Own connection pool: a connection opened inside the VPN must never be reused for these. */
    private val outsideClients = ConcurrentHashMap<OkHttpClient, OkHttpClient>()

    private fun outside(base: OkHttpClient): OkHttpClient = outsideClients.getOrPut(base) {
        OutsideVpn.skipVpn(base.newBuilder())
            .connectionPool(ConnectionPool())
            .build()
    }

    /** [base] for everyone, except trailer lookups with the option on. */
    fun client(base: OkHttpClient): OkHttpClient = if (lookingUp.get() == true) outside(base) else base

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
            normal.createDataSource()
        } else {
            OkHttpDataSource.Factory(outside(playbackBase))
                .setUserAgent(System.getProperty("http.agent"))
                .createDataSource()
        }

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
