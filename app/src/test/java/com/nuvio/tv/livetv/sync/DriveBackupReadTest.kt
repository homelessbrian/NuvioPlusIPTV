/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.tv.livetv.sync

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class DriveBackupReadTest {
    @Test fun onlyConfirmedAbsenceAllowsCreation() = runBlocking {
        assertNull(DriveBackupRead.fileId("""{"files":[]}"""))
        assertNull(DriveBackupRead.read(null) { error("unexpected download") })
        for (invalid in listOf("{", "{}", """{"files":[{}]}""", """{"files":[{"id":42}]}""")) {
            assertTrue(runCatching { DriveBackupRead.fileId(invalid) }.isFailure)
        }
        val id = DriveBackupRead.fileId("""{"files":[{"id":"existing"}]}""")
        assertEquals("existing", id)
        assertNotNull(DriveBackupRead.read(id) { """{"format":1,"data":{}}""" })
        Unit
    }

    @Test fun failedReadStopsBackupInsteadOfUsingAnEmptyRemote() = runBlocking {
        var writes = 0
        for (invalid in listOf(null, "{", "{}", """{"data":[]}""")) {
            val result = runCatching {
                DriveBackupRead.read("existing") { invalid ?: error("HTTP 503") }
                writes++
            }
            assertTrue(result.isFailure)
        }
        assertEquals(0, writes)
    }
}
