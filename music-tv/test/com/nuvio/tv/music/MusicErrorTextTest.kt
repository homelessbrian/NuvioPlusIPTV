/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.music

import java.io.IOException
import java.net.UnknownHostException
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicErrorTextTest {
    private val offline = UnknownHostException("Unable to resolve host \"music.youtube.com\"")

    @Test fun aServerThatCannotBeFoundMeansOffline() {
        assertTrue(isMusicOffline(offline))
        assertTrue(isMusicOffline(RuntimeException(IOException(offline))))
    }

    @Test fun otherErrorsKeepTheirOwnText() {
        assertFalse(isMusicOffline(IOException("403")))
        assertFalse(isMusicOffline(null))
    }
}
