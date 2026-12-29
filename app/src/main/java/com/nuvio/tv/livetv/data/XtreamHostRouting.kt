package com.nuvio.tv.livetv.data

import android.content.Context
import android.content.SharedPreferences
import com.nuvio.tv.livetv.model.PlaylistSource
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import java.io.EOFException
import java.io.IOException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.net.URLDecoder
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/** Routes requests for a single Xtream login without changing its saved list or channel keys. */
internal class XtreamEndpoints {
    @Volatile private var rules: List<Login> = emptyList()
    @Volatile private var preferences: SharedPreferences? = null

    fun initialize(context: Context) {
        preferences = context.getSharedPreferences("xtream_preferred_hosts", Context.MODE_PRIVATE)
    }

    @Synchronized
    fun update(sources: List<PlaylistSource>) {
        val old = rules.associateBy { it.id }
        val next = sources.asSequence()
            .filter { it.enabled && it.isXtream && !it.xtreamBackupHosts.isNullOrEmpty() }
            .mapNotNull { source ->
                val primary = source.xtreamBase().toHttpUrlOrNull() ?: return@mapNotNull null
                val hosts = (listOf(primary) + source.xtreamBackupHosts.orEmpty().take(5).mapNotNull { it.toHttpUrlOrNull() })
                    .filter { it.encodedUsername.isEmpty() && it.encodedPassword.isEmpty() && it.query == null && it.fragment == null }
                    .distinct()
                if (hosts.size < 2 || hosts[0] != primary) return@mapNotNull null
                val user = source.xtreamUsername.trim()
                val password = source.xtreamPassword.trim()
                val previous = old[source.id]?.takeIf { it.user == user && it.password == password && it.hosts == hosts }
                previous ?: run {
                    val saved = preferences?.getString(source.id, null)
                    val preferred = if (saved == null) 0 else hosts.indexOfFirst { fingerprint(it) == saved }
                    Login(source.id, user, password, hosts, preferred)
                }
            }.toList()
        rules = next
        val removed = old.keys - next.mapTo(HashSet()) { it.id }
        if (removed.isNotEmpty()) preferences?.edit()?.apply { removed.forEach { remove(it) } }?.apply()
    }

    internal class Login(val id: String, val user: String, val password: String, val hosts: List<HttpUrl>, preferred: Int) {
        @Volatile var preferred = preferred.takeIf { it in hosts.indices } ?: 0
    }

    internal class Attempt(
        val url: HttpUrl,
        internal val login: Login,
        internal val index: Int,
    )

    fun attempts(url: String): List<Attempt> {
        val active = rules
        if (active.isEmpty()) return emptyList()
        val request = url.toHttpUrlOrNull() ?: return emptyList()
        if (request.encodedUsername.isNotEmpty() || request.encodedPassword.isNotEmpty()) return emptyList()
        var match: Login? = null
        var remainder = ""
        for (login in active) {
            for (host in login.hosts) {
                if (host.scheme != request.scheme || host.host != request.host || host.port != request.port) continue
                val basePath = host.encodedPath.trimEnd('/')
                if (!request.encodedPath.startsWith("$basePath/")) continue
                val path = request.encodedPath.removePrefix(basePath)
                val parts = request.pathSegments.drop(host.pathSegments.dropLastWhile { it.isEmpty() }.size)
                if (!matchesLogin(request, parts, login)) continue
                // An ambiguous account match is safer left on its original address.
                if (match != null && (match !== login || remainder != path)) return emptyList()
                match = login
                remainder = path
            }
        }
        val login = match ?: return emptyList()
        val preferred = login.preferred
        val order = listOf(preferred) + login.hosts.indices.filter { it != preferred }
        return order.map { index ->
            val target = login.hosts[index].newBuilder()
                .encodedPath(login.hosts[index].encodedPath.trimEnd('/') + remainder)
                .encodedQuery(request.encodedQuery)
                .encodedFragment(request.encodedFragment)
                .build()
            Attempt(target, login, index)
        }
    }

    private fun matchesLogin(url: HttpUrl, parts: List<String>, login: Login): Boolean {
        if (parts.size == 1 && parts[0] in apiPaths) {
            return url.queryParameterValues("username") == listOf(login.user) &&
                url.queryParameterValues("password") == listOf(login.password)
        }
        val offset = if (parts.firstOrNull() in mediaPrefixes) 1 else 0
        if (parts.size < offset + 3) return false
        if (parts[offset] == login.user && parts[offset + 1] == login.password) return true
        val encoded = url.encodedPathSegments.takeLast(parts.size)
        return runCatching {
            URLDecoder.decode(encoded[offset], "UTF-8") == login.user &&
                URLDecoder.decode(encoded[offset + 1], "UTF-8") == login.password
        }.getOrDefault(false)
    }

    @Synchronized
    fun remember(attempt: Attempt) {
        val login = attempt.login
        if (rules.none { it === login } || login.preferred == attempt.index) return
        login.preferred = attempt.index
        preferences?.edit()?.putString(login.id, fingerprint(login.hosts[attempt.index]))?.apply()
    }

    val interceptor = Interceptor { chain ->
        val request = chain.request()
        val options = if (request.method in setOf("GET", "HEAD")) attempts(request.url.toString()) else emptyList()
        if (options.isEmpty()) return@Interceptor chain.proceed(request)
        // Shorter connection timeout for explicitly configured failover. Streaming read timeouts stay intact.
        val connect = chain.withConnectTimeout(minOf(5_000, chain.connectTimeoutMillis()), TimeUnit.MILLISECONDS)
        for ((index, attempt) in options.withIndex()) {
            val last = index == options.lastIndex
            val response = try {
                connect.proceed(request.newBuilder().url(attempt.url).build())
            } catch (failure: IOException) {
                if (last || chain.call().isCanceled() || !isXtreamConnectionFailure(failure)) throw failure
                continue
            }
            if (!last && response.code in 500..599) {
                response.close()
                continue
            }
            if (response.isSuccessful) remember(attempt)
            return@Interceptor response
        }
        error("Xtream host selection returned no response")
    }

    private companion object {
        fun fingerprint(url: HttpUrl): String = MessageDigest.getInstance("SHA-256")
            .digest(url.toString().toByteArray()).joinToString("") { "%02x".format(it) }

        val apiPaths = setOf("player_api.php", "get.php", "xmltv.php")
        val mediaPrefixes = setOf("live", "movie", "series", "timeshift")
    }
}

internal fun isXtreamConnectionFailure(error: Throwable): Boolean =
    generateSequence(error) { it.cause?.takeUnless { cause -> cause === it } }
        .take(10)
        .any { it is SocketTimeoutException || it is SocketException || it is UnknownHostException || it is EOFException }

internal val XtreamHostRouting = XtreamEndpoints()
