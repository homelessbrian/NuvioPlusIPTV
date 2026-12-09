package com.nuvio.tv.livetv.record

import android.Manifest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * On Android 10 and older there is no "All files access": the folder browser runs on the
 * storage permission instead. Access must read as off until the permission is granted.
 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [28])
class DriveFoldersAccessTest {

    @Test fun legacyAccessFollowsStoragePermission() {
        val context = RuntimeEnvironment.getApplication()
        assertTrue(DriveFolders.supported())
        assertFalse(DriveFolders.hasAccess(context))
        shadowOf(context).grantPermissions(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        assertTrue(DriveFolders.hasAccess(context))
    }
}
