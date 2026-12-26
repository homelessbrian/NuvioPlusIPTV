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
    fun `a trailer lookup keeps the normal client while the option is off`() = runBlocking {
        withContext(TrailerVpnRoute.lookupContext()) {
            assertSame(base, TrailerVpnRoute.client(base))
        }
    }

    @Test
    fun `only trailer lookups leave the VPN`() = runBlocking {
        TrailerVpnRoute.setOutsideVpn(true)
        assertSame(base, TrailerVpnRoute.client(base))
        withContext(TrailerVpnRoute.lookupContext()) {
            val outside = TrailerVpnRoute.client(base)
            assertSame(outsideSockets, outside.socketFactory)
            assertNotSame(base.connectionPool, outside.connectionPool)
        }
        assertSame(base, TrailerVpnRoute.client(base))
    }

    @Test
    fun `a trailer lookup outside the VPN does not wait for the Full app tunnel`() = runBlocking {
        val device = ProxySelector.getDefault()
        try {
            val context = RuntimeEnvironment.getApplication()
            VpnInitializationProvider().attachInfo(context, ProviderInfo().apply {
                authority = "${context.packageName}.nuvio.vpn.init"
            })
            val gated = OkHttpClient()
            assertTrue(gated.proxySelector is VpnStartupGate)
            TrailerVpnRoute.setOutsideVpn(true)
            withContext(TrailerVpnRoute.lookupContext()) {
                assertFalse(TrailerVpnRoute.client(gated).proxySelector is VpnStartupGate)
            }
        } finally {
            ProxySelector.setDefault(device)
        }
    }

    @Test
    fun `work started in its own scope still counts as the lookup`() = runBlocking {
        TrailerVpnRoute.setOutsideVpn(true)
        withContext(TrailerVpnRoute.lookupContext()) {
            val carried = CoroutineScope(Dispatchers.IO + TrailerVpnRoute.carry())
                .async { TrailerVpnRoute.client(base).socketFactory }
            assertEquals(outsideSockets, carried.await())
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
}
