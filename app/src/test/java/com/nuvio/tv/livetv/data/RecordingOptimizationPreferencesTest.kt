package com.nuvio.tv.livetv.data

import android.content.Context
import android.content.SharedPreferences
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.domain.model.UserProfile
import com.nuvio.tv.livetv.sync.CloudPreferencePatch
import com.nuvio.tv.livetv.sync.DeviceSettingsBackup
import com.nuvio.tv.livetv.sync.PlaybackSettingsBackup
import com.nuvio.tv.livetv.sync.SyncParts
import com.nuvio.tv.settings.sharing.SharingPolicy
import com.nuvio.vpn.android.VpnBackup
import io.mockk.Runs
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class RecordingOptimizationPreferencesTest {
    private lateinit var directory: File
    private lateinit var preferences: LiveTvPreferences

    @Before fun setup() {
        directory = Files.createTempDirectory("recording-optimization-prefs").toFile()
        val context = mockk<Context>(relaxed = true) {
            every { applicationContext } returns this
            every { filesDir } returns directory
            every { getExternalFilesDir(null) } returns null
        }
        val profileManager = mockk<ProfileManager> {
            every { activeProfileId } returns MutableStateFlow(1)
            every { profiles } returns MutableStateFlow(listOf(UserProfile(1, "Primary", "#1E88E5")))
        }
        val playback = mockk<PlaybackSettingsBackup>(relaxed = true) {
            every { exportDeviceSettings() } answers { JSONObject() }
        }
        preferences = LiveTvPreferences(context, profileManager, mockk(relaxed = true), playback,
            mockk(relaxed = true), mockk(relaxed = true), sharingNative = io.mockk.mockk(relaxed = true))
        mockkStatic(VpnBackup::class)
        every { VpnBackup.prepareExport(any<Context>(), null) } returns "{\"version\":1,\"profiles\":[]}"
        every { VpnBackup.restoreSetup(any<Context>(), any<String>()) } just Runs
        SharingPolicy.install(null) { true }
    }

    @After fun cleanup() {
        unmockkStatic(VpnBackup::class)
        directory.deleteRecursively()
    }

    private fun choice(value: String) = JSONObject().put("t", "str").put("v", value)
    private fun liveChoices(data: JSONObject): JSONObject = DeviceSettingsBackup.decode(data)!!.getJSONObject("liveTv")
    private val names = listOf("recording_optimization", "recording_optimization_p2",
        "tv_setting_v1_live_recording_optimization", "tv_setting_v1_live_recording_optimization_p2",
        "mobile_setting_v1_layout_recording_optimization", "mobile_setting_v1_layout_recording_optimization_p2")

    @Test fun `only HEVC enables optimization and unrelated writes retain it`() = runTest {
        assertEquals("OFF", preferences.currentSettings().recordingOptimization)
        preferences.updateSettings { it.copy(recordingOptimization = "HEVC") }
        preferences.updateSettings { it.copy(showChannelNumbers = false) }
        assertEquals("HEVC", preferences.currentSettings().recordingOptimization)
        preferences.updateSettings { it.copy(recordingOptimization = "unexpected-future-value") }
        assertEquals("OFF", preferences.currentSettings().recordingOptimization)
    }

    @Test fun `portable export omits compression while explicit backup restores HEVC`() = runTest {
        preferences.updateSettings { it.copy(recordingOptimization = "HEVC") }
        assertTrue(preferences.exportForSync().keys().asSequence().none(DeviceSettingsBackup::isRecordingOptimization))
        val backup = JSONObject(preferences.exportForBackup().toString())
        assertFalse(backup.has("recording_optimization"))
        assertEquals("HEVC", liveChoices(backup).getJSONObject("recording_optimization").getString("v"))
        preferences.updateSettings { it.copy(recordingOptimization = "OFF") }
        preferences.importFromSync(backup)
        assertEquals("OFF", preferences.currentSettings().recordingOptimization)
        preferences.importFromBackup(backup)
        assertEquals("HEVC", preferences.currentSettings().recordingOptimization)
    }

    @Test fun `untouched Off default is captured and settings only restore keeps providers`() = runTest {
        val backup = JSONObject(preferences.exportForBackup().toString())
        assertEquals("OFF", liveChoices(backup).getJSONObject("recording_optimization").getString("v"))
        assertTrue(preferences.canRestoreBackup(backup))
        preferences.updatePlaylists { listOf(com.nuvio.tv.livetv.model.PlaylistSource("fixture", "Fixture", "https://fixture.invalid/list.m3u")) }
        preferences.updateSettings { it.copy(recordingOptimization = "HEVC") }
        preferences.importFromBackup(backup)
        assertEquals("OFF", preferences.currentSettings().recordingOptimization)
        assertEquals("fixture", preferences.currentPlaylists().single().id)
    }

    @Test fun `stale cloud HEVC and Off cannot change local or profile compression choices`() = runTest {
        for (local in listOf("OFF", "HEVC")) {
            preferences.importFromBackup(JSONObject().put("recording_optimization", choice(local))
                .put("recording_optimization_p2", choice(local)))
            for (remote in listOf("HEVC", "OFF")) {
                val payload = JSONObject()
                names.forEach { payload.put(it, choice(remote)) }
                payload.put(DeviceSettingsBackup.KEY, DeviceSettingsBackup.encode(
                    JSONObject().put("recording_optimization", choice(remote)), JSONObject()))
                preferences.importFromSync(payload)
                assertEquals(local, preferences.currentSettings().recordingOptimization)
                assertEquals(local, liveChoices(preferences.exportForBackup()).getJSONObject("recording_optimization_p2").getString("v"))
                val portable = preferences.exportForSync()
                names.forEach { assertFalse(portable.has(it)) }
            }
        }
    }

    @Test fun `sparse unrelated and older backup imports preserve the local compression choice`() = runTest {
        preferences.updateSettings { it.copy(recordingOptimization = "HEVC") }
        preferences.importFromSync(JSONObject())
        assertEquals("HEVC", preferences.currentSettings().recordingOptimization)
        preferences.importFromSync(JSONObject().put("recording_keep_days", JSONObject().put("t", "i").put("v", 7)))
        assertEquals(7, preferences.currentSettings().recordingKeepDays)
        assertEquals("HEVC", preferences.currentSettings().recordingOptimization)
        preferences.importFromBackup(JSONObject())
        assertEquals("HEVC", preferences.currentSettings().recordingOptimization)
    }

    @Test fun `legacy top level explicit backups restore both modes and profile choices`() = runTest {
        for (mode in listOf("HEVC", "OFF")) {
            val legacy = JSONObject().put("recording_optimization", choice(mode))
                .put("recording_optimization_p2", choice(mode))
            assertTrue(preferences.canRestoreBackup(legacy))
            preferences.importFromBackup(legacy)
            assertEquals(mode, preferences.currentSettings().recordingOptimization)
            assertEquals(mode, liveChoices(preferences.exportForBackup()).getJSONObject("recording_optimization_p2").getString("v"))
        }
    }

    @Test fun `new device backup wins over conflicting legacy top level choice`() = runTest {
        val backup = preferences.exportForBackup().put("recording_optimization", choice("HEVC"))
        preferences.updateSettings { it.copy(recordingOptimization = "HEVC") }
        preferences.importFromBackup(backup)
        assertEquals("OFF", preferences.currentSettings().recordingOptimization)
    }

    @Test fun `invalid legacy compression backup is rejected before changing preferences`() = runTest {
        preferences.updateSettings { it.copy(recordingOptimization = "HEVC", recordingKeepDays = 3) }
        val invalid = JSONObject().put("recording_optimization", choice("future-mode"))
            .put("recording_keep_days", JSONObject().put("t", "i").put("v", 7))
        assertTrue(runCatching { preferences.importFromBackup(invalid) }.isFailure)
        assertEquals("HEVC", preferences.currentSettings().recordingOptimization)
        assertEquals(3, preferences.currentSettings().recordingKeepDays)
    }

    @Test fun `selective sync cannot put compression in Behavior Look or settings only uploads`() {
        fun parts(behavior: Boolean, look: Boolean): SyncParts = SyncParts(mockk<SharedPreferences> {
            every { getBoolean(any(), any()) } answers {
                when (firstArg<String>()) {
                    "sync_part_BEHAVIOR" -> behavior
                    "sync_part_LOOK" -> look
                    "sync_part_behavior_seen", "sync_part_home_rows_seen" -> true
                    else -> secondArg<Boolean>()
                }
            }
        })
        val saved = JSONObject()
        val local = JSONObject()
        names.forEach { saved.put(it, choice("HEVC")); local.put(it, choice("OFF")) }
        for ((behavior, look) in listOf(true to true, true to false, false to true, false to false)) {
            val parts = parts(behavior, look)
            names.forEach { key ->
                assertNull(SyncParts.partOf(key))
                assertFalse(parts.strip(saved).has(key))
                assertFalse(parts.keep(saved, local).has(key))
                assertFalse(parts.freshen(local, saved).has(key))
            }
        }
        assertEquals(0, CloudPreferencePatch.onlyChoices(saved).length())
        assertFalse(CloudPreferencePatch.hasChoices(saved))
        assertEquals(0, CloudPreferencePatch.overlay(local, saved).length())
    }
}
