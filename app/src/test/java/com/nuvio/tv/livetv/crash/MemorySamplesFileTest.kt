package com.nuvio.tv.livetv.crash

import android.content.Context
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [28])
class MemorySamplesFileTest {
    @Test
    fun `what was saved before a kill is in the next start's report`() {
        val app: Context = RuntimeEnvironment.getApplication()
        val file = File(app.filesDir, "memory_samples.txt")
        MemorySamples.save(file, 123, listOf("    0m05s: total 600", MemorySamples.CLOSED))
        // The next start sets the last run's file aside before anything new is written.
        MemorySamples.rotate(app)
        val report = MemorySamples.report(app, 123)
        assertTrue(report, report.contains("total 600"))
        assertTrue(report, report.contains(MemorySamples.CLOSED))
        // A start after that must not show them as its own.
        MemorySamples.rotate(app)
        assertTrue(MemorySamples.report(app, 123).contains("no samples"))
    }
}
