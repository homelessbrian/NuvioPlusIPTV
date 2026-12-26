/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.livetv.ui

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale
import java.util.TimeZone

class ClockInRightToLeftTest {
    private val locale = Locale.getDefault()
    private val zone = TimeZone.getDefault()

    @After fun restore() {
        Locale.setDefault(locale)
        TimeZone.setDefault(zone)
    }

    @Test fun latinTextStaysInOnePieceInHebrewAndArabic() {
        for (language in listOf("he", "ar")) {
            assertEquals("\u20665:00 PM\u2069", keptTogether("5:00 PM", Locale.forLanguageTag(language)))
            assertEquals("\u2066161/7 (20 ov, target 192)\u2069", keptTogether("161/7 (20 ov, target 192)", Locale.forLanguageTag(language)))
        }
    }

    @Test fun otherTextIsLeftAlone() {
        assertEquals("5:00 PM", keptTogether("5:00 PM", Locale.US))
        assertEquals("17:00", keptTogether("17:00", Locale.forLanguageTag("he")))
        assertEquals("5:00 م", keptTogether("5:00 م", Locale.forLanguageTag("ar")))
        assertEquals("109", keptTogether("109", Locale.forLanguageTag("ar")))
    }

    @Test fun clockTimesAndRangesUseIt() {
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        val five = 17 * 3_600_000L
        Locale.setDefault(Locale.US)
        val plain = formatClock(five, false)
        assertEquals("$plain – ${formatClock(five + 3_600_000L, false)}", formatRange(five, five + 3_600_000L, false))
        assertEquals(keptTogether(plain, Locale.US), plain)
        Locale.setDefault(Locale.forLanguageTag("he"))
        assertEquals("17:00 – 18:00", formatRange(five, five + 3_600_000L, true))
    }
}
