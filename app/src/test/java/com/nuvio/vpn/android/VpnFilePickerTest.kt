package com.nuvio.vpn.android

import android.app.Application
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ResolveInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Pressing "add" on the VPN page: a stand-in app must not count as a file picker. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class)
class VpnFilePickerTest {
    private val context = RuntimeEnvironment.getApplication()
    private val get = Intent(Intent.ACTION_GET_CONTENT).setType("*/*")

    @Suppress("DEPRECATION")
    private fun answers(intent: Intent, packageName: String) {
        shadowOf(context.packageManager).addResolveInfoForIntent(intent, ResolveInfo().apply {
            activityInfo = ActivityInfo().also { it.packageName = packageName; it.name = "$packageName.Pick" }
        })
    }

    @Test fun nothingAnswersMeansNoPicker() {
        assertNull(DocumentPicker.intent(context))
    }

    @Test fun fireTvDummyAppIsNotAPicker() {
        answers(get, "com.amazon.dummy.contacts")
        assertNull(DocumentPicker.intent(context))
    }

    @Test fun androidTvStubIsNotAPicker() {
        answers(get, "com.android.tv.frameworkpackagestubs")
        assertNull(DocumentPicker.intent(context))
    }

    @Test fun aFileManagerIsStillUsedBesideTheDummy() {
        answers(get, "com.amazon.dummy.contacts")
        answers(get, "com.example.files")
        val intent = DocumentPicker.intent(context)
        assertNotNull(intent)
        assertEquals("com.example.files", intent!!.component?.packageName)
    }
}
