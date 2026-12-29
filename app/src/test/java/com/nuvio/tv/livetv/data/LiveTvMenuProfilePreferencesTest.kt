package com.nuvio.tv.livetv.data

import android.content.Context
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.domain.model.UserProfile
import com.nuvio.tv.livetv.sports.SportsSettings
import com.nuvio.vpn.android.VpnBackup
import io.mockk.Runs
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** Menu & Features choices are kept per profile: one profile's menu never changes another's. */
class LiveTvMenuProfilePreferencesTest {
    private lateinit var tempDir: File
    private lateinit var preferences: LiveTvPreferences
    private lateinit var activeProfile: MutableStateFlow<Int>

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("live_tv_menu_profile_prefs_test").toFile()
        val context = mockk<Context>(relaxed = true) {
            every { applicationContext } returns this
            every { filesDir } returns tempDir
        }
        activeProfile = MutableStateFlow(1)
        val profileManager = mockk<ProfileManager> {
            every { activeProfileId } returns this@LiveTvMenuProfilePreferencesTest.activeProfile
            every { profiles } returns MutableStateFlow(
                listOf(
                    UserProfile(1, "Primary", "#1E88E5"),
                    UserProfile(2, "Second", "#43A047"),
                    UserProfile(3, "Third", "#FB8C00")
                )
            )
        }
        preferences = LiveTvPreferences(context, profileManager, mockk(relaxed = true), mockk(relaxed = true),
            mockk(relaxed = true), mockk(relaxed = true) { every { changes } returns kotlinx.coroutines.flow.flowOf(Unit) }, sharingNative = io.mockk.mockk(relaxed = true))
        mockkStatic(VpnBackup::class)
        every { VpnBackup.prepareExport(any<Context>(), null) } returns "{\"version\":1,\"profiles\":[]}"
        every { VpnBackup.restoreSetup(any<Context>(), any<String>()) } just Runs
    }

    @Test
    fun sportsOnlySyncAndHistory() = runTest {
        val source = com.nuvio.tv.livetv.model.PlaylistSource("evt", "Events", "https://example.invalid/events", sportsOnly = true)
        preferences.updatePlaylists { listOf(source) }
        assertTrue(preferences.currentPlaylists().single().sportsOnly)
        preferences.recordWatched("main|abc|ABC")
        preferences.recordWatched("evt|espn|ESPN")
        assertEquals("main|abc|ABC", preferences.userState.first().lastChannelKey)
        val saved = preferences.exportForSync()
        assertTrue(org.json.JSONArray(saved.getJSONObject("playlists").getString("v")).getJSONObject(0).getBoolean("sportsOnly"))
        preferences.updatePlaylists { listOf(source.copy(sportsOnly = false)) }
        assertFalse(preferences.currentPlaylists().single().sportsOnly)
        preferences.importFromSync(saved)
        assertTrue(preferences.currentPlaylists().single().sportsOnly)
    }

    @Test
    fun `a backup does not become the channel to go back to`() = runTest {
        preferences.recordWatched("main|x|X")
        preferences.recordWatched("main|a|A")
        // A won't play and its backup B takes over, then B's own backup C.
        preferences.recordWatched("main|b|B", backupOf = "main|a|A")
        preferences.recordWatched("main|c|C", backupOf = "main|b|B")
        var state = preferences.userState.first()
        assertEquals("main|c|C", state.lastChannelKey)
        assertEquals("main|x|X", state.previousChannelKey)
        // A channel picked by hand is a change of channel as before.
        preferences.recordWatched("main|d|D")
        state = preferences.userState.first()
        assertEquals("main|d|D", state.lastChannelKey)
        assertEquals("main|c|C", state.previousChannelKey)
    }

    @After
    fun tearDown() {
        unmockkStatic(VpnBackup::class)
        tempDir.deleteRecursively()
    }

    @Test
    fun `new profiles do not inherit opt in media pages but deliberate copies carry them`() = runTest {
        val defaults = preferences.currentSettings()
        assertFalse(defaults.musicEnabled)
        assertFalse(defaults.videosEnabled)
        assertTrue(defaults.musicWhileBrowsing)
        preferences.updateSettings { it.copy(musicEnabled = true, videosEnabled = true, musicWhileBrowsing = false) }
        activeProfile.value = 2
        assertFalse(preferences.currentSettings().videosEnabled)
        assertFalse(preferences.currentSettings().musicEnabled)
        preferences.updateSettings { it.copy(musicEnabled = true) }
        assertTrue(preferences.currentSettings().musicEnabled)
        assertFalse(preferences.currentSettings().videosEnabled)
        preferences.copyProfileChoices(sourceId = 1, targetId = 2)
        val copied = preferences.currentSettings()
        assertTrue(copied.videosEnabled)
        assertTrue(copied.musicEnabled)
        assertFalse(copied.musicWhileBrowsing)
        activeProfile.value = 3
        assertFalse(preferences.currentSettings().musicEnabled)
        assertFalse(preferences.currentSettings().videosEnabled)
    }

    @Test
    fun `menu choices made on one profile do not change another profile`() = runTest {
        preferences.updateSettings {
            it.copy(showInSidebar = false, sideMenuOrder = "HOME,SPORTS", openOn = "SPORTS", onDemandEnabled = false)
        }

        activeProfile.value = 2
        // A profile that hasn't chosen yet starts from the first profile's menu.
        val inherited = preferences.currentSettings()
        assertFalse(inherited.showInSidebar)
        assertEquals("HOME,SPORTS", inherited.sideMenuOrder)
        assertEquals("SPORTS", inherited.openOn)
        assertFalse(inherited.onDemandEnabled)

        preferences.updateSettings {
            it.copy(showInSidebar = true, sideMenuOrder = "HOME,LIVE_TV", openOn = "HOME", onDemandEnabled = true)
        }
        val second = preferences.currentSettings()
        assertTrue(second.showInSidebar)
        assertEquals("HOME,LIVE_TV", second.sideMenuOrder)
        assertEquals("HOME", second.openOn)
        assertTrue(second.onDemandEnabled)

        activeProfile.value = 1
        val first = preferences.currentSettings()
        assertFalse(first.showInSidebar)
        assertEquals("HOME,SPORTS", first.sideMenuOrder)
        assertEquals("SPORTS", first.openOn)
        assertFalse(first.onDemandEnabled)
    }

    @Test
    fun `saving a shared setting on one profile leaves every profile's menu alone`() = runTest {
        preferences.updateSettings { it.copy(showInSidebar = false, sideMenuOrder = "HOME,SPORTS") }

        activeProfile.value = 2
        preferences.updateSettings { it.copy(showChannelNumbers = false) }

        // The shared setting changed for everyone; the menus did not move.
        assertFalse(preferences.currentSettings().showChannelNumbers)
        assertFalse(preferences.currentSettings().showInSidebar)
        assertEquals("HOME,SPORTS", preferences.currentSettings().sideMenuOrder)

        activeProfile.value = 1
        assertFalse(preferences.currentSettings().showChannelNumbers)
        assertFalse(preferences.currentSettings().showInSidebar)
        assertEquals("HOME,SPORTS", preferences.currentSettings().sideMenuOrder)
    }

    @Test
    fun `copying settings carries the whole menu setup`() = runTest {
        preferences.updateSettings {
            it.copy(
                showInSidebar = false, onDemandEnabled = false, recordingsInSidebar = false,
                sideMenuOrder = "HOME,SPORTS", openOn = "SPORTS", sideMenuHidden = "SEARCH",
                calendarInMenu = true, sideMenuLine = false, sideMenuFit = false
            )
        }
        preferences.setSportsShowInSidebar(false)

        preferences.copyProfileChoices(sourceId = 1, targetId = 2)

        activeProfile.value = 2
        val copied = preferences.currentSettings()
        assertFalse(copied.showInSidebar)
        assertFalse(copied.onDemandEnabled)
        assertFalse(copied.recordingsInSidebar)
        assertEquals("HOME,SPORTS", copied.sideMenuOrder)
        assertEquals("SPORTS", copied.openOn)
        assertEquals("SEARCH", copied.sideMenuHidden)
        assertTrue(copied.calendarInMenu)
        assertFalse(copied.sideMenuLine)
        assertFalse(copied.sideMenuFit)
        assertFalse(preferences.sportsShowInSidebarNow())

        // The copy is the second profile's own from then on.
        preferences.updateSettings { it.copy(showInSidebar = true) }
        activeProfile.value = 1
        assertFalse(preferences.currentSettings().showInSidebar)
    }

    @Test
    fun `sports on off is per profile and the shared settings keep the first profile's choice`() = runTest {
        assertTrue(preferences.sportsShowInSidebarNow())

        activeProfile.value = 2
        preferences.setSportsShowInSidebar(false)
        assertFalse(preferences.sportsShowInSidebarNow())

        // The shared Sports settings still say what the first profile chose.
        assertTrue(SportsSettings.fromJson(preferences.sportsSettingsJson.first()).showInSidebar)

        activeProfile.value = 1
        assertTrue(preferences.sportsShowInSidebarNow())

        preferences.setSportsShowInSidebar(false)
        assertFalse(preferences.sportsShowInSidebarNow())
        assertFalse(SportsSettings.fromJson(preferences.sportsSettingsJson.first()).showInSidebar)

        activeProfile.value = 2
        assertFalse(preferences.sportsShowInSidebarNow())
        preferences.setSportsShowInSidebar(true)
        assertTrue(preferences.sportsShowInSidebarNow())
        // Turning Sports back on for the second profile doesn't touch the first profile's choice.
        assertFalse(SportsSettings.fromJson(preferences.sportsSettingsJson.first()).showInSidebar)
    }

    @Test
    fun `editing sports settings on another profile does not move the first profile's on off`() = runTest {
        activeProfile.value = 2
        preferences.editSportsSettings { SportsSettings.fromJson(it).copy(showInSidebar = false, hideScores = true).toJson() }

        assertFalse(preferences.sportsShowInSidebarNow())
        val shared = SportsSettings.fromJson(preferences.sportsSettingsJson.first())
        assertTrue(shared.showInSidebar)
        assertTrue(shared.hideScores)

        activeProfile.value = 1
        assertTrue(preferences.sportsShowInSidebarNow())
    }

    @Test
    fun `toggling sports through sports settings works when the profile's own choice differs from the first profile's`() = runTest {
        // First profile: Sports on, so the shared settings say on.
        preferences.setSportsShowInSidebar(true)

        // Second profile: Sports off (its own choice differs from the shared settings).
        activeProfile.value = 2
        preferences.setSportsShowInSidebar(false)
        assertFalse(preferences.sportsShowInSidebarNow())

        // Toggle on the way SportsRepository.updateSettings does: start from what this
        // profile sees (its own on/off overlaid), then flip the on/off.
        val flagBeforeOn = preferences.sportsShowInSidebarNow()
        preferences.editSportsSettings { raw ->
            SportsSettings.fromJson(raw).copy(showInSidebar = flagBeforeOn).copy(showInSidebar = true).toJson()
        }
        assertTrue(preferences.sportsShowInSidebarNow())
        // The shared settings still keep the first profile's choice.
        assertTrue(SportsSettings.fromJson(preferences.sportsSettingsJson.first()).showInSidebar)
        activeProfile.value = 1
        assertTrue(preferences.sportsShowInSidebarNow())

        // The other way round: shared settings say off, second profile's own choice is on.
        preferences.setSportsShowInSidebar(false)
        activeProfile.value = 2
        preferences.setSportsShowInSidebar(true)
        assertTrue(preferences.sportsShowInSidebarNow())

        val flagBeforeOff = preferences.sportsShowInSidebarNow()
        preferences.editSportsSettings { raw ->
            SportsSettings.fromJson(raw).copy(showInSidebar = flagBeforeOff).copy(showInSidebar = false).toJson()
        }
        assertFalse(preferences.sportsShowInSidebarNow())
        assertFalse(SportsSettings.fromJson(preferences.sportsSettingsJson.first()).showInSidebar)
        activeProfile.value = 1
        assertFalse(preferences.sportsShowInSidebarNow())
    }

    @Test
    fun `matched profiles share one menu until they stop matching`() = runTest {
        preferences.updateSettings { it.copy(showInSidebar = false, sideMenuOrder = "HOME,SPORTS") }
        preferences.matchProfiles(sourceId = 1, targetId = 2)

        activeProfile.value = 2
        assertFalse(preferences.currentSettings().showInSidebar)
        assertEquals("HOME,SPORTS", preferences.currentSettings().sideMenuOrder)

        // Changing the menu while matched changes it for the whole group.
        preferences.updateSettings { it.copy(showInSidebar = true) }
        activeProfile.value = 1
        assertTrue(preferences.currentSettings().showInSidebar)

        // Stopping matching keeps a copy, then each profile goes its own way.
        preferences.stopMatching(2, keepCopy = true)
        activeProfile.value = 2
        assertTrue(preferences.currentSettings().showInSidebar)
        preferences.updateSettings { it.copy(showInSidebar = false) }
        activeProfile.value = 1
        assertTrue(preferences.currentSettings().showInSidebar)
    }
}
