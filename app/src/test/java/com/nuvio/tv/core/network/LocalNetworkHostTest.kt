package com.nuvio.tv.core.network

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalNetworkHostTest {
    @Test
    fun localHostsAreAccepted() {
        listOf("192.168.1.10", "10.0.0.1", "172.16.0.1", "127.0.0.1", "nas.local", "nas", "::1", "localhost")
            .forEach { assertTrue(it, isLocalNetworkHost(it)) }
    }

    @Test
    fun publicHostsAreRefused() {
        listOf("8.8.8.8", "172.32.0.1", "example.com", "192.168.1.10.evil.com", "api.tiffara.com")
            .forEach { assertFalse(it, isLocalNetworkHost(it)) }
    }
}
