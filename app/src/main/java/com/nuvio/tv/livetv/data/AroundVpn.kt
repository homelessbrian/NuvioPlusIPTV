package com.nuvio.tv.livetv.data

import android.content.Context
import android.content.SharedPreferences
import com.nuvio.tv.BuildConfig
import com.nuvio.vpn.android.VpnPlaybackProtection
import com.nuvio.vpn.android.VpnStartupGate
import com.nuvio.vpn.android.VpnStartupGate.Tunnel
import okhttp3.ConnectionPool
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * "Load app information around the VPN": in Full app mode, the app's own information (scores,
 * schedules, artwork, ratings) is asked for inside the VPN first, and over the normal connection
 * when that clearly fails. Only the public sites listed here, only for the clients they are given
 * to, only reading, and never with a login, cookie or personal key.
 *
 * Channels, films, playlists, guides, add-ons, subtitles and signed-in services never use this.
 * Off unless turned on (per Nuvio profile, kept on this device only). Off changes nothing: Sports
 * scores and "Trailers outside the VPN" go around the VPN as they do on their own.
 */
internal object AroundVpn {
    val SPORTS: Set<String> = setOf(
        "site.api.espn.com", "site.web.api.espn.com", "a.espncdn.com", "r2.thesportsdb.com",
        "www.thesportsdb.com", "i.ytimg.com", "www.youtube.com", "www.mlbstatic.com",
        "livetv-cloud.nuvioplusiptv.workers.dev"
    )
    val TMDB: Set<String> = setOf("api.themoviedb.org")
    val CALENDAR: Set<String> = TMDB + "api.tvmaze.com"
    val LOGOS: Set<String> = TMDB + setOf("api.github.com", "raw.githubusercontent.com", "iptv-org.github.io")
    val UPDATES: Set<String> = setOf("api.github.com")

    /** Public picture sites. A picture from a provider, add-on or home server is not on it. */
    val ARTWORK: Set<String> = setOf(
        "image.tmdb.org", "images.metahub.space", "episodes.metahub.space", "static.tvmaze.com", "a.espncdn.com", "r2.thesportsdb.com",
        "www.thesportsdb.com", "upload.wikimedia.org", "commons.wikimedia.org", "thumb.wikimedia.org",
        "i.ytimg.com", "img.youtube.com", "www.mlbstatic.com", "assets.leaguestat.com",
        "raw.githubusercontent.com"
    )

    private const val PREFS = "nuvio_around_vpn"

    @Volatile private var prefs: SharedPreferences? = null

    internal var activeProfile: () -> Int = { VpnPlaybackProtection.activeUserProfile() }

    fun initialize(context: Context) {
        prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        runCatching { VpnPlaybackProtection.observeConnectionRecovered { forget() } }
    }

    /**
     * True only when this profile has turned "When it fails" on. "Off" is the default, and holds
     * until the saved settings and the profile are known.
     */
    fun whenItFails(): Boolean {
        val saved = prefs ?: return false
        val profile = activeProfile()
        return profile > 0 && saved.getBoolean("on_$profile", false)
    }

    fun setWhenItFails(value: Boolean) {
        prefs?.edit()?.putBoolean("on_${activeProfile()}", value)?.apply()
        forget()
        // Connections already made around the VPN must not be used again.
        Thread({
            runCatching { ForkHttp.base.connectionPool.evictAll() }
            runCatching { outsidePool.evictAll() }
        }, "vpn-route-change").start()
    }

    /** Sites that only answered around the VPN a moment ago, and until when to go straight there. */
    private val failed = ConcurrentHashMap<String, Long>()

    fun forget() = failed.clear()

    private val outsidePool by lazy { ConnectionPool() }

