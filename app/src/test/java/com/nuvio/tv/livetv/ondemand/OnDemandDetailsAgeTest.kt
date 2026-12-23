package com.nuvio.tv.livetv.ondemand

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OnDemandDetailsAgeTest {
    private val day = 24L * 60 * 60 * 1000

    @Test fun `a series' episode list is asked for again after a day`() {
        assertFalse(OnDemandRepository.detailsStale(VodKind.SERIES, 1_000L, 1_000L + day - 1))
        assertTrue(OnDemandRepository.detailsStale(VodKind.SERIES, 1_000L, 1_000L + day))
        assertFalse(OnDemandRepository.detailsStale(VodKind.MOVIE, 1_000L, 1_000L + 30 * day))
    }
}
