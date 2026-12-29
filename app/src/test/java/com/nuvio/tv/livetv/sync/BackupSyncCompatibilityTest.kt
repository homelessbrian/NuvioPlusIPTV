package com.nuvio.tv.livetv.sync

import android.content.Context
import android.content.ContextWrapper
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.domain.model.UserProfile
import com.nuvio.tv.livetv.data.LiveTvPreferences
import com.nuvio.tv.livetv.data.LiveTvRepository
import com.nuvio.tv.livetv.model.LiveTvLoadReport
import com.nuvio.tv.settings.sharing.SharingPolicy
import com.nuvio.vpn.android.VpnBackup
import io.mockk.Runs
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.verify
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class BackupSyncCompatibilityTest {
    private fun entry(value: String) = JSONObject().put("t", "str").put("v", value)

    @Test fun `combining two setups for the first time keeps every lock`() {
        val drive = LiveTvDriveSync(RuntimeEnvironment.getApplication(), mockk(), mockk())
        fun locks(vararg groups: String) = JSONObject().put("t", "s").put("v", org.json.JSONArray(groups.toList()))
        val local = JSONObject().put("locked_groups", locks("a")).put("parental_pin", entry("1111"))
            .put("lock_adult_content", JSONObject().put("t", "b").put("v", true))
        val remote = JSONObject().put("locked_groups", locks("b")).put("lock_adult_content", JSONObject().put("t", "b").put("v", false))
        for (localWins in listOf(true, false)) {
            val out = drive.merge(null, local, remote, localWins, emptySet())
            val groups = out.getJSONObject("locked_groups").getJSONArray("v")
            assertEquals(setOf("a", "b"), (0 until groups.length()).map { groups.getString(it) }.toSet())
            assertEquals("1111", out.getJSONObject("parental_pin").getString("v"))
            assertTrue(out.getJSONObject("lock_adult_content").getBoolean("v"))
        }
    }

    @Test fun `older playlist records retain a curated lineup without blocking an explicit clear`() {
        val drive = LiveTvDriveSync(RuntimeEnvironment.getApplication(), mockk(), mockk())
        val url = "https://lineup.example/playlist.m3u"
        fun setup(name: String, lineup: String?, user: String = "test"): JSONObject {
            val row = JSONObject().put("id", "account").put("name", name)
                .put("xtreamServer", "https://provider.example").put("xtreamUsername", user)
                .put("xtreamPassword", "fixture")
            lineup?.let { row.put("lineupM3uUrl", it) }
            return JSONObject().put("playlists", entry(org.json.JSONArray().put(row).toString()))
        }
        fun playlist(data: JSONObject): JSONObject =
            org.json.JSONArray(data.getJSONObject("playlists").getString("v")).getJSONObject(0)

        val configured = setup("Provider", url)
        val legacy = setup("Renamed", null)
        for (base in listOf(null, configured)) {
            val merged = playlist(drive.merge(base, configured, legacy, false, emptySet()))
            assertEquals("Renamed", merged.getString("name"))
            assertEquals(url, merged.getString("lineupM3uUrl"))
        }
        val cleared = playlist(drive.merge(configured, configured, setup("Provider", ""), false, emptySet()))
        assertEquals("", cleared.getString("lineupM3uUrl"))
        val changedLogin = playlist(drive.merge(null, configured, setup("Replacement", null, "new"), false, emptySet()))
        assertFalse(changedLogin.has("lineupM3uUrl"))
        assertEquals(SyncPart.LOGINS, SyncParts.partOf("playlists"))
    }

    @Test fun `TV reads existing Mobile backup envelopes without accepting unknown native file versions`() {
        val data = JSONObject().put("backup_source_order", entry("provider-b,provider-a"))
        val mobile = JSONObject().put("format", 1).put("savedAt", 42L).put("device", "Phone").put("data", data)
        val restored = LiveTvBackupFile.decode(mobile.toString().toByteArray())!!
        assertEquals(42L, restored.createdAt)
        assertEquals("provider-b,provider-a", restored.data.getJSONObject("backup_source_order").getString("v"))
        val future = JSONObject().put("format", "nuvio-plus-iptv-backup").put("version", 2).put("data", data)
        assertNull(LiveTvBackupFile.decode(future.toString().toByteArray()))
    }

    @Test fun `older clients cannot erase external settings during first or later reconciliation`() {
        val context: Context = RuntimeEnvironment.getApplication()
        val drive = LiveTvDriveSync(context, mockk(), mockk())
        val key = "usenet_sources_v1_p2"
        val current = JSONObject().put(key, entry("synthetic-configuration"))
        val older = JSONObject().put("guide_text", entry("large"))
        for (base in listOf(null, JSONObject(current.toString()))) {
            for (preferLocal in listOf(false, true)) {
                for ((local, remote) in listOf(current to older, older to current)) {
                    val merged = drive.merge(base, local, remote, preferLocal, emptySet())
                    assertEquals(current.getJSONObject(key).toString(), merged.getJSONObject(key).toString())
                }
            }
        }
        val reset = JSONObject().put(key, entry("{}"))
        assertEquals("{}", drive.merge(current, reset, current, false, emptySet()).getJSONObject(key).getString("v"))
    }

    @Test fun `concurrent seek choices merge one field at a time and upgraded devices adopt the saved choice`() {
        val context: Context = RuntimeEnvironment.getApplication()
        val drive = LiveTvDriveSync(context, mockk(), mockk())
        fun copy(enabled: Boolean, mb: Int) = JSONObject()
            .put("seek_thumbs_enabled", JSONObject().put("t", "b").put("v", enabled))
            .put("seek_thumbs_storage_mb", JSONObject().put("t", "i").put("v", mb))
        val base = copy(false, 50)
        val local = copy(true, 50)
        val remote = copy(false, 250)
        val merged = drive.merge(base, local, remote, false, emptySet())
        assertTrue(merged.getJSONObject("seek_thumbs_enabled").getBoolean("v"))
        assertEquals(250, merged.getJSONObject("seek_thumbs_storage_mb").getInt("v"))
        val upgraded = drive.merge(JSONObject(), local, remote, false, emptySet())
        assertFalse(upgraded.getJSONObject("seek_thumbs_enabled").getBoolean("v"))
        assertEquals(250, upgraded.getJSONObject("seek_thumbs_storage_mb").getInt("v"))
    }

    @Test fun `manual legacy playback choices cannot overwrite newer individually synced values`() {
        val legacy = JSONObject().put("seekThumbnails", JSONObject().put("enabled", false).put("storageMb", 100))
        val newer = JSONObject().put("seek_thumbs_enabled", JSONObject().put("t", "b").put("v", true))
        val remaining = TvSharedSettingsSync.legacyPlaybackChoices(legacy, newer).getJSONObject("seekThumbnails")
        assertFalse(remaining.has("enabled"))
        assertEquals(100, remaining.getInt("storageMb"))
    }

    @Test fun `turning logins off retains all Usenet profile settings without overwriting them`() {
        val context: Context = RuntimeEnvironment.getApplication()
        val store = context.getSharedPreferences("backup-sync-parts-test", Context.MODE_PRIVATE)
        store.edit().clear().commit()
        val parts = SyncParts(store)
        val key = "usenet_sources_v1_p2"
        assertEquals(SyncPart.LOGINS, SyncParts.partOf(key))
        assertEquals(SyncPart.BEHAVIOR, SyncParts.partOf(PlaybackSettingsBackup.ENABLED))
        parts.set(SyncPart.LOGINS, false)
        val saved = JSONObject().put(key, entry("saved"))
        assertFalse(parts.strip(saved).has(key))
        assertEquals("saved", parts.keep(JSONObject(), saved).getJSONObject(key).getString("v"))
    }

    @Test fun `automatic Drive backup retains but never interprets the explicit device snapshot`() {
        val saved = JSONObject().put(DeviceSettingsBackup.KEY, entry("device-options"))
        val automatic = JSONObject().put("favorites", entry("[]"))
        DeviceSettingsBackup.keepSaved(automatic, saved)
        assertEquals("device-options", automatic.getJSONObject(DeviceSettingsBackup.KEY).getString("v"))
        DeviceSettingsBackup.keepSaved(automatic, JSONObject())
        assertFalse(automatic.has(DeviceSettingsBackup.KEY))
    }

    @Test fun `first and later Drive merges never republish stale portable compression aliases`() {
        val drive = LiveTvDriveSync(RuntimeEnvironment.getApplication(), mockk(), mockk())
        val names = listOf("recording_optimization", "recording_optimization_p2",
            "tv_setting_v1_live_recording_optimization", "tv_setting_v1_live_recording_optimization_p2",
            "mobile_setting_v1_layout_recording_optimization", "mobile_setting_v1_layout_recording_optimization_p2")
        val stale = JSONObject().put("guide_text", entry("large"))
        names.forEach { stale.put(it, entry("HEVC")) }
        val local = JSONObject().put("guide_text", entry("small"))
        for (base in listOf(null, JSONObject(), JSONObject(stale.toString()))) {
            for (preferLocal in listOf(true, false)) {
                for ((left, right) in listOf(local to stale, stale to local)) {
                    val merged = drive.merge(base, left, right, preferLocal, emptySet())
                    names.forEach { assertFalse(merged.has(it)) }
                    assertTrue(merged.has("guide_text"))
                }
            }
        }
    }

    @Test fun `explicit compression only restore reports a change while automatic restore keeps local choice`() = runBlocking {
        val directory = Files.createTempDirectory("compression-drive-restore").toFile()
        val context = object : ContextWrapper(RuntimeEnvironment.getApplication()) {
            override fun getApplicationContext(): Context = this
            override fun getFilesDir(): File = directory
        }
        val profileManager = mockk<ProfileManager> {
            every { activeProfileId } returns MutableStateFlow(1)
            every { profiles } returns MutableStateFlow(listOf(UserProfile(1, "Primary", "#1E88E5")))
        }
        val playback = mockk<PlaybackSettingsBackup>(relaxed = true) {
            every { exportDeviceSettings() } answers { JSONObject() }
        }
        val preferences = LiveTvPreferences(context, profileManager, mockk(relaxed = true), playback,
            mockk(relaxed = true), mockk(relaxed = true), sharingNative = io.mockk.mockk(relaxed = true))
        val repository = mockk<LiveTvRepository>(relaxed = true)
        val drive = LiveTvDriveSync(context, preferences, repository)
        mockkStatic(VpnBackup::class)
        every { VpnBackup.prepareExport(any<Context>(), null) } returns "{\"version\":1,\"profiles\":[]}"
        every { VpnBackup.restoreSetup(any<Context>(), any<String>()) } just Runs
        // The mocked SharingNative does not install its normal settings writer.
        SharingPolicy.install(null) { true }
        try {
            // Keep portable choices stable so this restore changes compression alone.
            preferences.updateSettings { it }
            val backup = preferences.exportForBackup()
            preferences.updateSettings { it.copy(recordingOptimization = "HEVC") }
            drive.applyLocally(backup, includeDeviceSettings = true)
            assertEquals("OFF", preferences.currentSettings().recordingOptimization)
            verify(exactly = 1) { repository.reloadAfterSync(emptySet()) }
            assertTrue(LiveTvLoadReport.lines.value.last().contains("applied changes"))

            preferences.updateSettings { it.copy(recordingOptimization = "HEVC") }
            drive.applyLocally(backup)
            assertEquals("HEVC", preferences.currentSettings().recordingOptimization)
            verify(exactly = 1) { repository.reloadAfterSync(any()) }
            assertTrue(LiveTvLoadReport.lines.value.last().contains("nothing to reload"))
        } finally {
            unmockkStatic(VpnBackup::class)
            directory.deleteRecursively()
        }
    }
}
