/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.youtube

import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class VideoManifestTest {
    @After fun cleanup() = YouTubeMpdServer.clear()

    @Test fun manifestIsPrivateAndExpiresWhenThePageCloses() {
        val data = "<MPD><Period/></MPD>".toByteArray()
        val uri = YouTubeMpdServer.publish("demo", data, keepCaptionLanguages = setOf("en"))
        assertEquals("nuvio-video://local/demo.mpd", uri)
        assertArrayEquals(data, YouTubeMpdServer.resolve(listOf("demo.mpd")))
        assertNull(YouTubeMpdServer.resolve(listOf("other.mpd")))
        assertNull(YouTubeMpdServer.resolve(listOf("..", "demo.mpd")))
        assertNull(YouTubeMpdServer.resolve(listOf("cap", "demo", "not-a-number")))
        YouTubeMpdServer.clear()
        assertNull(YouTubeMpdServer.resolve(listOf("demo.mpd")))
    }
}
