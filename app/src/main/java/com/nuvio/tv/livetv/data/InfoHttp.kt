package com.nuvio.tv.livetv.data

import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** For the logo lists and title matching: public information, so it may go around the VPN. */
internal object InfoHttp {
    val client: OkHttpClient by lazy {
        ForkHttp.builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .addInterceptor(AroundVpn.interceptor(AroundVpn.LOGOS))
            .build()
    }

    /** The answer as JSON, or null when there is none. */
    fun json(url: String): JSONObject? = runCatching {
        client.newCall(Request.Builder().url(url).build()).execute().use { r ->
            if (r.isSuccessful) r.body?.string()?.let(::JSONObject) else null
        }
    }.getOrNull()
}
