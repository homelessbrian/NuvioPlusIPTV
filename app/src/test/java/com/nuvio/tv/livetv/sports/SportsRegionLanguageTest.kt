package com.nuvio.tv.livetv.sports

import android.app.Application
import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The default leagues' region when the app's language (the default locale) names no country. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "en-rUS")
class SportsRegionLanguageTest {
    private val before = Locale.getDefault()

    @After fun restore() = Locale.setDefault(before)

    @Test fun `a language without a country keeps the TV's country`() {
        Locale.setDefault(Locale.forLanguageTag("ar"))
        assertEquals("US", SportsCatalog.deviceRegion())
    }

    @Test fun `a language with a country still decides`() {
        Locale.setDefault(Locale.forLanguageTag("en-GB"))
        assertEquals("UK", SportsCatalog.deviceRegion())
        Locale.setDefault(Locale.forLanguageTag("pt-BR"))
        assertEquals("OTHER", SportsCatalog.deviceRegion())
    }

    @Test fun `a region the user chose is kept`() {
        Locale.setDefault(Locale.forLanguageTag("ar"))
        assertEquals("CA", SportsCatalog.regionOf(SportsSettings(region = "CA")))
    }
}
