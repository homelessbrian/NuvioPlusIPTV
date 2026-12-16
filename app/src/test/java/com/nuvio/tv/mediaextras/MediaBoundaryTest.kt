/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.mediaextras

import org.junit.Assert.*
import org.junit.Test

class MediaBoundaryTest {
    @Test fun webDavListingsCannotRedirectCredentials() {
        val base = "https://media.example/music/"
        assertTrue(insideCollection(base, "https://media.example:443/music/song%20title.mp3"))
        listOf("https://media.example:8443/music/song.mp3", "https://other.example/music/a",
            "http://media.example/music/a", "https://media.example/music-other/a",
            "https://media.example/music/%2e%2e/a", "https://media.example/music/%2f/a",
            "https://user@media.example/music/a").forEach { assertFalse(it, insideCollection(base, it)) }
    }

    @Test fun musicServersUseProtectedTransportAndSeparateCredentials() {
        assertEquals("https://media.example/sub/", serverBase("https://media.example/sub"))
        listOf("http://media.example", "https://user:pass@media.example", "file:///foo", "https://media.example/?token=a")
            .forEach { assertTrue(runCatching { serverBase(it) }.isFailure) }
    }
}
