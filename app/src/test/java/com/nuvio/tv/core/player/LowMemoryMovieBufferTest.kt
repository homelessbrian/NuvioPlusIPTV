package com.nuvio.tv.core.player

import com.nuvio.tv.data.local.PlayerSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LowMemoryMovieBufferTest {
    private fun mb(n: Long) = n shl 20

    @Test
    fun `a 2 GB box on the standard buffer settings is guarded`() {
        assertTrue(LowMemoryMovieBuffer.guards(mb(1_900), customBuffers = false, performanceMode = false))
        assertTrue(LowMemoryMovieBuffer.guards(mb(1_740), customBuffers = false, performanceMode = false))
    }

    @Test
    fun `boxes with 2 GB or more are left alone, whatever the app's own memory limit`() {
        assertFalse(LowMemoryMovieBuffer.guards(mb(2_048), customBuffers = false, performanceMode = false))
        assertFalse(LowMemoryMovieBuffer.guards(mb(2_800), customBuffers = false, performanceMode = false))
        assertFalse(LowMemoryMovieBuffer.guards(mb(3_715), customBuffers = false, performanceMode = false))
    }

    @Test
    fun `a box whose memory cannot be read is left alone`() {
        assertFalse(LowMemoryMovieBuffer.guards(0, customBuffers = false, performanceMode = false))
    }

    @Test
    fun `custom buffers and performance mode are left alone on any box`() {
        assertFalse(LowMemoryMovieBuffer.guards(mb(1_900), customBuffers = true, performanceMode = false))
        assertFalse(LowMemoryMovieBuffer.guards(mb(1_900), customBuffers = false, performanceMode = true))
    }

    @Test
    fun `the guard keeps a higher smallest size and the switch keeps its own`() {
        assertEquals(64L shl 20, LowMemoryMovieBuffer.floorBytes(PlayerSettings()))
        assertNull(LowMemoryMovieBuffer.floorBytes(PlayerSettings(adaptiveVodBufferEnabled = true)))
    }
}
