package com.nuvio.tv

import com.nuvio.vpn.android.VpnHttpClient
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.rules.ExternalResource

/**
 * Lets a host test make real HTTP calls to its own local server. Android's VPN start-up provider is
 * absent here, so the app's wrapper would refuse every call; only that wrapper is replaced.
 */
class LoopbackWithoutVpn : ExternalResource() {
    override fun before() {
        mockkStatic(VpnHttpClient::class)
        every { VpnHttpClient.wrap(any()) } answers {
            val client = firstArg<OkHttpClient>()
            mockk<VpnHttpClient> {
                every { newCall(any()) } answers {
                    val request = firstArg<Request>()
                    check(request.url.host in setOf("localhost", "127.0.0.1", "::1")) { "Host tests must use a local server" }
                    client.newCall(request)
                }
            }
        }
    }

    override fun after() = unmockkStatic(VpnHttpClient::class)
}
