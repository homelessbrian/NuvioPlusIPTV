package com.nuvio.tv.livetv.data

import android.content.Context
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.domain.model.UserProfile
import com.nuvio.tv.livetv.model.EpgSource
import com.nuvio.tv.livetv.model.PlaylistSource
import io.mockk.every
import io.mockk.mockk
import java.nio.file.Files
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveTvGuideSourceEditsTest {
    @Test
    fun `a guide edit waits for a source change already under way`() = runBlocking<Unit> {
        val tempDir = Files.createTempDirectory("live_tv_guide_source_edits_test").toFile()
        val context = mockk<Context>(relaxed = true) {
            every { applicationContext } returns this
            every { filesDir } returns tempDir
        }
        val profileManager = mockk<ProfileManager> {
            every { activeProfileId } returns MutableStateFlow(1)
            every { profiles } returns MutableStateFlow(listOf(UserProfile(1, "Primary", "#1E88E5")))
        }
        val preferences = LiveTvPreferences(context, profileManager, mockk(relaxed = true), mockk(relaxed = true),
            mockk(relaxed = true), mockk(relaxed = true) { every { changes } returns kotlinx.coroutines.flow.flowOf(Unit) },
            sharingNative = mockk(relaxed = true))
        val playlist = PlaylistSource("login", "Login", "", sourceType = "xtream", xtreamServer = "https://example.invalid",
            xtreamUsername = "user", xtreamPassword = "fixture")
        preferences.updatePlaylists { listOf(playlist) }
        val order = java.util.Collections.synchronizedList(mutableListOf<String>())
        val started = CompletableDeferred<Unit>()
        val edit = async(Dispatchers.Default) {
            started.await()
            preferences.updateEpgSources { order += "guide edit"; it + EpgSource("guide", "Guide", "https://example.invalid/guide.xml") }
        }
        // Holds the lock a restore or sync holds while it replaces the lists.
        assertTrue(preferences.publishXtreamArchive(preferences.currentPlaylists().single()) {
            started.complete(Unit)
            Thread.sleep(500)
            order += "source change"
        })
        edit.await()
        assertEquals(listOf("source change", "guide edit"), order.toList())
        assertEquals(listOf("guide"), preferences.currentEpgSources().map { it.id })
        tempDir.deleteRecursively()
    }
}
