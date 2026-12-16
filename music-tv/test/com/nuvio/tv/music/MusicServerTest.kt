/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.music

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicServerTest {
    @Test fun sameServerIncludesTheEffectivePort() {
        val base = "https://music.example/library/"
        assertTrue(sameMusicServer(base, "https://MUSIC.example:443/album/1"))
        assertFalse(sameMusicServer(base, "http://music.example/library/"))
        assertFalse(sameMusicServer(base, "https://music.example:8443/library/"))
        assertFalse(sameMusicServer(base, "https://elsewhere.example/library/"))
        assertFalse(sameMusicServer(base, "https://user@music.example/library/"))
        assertFalse(sameMusicServer(base, "file:///sdcard/Music/"))
    }
}
