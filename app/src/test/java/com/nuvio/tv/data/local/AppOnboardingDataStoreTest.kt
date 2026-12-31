package com.nuvio.tv.data.local

import android.content.Context
import com.nuvio.tv.livetv.model.PlaylistSource
import com.nuvio.tv.ui.screens.setup.addedAddons
import com.nuvio.tv.ui.screens.setup.neverLoaded
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class AppOnboardingDataStoreTest {

    // One test: the store is one per process.
    @Test fun `the playlist step follows the first sign-in step, once`() = runBlocking {
        val store = AppOnboardingDataStore(RuntimeEnvironment.getApplication() as Context)
        assertEquals(AppOnboardingState(hasSeenAuthQr = false, playlistSetupPending = false), store.state.first())

        store.setHasSeenAuthQrOnFirstLaunch(true)
        assertEquals(AppOnboardingState(hasSeenAuthQr = true, playlistSetupPending = true), store.state.first())
        assertTrue(store.state.first().needsPlaylistSetup)

        store.setPlaylistSetupDone()
        assertFalse(store.state.first().needsPlaylistSetup)

        // A TV that was set up before, this one included, doesn't get the step (again).
        store.setHasSeenAuthQrOnFirstLaunch(true)
        assertFalse(store.state.first().needsPlaylistSetup)
    }

    @Test fun `no gap between the two steps while the marks are being saved`() {
        assertTrue(AppOnboardingState(hasSeenAuthQr = false, playlistSetupPending = false).needsPlaylistSetup)
        assertFalse(AppOnboardingState(hasSeenAuthQr = true, playlistSetupPending = false).needsPlaylistSetup)
    }

    @Test fun `the add-ons every install starts with don't count as a setup`() {
        val starters = listOf("https://v3-cinemeta.strem.io", "https://opensubtitles-v3.strem.io/manifest.json")
        assertEquals(emptyList<String>(), addedAddons(starters))
        assertEquals(listOf("https://example.com/addon"), addedAddons(starters + "https://example.com/addon"))
    }

    @Test fun `only a playlist that never came in counts as failed`() {
        val playlist = PlaylistSource(id = "1", name = "Mine", url = "http://example.com/list.m3u")
        assertFalse(playlist.neverLoaded)
        assertTrue(playlist.copy(lastError = "HTTP 404").neverLoaded)
        assertFalse(playlist.copy(lastError = "HTTP 404", lastUpdatedMs = 1L).neverLoaded)
    }
}
