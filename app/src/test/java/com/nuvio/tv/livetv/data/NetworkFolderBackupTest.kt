package com.nuvio.tv.livetv.data

import android.content.Context
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.livetv.record.NetworkFolderConfig
import com.nuvio.tv.livetv.record.NetworkFolderStore
import com.nuvio.tv.livetv.sync.DeviceSettingsBackup
import com.nuvio.tv.livetv.sync.LiveTvBackupFile
import com.nuvio.tv.livetv.sync.PlaybackSettingsBackup
import com.nuvio.tv.settings.sharing.SharingPolicy
import com.nuvio.vpn.android.VpnBackup
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkObject
import io.mockk.unmockkStatic
import io.mockk.verify
import java.nio.file.Files
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34])
class NetworkFolderBackupTest {
    @Test fun explicitBackupRestoresTheSavedFolderAndLeavesAutomaticSyncOnHome() = runTest {
        val dir = Files.createTempDirectory("network-folder-backup").toFile()
        val context = mockk<Context>(relaxed = true) {
            every { applicationContext } returns this
            every { filesDir } returns dir
        }
        val profileManager = mockk<ProfileManager> {
            every { activeProfileId } returns MutableStateFlow(1)
            every { profiles } returns MutableStateFlow(emptyList())
        }
        val playback = mockk<PlaybackSettingsBackup>(relaxed = true) {
            every { exportDeviceSettings() } answers { JSONObject() }
        }
        val prefs = LiveTvPreferences(
            context, profileManager, mockk(relaxed = true), playback,
            sharedSettings = mockk(relaxed = true), preferenceSettings = mockk(relaxed = true),
            sharingNative = mockk(relaxed = true),
        )
        val folder = NetworkFolderConfig("home.test", "media", "TV", "viewer", "fixture",
            awayHost = "away.test:445", useAway = true)
        mockkObject(NetworkFolderStore, SharingPolicy)
        mockkStatic(VpnBackup::class)
        try {
            coEvery { SharingPolicy.save(any(), any()) } just Runs
            every { VpnBackup.prepareExport(any<Context>(), null) } returns """{"version":1,"profiles":[]}"""
            every { VpnBackup.restoreSetup(any<Context>(), any<String>()) } just Runs
            every { NetworkFolderStore.config(context) } returns folder
            every { NetworkFolderStore.restoreFromBackup(context, any()) } returns true
            val seed = NetworkFolderStore.toJson(folder, includeLocations = false)
            prefs.setNetworkFolderJson(seed)
            val portable = prefs.exportForSync()
            assertFalse(portable.toString().contains("away.test"))

            val bytes = LiveTvBackupFile.encode(prefs.exportForBackup())
            val saved = requireNotNull(LiveTvBackupFile.decode(bytes)).data
            assertEquals(folder, DeviceSettingsBackup.networkFolder(DeviceSettingsBackup.decode(saved)))
            val legacy = prefs.exportForBackup(includeNetworkFolder = false)
            assertNull(DeviceSettingsBackup.networkFolder(DeviceSettingsBackup.decode(legacy)))

            prefs.importFromSync(saved)
            prefs.importFromBackup(legacy)
            verify(exactly = 0) { NetworkFolderStore.restoreFromBackup(any(), any()) }
            prefs.importFromBackup(saved)
            verify(exactly = 1) { NetworkFolderStore.restoreFromBackup(context, folder) }
            assertEquals(seed, prefs.networkFolderJson.first())
        } finally {
            unmockkStatic(VpnBackup::class)
            unmockkObject(NetworkFolderStore, SharingPolicy)
            dir.deleteRecursively()
        }
    }
}

