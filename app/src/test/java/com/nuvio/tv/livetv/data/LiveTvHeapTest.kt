package com.nuvio.tv.livetv.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveTvHeapTest {
    @Test fun `small heap safeguards include the full 384 MiB limit`() {
        for (mib in listOf(224L, 300L, 320L, 384L)) {
            assertTrue("$mib MiB", isSmallLiveTvHeap(mib shl 20))
        }
    }

    @Test fun `larger heaps keep normal buffering and Sports refreshes`() {
        assertFalse(isSmallLiveTvHeap((384L shl 20) + 1))
        assertFalse(isSmallLiveTvHeap(512L shl 20))
    }

    @Test fun `unknown or unbounded heap sizes stay outside the small heap tier`() {
        assertFalse(isSmallLiveTvHeap(-1L))
        assertFalse(isSmallLiveTvHeap(0L))
        assertFalse(isSmallLiveTvHeap(Long.MAX_VALUE))
    }
}