    private val outsideClient by lazy {
        OutsideVpn.skipVpn(OkHttpClient.Builder())
            .connectionPool(outsidePool)
            .followRedirects(false)
            .followSslRedirects(false)
            .cookieJar(CookieJar.NO_COOKIES)
            .callTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    private fun send(request: Request, connectMs: Int, readMs: Int): Response =
        outsideClient.newBuilder()
            .connectTimeout(connectMs.toLong(), TimeUnit.MILLISECONDS)
            .readTimeout(readMs.toLong(), TimeUnit.MILLISECONDS)
            .build()
            .newCall(request)
            .execute()

    /** Add it last to an information client, so it sees the request as it will be sent. */
    fun interceptor(hosts: Set<String>, followRedirects: Boolean = true): Interceptor = Fallback(
        hosts = hosts,
        followRedirects = followRedirects,
        allowed = ::whenItFails,
        tunnel = VpnStartupGate::tunnel,
        startTunnel = VpnStartupGate::startTunnel,
        outside = ::send,
        failed = failed,
        publicKeys = setOf(BuildConfig.TMDB_API_KEY),
    )

    class Fallback(
        private val hosts: Set<String>,
        private val followRedirects: Boolean,
        private val allowed: () -> Boolean,
        private val tunnel: () -> Tunnel,
        private val startTunnel: (String) -> Unit,
        private val outside: (Request, Int, Int) -> Response,
        private val failed: ConcurrentHashMap<String, Long> = ConcurrentHashMap(),
        private val publicKeys: Set<String> = emptySet(),
        private val now: () -> Long = System::currentTimeMillis,
        private val pause: (Long) -> Unit = Thread::sleep,
    ) : Interceptor {

        override fun intercept(chain: Interceptor.Chain): Response {
            val request = chain.request()
            if (!allowed() || !mayLeave(request)) return chain.proceed(request)
            val state = tunnel()
            if (state == Tunnel.NOT_NEEDED || state == Tunnel.UNKNOWN) return chain.proceed(request)
            val host = request.url.host
            val connect = shortest(chain.connectTimeoutMillis(), CONNECT_MS)
            val read = shortest(chain.readTimeoutMillis(), READ_MS)
            if ((failed[host] ?: 0L) > now()) {
                return try {
                    goOutside(request, connect, read)
                } catch (e: IOException) {
                    failed.remove(host)
                    throw e
                }
            }
            if (state == Tunnel.DOWN && !cameUp(chain)) {
                startTunnel(request.url.toString())
                return goOutside(request, connect, read)
            }

            val started = now()
            val inside = try {
                chain.withConnectTimeout(connect, TimeUnit.MILLISECONDS)
                    .withReadTimeout(read, TimeUnit.MILLISECONDS)
                    .proceed(request)
            } catch (e: IOException) {
                if (chain.call().isCanceled()) {
                    // Given up on by the app. If the VPN had long enough, go straight around next time.
                    if (now() - started >= connect) failed[host] = now() + REMEMBER_MS
                    throw e
                }
                return try {
                    goOutside(request, connect, read).also { remember(host, it) }
                } catch (second: IOException) {
                    e.addSuppressed(second)
                    throw e
                }
            }
            if (inside.code !in TURNED_AWAY) return inside
            val around = try {
                goOutside(request, connect, read)
            } catch (e: IOException) {
                return inside
            }
            if (!worked(around)) {
                around.close()
                return inside
            }
            inside.close()
            remember(host, around)
            return around
        }

        private fun worked(response: Response) = response.code < 400 || response.code == 404

        private fun remember(host: String, response: Response) {
            if (worked(response)) failed[host] = now() + REMEMBER_MS
        }

        private fun cameUp(chain: Interceptor.Chain): Boolean {
            val deadline = now() + TUNNEL_WAIT_MS
            while (now() < deadline && !chain.call().isCanceled()) {
                pause(100)
                if (tunnel() == Tunnel.UP) return true
            }
            return false
        }

        private fun goOutside(request: Request, connect: Int, read: Int): Response {
            var next = request
            repeat(MAX_REDIRECTS) {
                val response = outside(next, connect, read)
                if (!followRedirects || !response.isRedirect) return response
                val target: HttpUrl? = response.header("Location")?.let { next.url.resolve(it) }
                response.close()
                val redirected = target?.let { next.newBuilder().url(it).build() }
                if (redirected == null || !mayLeave(redirected)) {
                    throw IOException("Not following a redirect around the VPN")
                }
                next = redirected
            }
            throw IOException("Too many redirects around the VPN")
        }

        /** Only reading, only https, only the listed sites, and nothing that says who is asking. */
        fun mayLeave(request: Request): Boolean {
            val url = request.url
            if (request.method != "GET" && request.method != "HEAD") return false
            if (!url.isHttps || url.host !in hosts) return false
            if (url.username.isNotEmpty() || url.password.isNotEmpty()) return false
            val ours = url.host == OUR_SERVICE
            if (request.headers.names().any {
                    PERSONAL_HEADER.containsMatchIn(it) && !(ours && it.equals(ForkService.HEADER, ignoreCase = true))
                }
            ) return false
            return (0 until url.querySize).none { i ->
                PERSONAL_QUERY.containsMatchIn(url.queryParameterName(i)) &&
                    url.queryParameterValue(i).orEmpty() !in publicKeys
            }
        }
    }

    private fun shortest(own: Int, limit: Int) = if (own in 1 until limit) own else limit

    private const val OUR_SERVICE = "livetv-cloud.nuvioplusiptv.workers.dev"
    private const val CONNECT_MS = 6_000
    private const val READ_MS = 10_000
    private const val TUNNEL_WAIT_MS = 3_000L
    private const val REMEMBER_MS = 10 * 60_000L
    private const val MAX_REDIRECTS = 5
    private val TURNED_AWAY = setOf(403, 429, 451, 503)
    private val PERSONAL_HEADER = Regex("(?i)authorization|cookie|token|key|secret|session|auth")
    private val PERSONAL_QUERY = Regex("(?i)key|token|secret|session|auth|password|user")
}
