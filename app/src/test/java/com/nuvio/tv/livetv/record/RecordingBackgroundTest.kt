/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.livetv.record

import android.content.ComponentName
import android.content.ContextWrapper
import android.content.Intent
import android.content.res.Resources
import android.os.Build
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowPowerManager
import org.robolectric.util.ReflectionHelpers

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [28, 34])
class RecordingBackgroundTest {
    private val app = RuntimeEnvironment.getApplication()
    private val context = object : ContextWrapper(app) {
        var attempts = 0
        var refuse = false
        override fun startForegroundService(service: Intent): ComponentName? {
            attempts++
            if (refuse) throw IllegalStateException("Background start denied")
            return service.component
        }
    }

    @After fun stop() = LiveTvRecordingService.stop(context)

    @Test fun exitProtectsTheAlarmHandoffUntilRecorderStops() {
        assertTrue(LiveTvRecordingService.canTerminateOnExit())
        LiveTvRecordingService.start(context)
        assertFalse(LiveTvRecordingService.canTerminateOnExit())
        LiveTvRecordingService.stop(context)
        assertTrue(LiveTvRecordingService.canTerminateOnExit())
        LiveTvRecordingService.onAppLeaving(context)
        assertEquals(1, context.attempts)
    }

    @Test fun failedStartIsRetriedOnPauseWithoutKillingTheRecorder() {
        context.refuse = true
        LiveTvRecordingService.start(context)
        assertFalse(LiveTvRecordingService.canTerminateOnExit())
        context.refuse = false
        LiveTvRecordingService.onAppLeaving(context)
        assertEquals(2, context.attempts)
    }

    @Test fun healthyServiceIsLeftAloneAndLostLockIsReacquired() {
        val controller = Robolectric.buildService(LiveTvRecordingService::class.java)
        // This host suite has no packaged app resources. Keep the service and its
        // wake locks real, and supply only the notification text it needs to start.
        val labels = object : Resources(app.assets, app.resources.displayMetrics, app.resources.configuration) {
            override fun getText(id: Int): CharSequence = "recording-$id"
        }
        val service = controller.get()
        ReflectionHelpers.setField(service, "mBase", object : ContextWrapper(service.baseContext) {
            override fun getResources(): Resources = labels
        })
        controller.create()
        try {
            LiveTvRecordingService.start(context)
            controller.startCommand(0, 1)
            val lock = checkNotNull(ShadowPowerManager.getLatestWakeLock())
            assertTrue(lock.isHeld)
            LiveTvRecordingService.onAppLeaving(context)
            assertEquals(1, context.attempts)
            lock.release()
            LiveTvRecordingService.onAppLeaving(context)
            assertEquals(2, context.attempts)
            controller.startCommand(0, 2)
            assertTrue(checkNotNull(ShadowPowerManager.getLatestWakeLock()).isHeld)
            LiveTvRecordingService.stop(context)
        } finally {
            controller.destroy()
        }
        assertFalse(checkNotNull(ShadowPowerManager.getLatestWakeLock()).isHeld)
    }

    @Test fun aStopBeforeTheServiceIsInTheForegroundWaitsForIt() {
        val controller = Robolectric.buildService(LiveTvRecordingService::class.java)
        val labels = object : Resources(app.assets, app.resources.displayMetrics, app.resources.configuration) {
            override fun getText(id: Int): CharSequence = "recording-$id"
        }
        val service = controller.get()
        ReflectionHelpers.setField(service, "mBase", object : ContextWrapper(service.baseContext) {
            override fun getResources(): Resources = labels
        })
        controller.create()
        try {
            var stops = 0
            val counting = object : ContextWrapper(context) {
                override fun startForegroundService(service: Intent): ComponentName? = service.component
                override fun stopService(name: Intent): Boolean { stops++; return true }
            }
            LiveTvRecordingService.start(counting)
            LiveTvRecordingService.start(counting)
            LiveTvRecordingService.stop(counting)
            // Stopping it now would close the app: Android is still waiting for startForeground.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) assertEquals(0, stops)
            controller.startCommand(0, 1)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                assertNotNull(shadowOf(service).lastForegroundNotification)
                assertTrue(shadowOf(service).isStoppedBySelf)
                // Stopped by its start id, so Android keeps it for any start asked for since.
                assertEquals(1, shadowOf(service).stopSelfId)
                // The second start was asked for before the stop, so it stops too.
                controller.startCommand(0, 2)
                assertEquals(2, shadowOf(service).stopSelfId)
            }
        } finally {
            controller.destroy()
        }
    }

    @Test fun pendingNetworkCopySurvivesTheTransitionToScanning() {
        // Hold a pending segment in the queue without starting an actual SMB transfer.
        val stopped = Job().apply { cancel() }
        val files = RecordingFiles(app, CoroutineScope(stopped), onLibraryChanged = {})
        val dir = File(NetworkFolderStore.root(app), "fixture")
        files.track(dir)
        try {
            LiveTvRecordingService.start(context, scanning = true)
            assertFalse(LiveTvRecordingService.canTerminateOnExit())
        } finally {
            files.untrack(dir)
        }
        assertTrue(LiveTvRecordingService.canTerminateOnExit())
    }

    @Test fun commercialScanAloneDoesNotChangeFullExit() {
        LiveTvRecordingService.start(context)
        LiveTvRecordingService.start(context, scanning = true)
        assertTrue(LiveTvRecordingService.canTerminateOnExit())
        LiveTvRecordingService.onAppLeaving(context)
        assertEquals(2, context.attempts)
    }
}
