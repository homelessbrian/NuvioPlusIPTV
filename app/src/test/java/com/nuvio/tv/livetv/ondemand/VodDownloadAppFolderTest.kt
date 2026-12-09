package com.nuvio.tv.livetv.ondemand

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.util.UUID

/**
 * Downloads saved to the app's own folder on a drive (the fallback for boxes with no folder
 * picker): the file must land in a "downloads" folder beside the recordings one, survive a
 * reopen, and an unknown drive must refuse rather than guess.
 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34])
class VodDownloadAppFolderTest {

    @Test fun appFolderRoundTripOnThisDevice() {
        val context = RuntimeEnvironment.getApplication()
        val target = VodDownloadFolder(VodDownloadFiles.APP_PREFIX + "primary", "This Device")
        val movie = SavedVod(VodDownload(UUID.randomUUID().toString(), "Movie"), "movie:fixture:9", null, null, null, target, "mp4")
        val bytes = byteArrayOf(1, 2, 3, 4, 5)

        val files = VodDownloadFiles(context, target.id)
        val part = files.createPart(movie)
        files.output(part).use { it.write(bytes) }
        assertNull(files.saved(movie))
        files.publish(movie, part)

        val uri = checkNotNull(files.saved(movie))
        assertArrayEquals(bytes, File(checkNotNull(uri.path)).readBytes())
        assertTrue(uri.path!!.contains("/downloads/"))

        // A fresh instance (as after an app restart) finds the same file.
        val reopened = VodDownloadFiles(context, target.id)
        assertNotNull(reopened.saved(movie))
        reopened.clean(movie, includeSaved = true)
        assertNull(reopened.saved(movie))
    }

    @Test fun unknownAppDriveRefuses() {
        val context = RuntimeEnvironment.getApplication()
        assertThrows(VodDownloadError::class.java) { VodDownloadFiles(context, VodDownloadFiles.APP_PREFIX + "no-such-drive") }
    }
}
