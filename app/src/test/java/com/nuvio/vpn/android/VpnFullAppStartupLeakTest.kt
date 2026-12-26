package com.nuvio.vpn.android

import android.content.pm.ProviderInfo
import com.nuvio.vpn.core.ProtectionMode
import com.nuvio.tv.livetv.data.OutsideVpn
import okhttp3.Dns
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.URI
import java.net.UnknownHostException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Full app VPN with no tunnel yet, as at app start. Requests made by ordinary clients (add-on
 * lists, posters, sync) ask the process's proxy selector which way to go.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class VpnFullAppStartupLeakTest {

    private val original = ProxySelector.getDefault()
    private val worker = Executors.newSingleThreadExecutor()
    private val blocked = Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", 1))

    @Before
    fun startApp() {
        val context = RuntimeEnvironment.getApplication()
        VpnInitializationProvider().attachInfo(context, ProviderInfo().apply {
            authority = "${context.packageName}.nuvio.vpn.init"
        })
    }

    @After
    fun tearDown() {
        useVpnModeForTest(ProtectionMode.OFF)
        ProxySelector.setDefault(original)
        worker.shutdownNow()
    }

    private fun routeFor(address: String): Proxy = routeFor(ProxySelector.getDefault(), address)

    private fun routeFor(selector: ProxySelector, address: String): Proxy = worker.submit<Proxy> {
        selector.select(URI(address)).first()
    }.get(90, TimeUnit.SECONDS)

    @Test
    fun fullAppWithNoTunnelLetsNothingOut() {
        useVpnModeForTest(ProtectionMode.APP_WIDE)

        assertEquals(blocked, routeFor("https://addon.example/manifest.json"))
        assertEquals(blocked, routeFor("http://addon.example/manifest.json"))
    }

    @Test
    fun aClientThatSkipsTheVpnOnPurposeIsNotHeld() {
        useVpnModeForTest(ProtectionMode.APP_WIDE)
        // Sports scores: they load with the VPN down, as they are meant to go around it.
        val client = OutsideVpn.skipVpn(OkHttpClient.Builder()).build()

        assertEquals(Proxy.NO_PROXY, routeFor(client.proxySelector, "https://scores.example/today"))
        assertEquals(blocked, routeFor(OkHttpClient().proxySelector, "https://addon.example/x"))
    }

    @Test
    fun aClientThatSkipsTheVpnKeepsItsOwnLookupWhenThereIsNoVpn() {
        val own = listOf(InetAddress.getByAddress(byteArrayOf(10, 0, 0, 1)))
        val client = OutsideVpn.skipVpn(OkHttpClient.Builder().dns(answering { own })).build()

        assertEquals(own, client.dns.lookup("scores.example"))
    }

    /** With the VPN's server out of reach the normal lookup goes into the tunnel and is never answered. */
    @Test
    fun aClientThatSkipsTheVpnLooksUpUnderIt() {
        val under = listOf(InetAddress.getByAddress(byteArrayOf(203.toByte(), 0, 113, 7)))
        val deadTunnel = answering { throw UnknownHostException(it) }

        assertEquals(under, OutsideVpn.lookup(deadTunnel) { under }.lookup("scores.example"))
    }

    private fun answering(answer: (String) -> List<InetAddress>) = object : Dns {
        override fun lookup(hostname: String) = answer(hostname)
    }

    @Test
    fun theDeviceItselfStaysReachableInFullApp() {
        useVpnModeForTest(ProtectionMode.APP_WIDE)

        assertEquals(Proxy.NO_PROXY, routeFor("http://127.0.0.1:8090/stream"))
        assertEquals(Proxy.NO_PROXY, routeFor("http://localhost:8090/stream"))
    }

    @Test
    fun otherModesAreLeftAsTheyWere() {
        for (mode in listOf(ProtectionMode.OFF, ProtectionMode.HTTP_ONLY, ProtectionMode.HTTP_HTTPS)) {
            useVpnModeForTest(mode)

            assertEquals(mode.name, Proxy.NO_PROXY, routeFor("https://addon.example/manifest.json"))
        }
    }
}
