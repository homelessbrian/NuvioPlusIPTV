package com.nuvio.tv.livetv.record

import java.io.IOException
import org.junit.Assert.*
import org.junit.Test

class RecordingSchedulePersistenceTest {
    @Test fun failedWriteDoesNotPublishOrArm() {
        var published = false
        val error = runCatching {
            persistRecordingChange({ throw IOException("disk full") }, { published = true })
        }.exceptionOrNull()
        assertTrue(error is IOException)
        assertFalse(published)
    }

    @Test fun successfulWritePrecedesPublication() {
        val events = mutableListOf<String>()
        persistRecordingChange({ events += "write" }, { events += "publish" })
        assertEquals(listOf("write", "publish"), events)
    }
}
