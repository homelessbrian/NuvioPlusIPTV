package com.nuvio.tv.livetv.sync

import android.app.Application
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class AutoBackupTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun `automatic backups stay in the given folder and only the newest three are kept`() {
        val dir = File(folder.root, "auto")
        val saved = (1..5).map { LiveTvBackupFile.saveAutoIn(dir, byteArrayOf(it.toByte()), it * 3_600_000L) }
        assertTrue(saved.all { it != null && it.startsWith(dir.absolutePath) })
        val kept = LiveTvBackupFile.listIn(dir)
        assertEquals(3, kept.size)
        assertEquals(listOf(5, 4, 3), kept.map { File(dir, it.name).readBytes().single().toInt() })
    }
}
