package com.nuvio.tv.core.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LowMemoryMovieBufferTest {
    @Test
    fun `a low-memory box on the standard buffer settings is guarded`() {
        assertTrue(LowMemoryMovieBuffer.guards(roomy = false, customBuffers = false, performanceMode = false))
    }

    @Test
    fun `a box with room is left alone`() {
        assertFalse(LowMemoryMovieBuffer.guards(roomy = true, customBuffers = false, performanceMode = false))
    }

    @Test
    fun `custom buffers and performance mode are left alone on any box`() {
        assertFalse(LowMemoryMovieBuffer.guards(roomy = false, customBuffers = true, performanceMode = false))
        assertFalse(LowMemoryMovieBuffer.guards(roomy = false, customBuffers = false, performanceMode = true))
    }
}
