/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.tv.livetv.mui

import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

class ArchiveDayTest {
    @Test fun localDaysIncludeBothShortAndLongSundays() {
        val zone = ZoneId.of("America/New_York")
        fun day(local: String) = archiveDay(LocalDateTime.parse(local).atZone(zone).toInstant().toEpochMilli(), zone)
        assertEquals(day("2026-03-08T12:00"), day("2026-03-09T00:30").minusDays(1))
        assertEquals(day("2026-10-31T12:00"), day("2026-11-01T23:30").minusDays(1))
    }
}
