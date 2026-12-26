package com.nuvio.tv.core.vpn

import android.content.pm.ProviderInfo
import com.nuvio.tv.livetv.data.AroundVpn
import com.nuvio.tv.livetv.data.OutsideVpn
import com.nuvio.vpn.android.VpnInitializationProvider
import com.nuvio.vpn.android.VpnStartupGate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.net.ProxySelector

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class TrailerVpnRouteTest {

    private val base = OkHttpClient()
    private val outsideSockets = OutsideVpn.skipVpn(OkHttpClient.Builder()).build().socketFactory
    private var profile = 1
    private val realProfile = TrailerVpnRoute.activeProfile

    @Before
    fun setUp() {
        TrailerVpnRoute.activeProfile = { profile }
        TrailerVpnRoute.initialize(RuntimeEnvironment.getApplication())
    }

    @After
    fun tearDown() {
        profile = 1
        TrailerVpnRoute.setOutsideVpn(false)
        TrailerVpnRoute.activeProfile = realProfile
        TrailerVpnRoute.tunnel = VpnStartupGate::tunnel
        TrailerVpnRoute.startTunnel = VpnStartupGate::startTunnel
    }

    @Test
    fun `off until chosen, and only for the profile that chose it`() {
        assertFalse(TrailerVpnRoute.outsideVpn())
        TrailerVpnRoute.setOutsideVpn(true)
        assertTrue(TrailerVpnRoute.outsideVpn())
        profile = 2
        assertFalse(TrailerVpnRoute.outsideVpn())
    }

    @Test
    fun `a trailer lookup keeps the normal client while the option is off`() : Unit = runBlocking {
        TrailerVpnRoute.lookUp<Unit> {
            assertSame(base, TrailerVpnRoute.client(base))
            Unit
        }
    }

    @Test
    fun `only trailer lookups leave the VPN`() : Unit = runBlocking {
        TrailerVpnRoute.setOutsideVpn(true)
        assertSame(base, TrailerVpnRoute.client(base))
        TrailerVpnRoute.lookUp<Unit> {
            val outside = TrailerVpnRoute.client(base)
            assertSame(outsideSockets, outside.socketFactory)
            assertNotSame(base.connectionPool, outside.connectionPool)
            Unit
        }
        assertSame(base, TrailerVpnRoute.client(base))
    }

    @Test
    fun `a trailer lookup outside the VPN does not wait for the Full app tunnel`() : Unit = runBlocking {
        val device = ProxySelector.getDefault()
        try {
            val context = RuntimeEnvironment.getApplication()
            VpnInitializationProvider().attachInfo(context, ProviderInfo().apply {
                authority = "${context.packageName}.nuvio.vpn.init"
            })
            val gated = OkHttpClient()
            assertTrue(gated.proxySelector is VpnStartupGate)
            TrailerVpnRoute.setOutsideVpn(true)
            TrailerVpnRoute.lookUp<Unit> {
                assertFalse(TrailerVpnRoute.client(gated).proxySelector is VpnStartupGate)
                Unit
            }
        } finally {
            ProxySelector.setDefault(device)
        }
    }

    @Test
    fun `work started in its own scope still counts as the lookup`() : Unit = runBlocking {
        TrailerVpnRoute.setOutsideVpn(true)
        TrailerVpnRoute.lookUp<Unit> {
            val carried = CoroutineScope(Dispatchers.IO + TrailerVpnRoute.carry())
                .async { TrailerVpnRoute.client(base).socketFactory }
            assertEquals(outsideSockets, carried.await())
            Unit
        }
        val notCarried = CoroutineScope(Dispatchers.IO + TrailerVpnRoute.carry())
            .async { TrailerVpnRoute.client(base) }
        assertSame(base, notCarried.await())
    }

    @Test
    fun `Never keeps trailers inside and remembers the trailer switch`() {
        AroundVpn.initialize(RuntimeEnvironment.getApplication())
        val before = AroundVpn.activeProfile
        AroundVpn.activeProfile = { profile }
        try {
            TrailerVpnRoute.setOutsideVpn(true)
            AroundVpn.setWhenItFails(false)
            assertFalse(TrailerVpnRoute.outsideVpn())
            AroundVpn.setWhenItFails(true)
            assertTrue(TrailerVpnRoute.outsideVpn())
        } finally {
            AroundVpn.setWhenItFails(true)
            AroundVpn.activeProfile = before
        }
    }

    private fun unreachable() = OkHttpClient.Builder()
        .addInterceptor { throw java.io.IOException("turned away") }
        .build()

    private fun request() = okhttp3.Request.Builder().url("https://www.youtube.com/x").build()

    @Test
    fun `a lookup that cannot reach YouTube inside is run again outside`() : Unit = runBlocking {
        TrailerVpnRoute.tunnel = { VpnStartupGate.Tunnel.UP }
        val ways = mutableListOf<Boolean>()
        val found = TrailerVpnRoute.lookUp {
            ways += TrailerVpnRoute.outsideVpn()
            if (TrailerVpnRoute.outsideVpn()) {
                "trailer"
            } else {
                runCatching { TrailerVpnRoute.client(unreachable()).newCall(request()).execute() }
                null
            }
        }
        assertEquals("trailer", found)
        assertEquals(listOf(false, true), ways)
        // Playback follows, and the switch itself stays off.
        assertTrue(TrailerVpnRoute.outsideVpn())
        assertFalse(TrailerVpnRoute.chosen())
    }

    @Test
    fun `a title with no trailer is not asked about outside`() : Unit = runBlocking {
        TrailerVpnRoute.tunnel = { VpnStartupGate.Tunnel.UP }
        var runs = 0
        assertEquals(null, TrailerVpnRoute.lookUp<String> { runs++; null })
        assertEquals(1, runs)
        assertFalse(TrailerVpnRoute.outsideVpn())
    }

    @Test
    fun `with the tunnel down the lookup goes outside without trying inside`() : Unit = runBlocking {
        TrailerVpnRoute.tunnel = { VpnStartupGate.Tunnel.DOWN }
        var asked = 0
        TrailerVpnRoute.startTunnel = { asked++ }
        val ways = mutableListOf<Boolean>()
        TrailerVpnRoute.lookUp { ways += TrailerVpnRoute.outsideVpn() }
        assertEquals(listOf(true), ways)
        assertEquals(1, asked)
    }
}
