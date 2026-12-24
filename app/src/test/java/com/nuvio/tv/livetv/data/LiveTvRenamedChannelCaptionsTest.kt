package com.nuvio.tv.livetv.data

import android.content.Context
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.domain.model.UserProfile
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** A channel the provider renames keeps the caption choice made on it. */
class LiveTvRenamedChannelCaptionsTest {
    private lateinit var tempDir: File
    private lateinit var preferences: LiveTvPreferences

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("live_tv_renamed_captions_test").toFile()
        val context = mockk<Context>(relaxed = true) {
            every { applicationContext } returns this
            every { filesDir } returns tempDir
        }
        val profileManager = mockk<ProfileManager> {
            every { activeProfileId } returns MutableStateFlow(1)
            every { profiles } returns MutableStateFlow(listOf(UserProfile(1, "Primary", "#1E88E5")))
        }
        preferences = LiveTvPreferences(context, profileManager, mockk(relaxed = true), mockk(relaxed = true),
            mockk(relaxed = true), mockk(relaxed = true) { every { changes } returns flowOf(Unit) }, sharingNative = mockk(relaxed = true))
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    @Test
    fun `renaming a channel moves its caption choice`() = runTest {
        preferences.setChannelCaptions("main|abc|ABC", "en")
        assertTrue("main|abc|ABC" in preferences.channelKeysInUse())

        preferences.moveChannelKeys(mapOf("main|abc|ABC" to "main|abc|ABC HD"))

        assertEquals(mapOf("main|abc|ABC HD" to "en"), preferences.userState.first().channelCaptions)
    }

    @Test
    fun `renaming a channel keeps the group Recently watched opens it in`() = runTest {
        preferences.recordWatched("main|abc|ABC")
        preferences.setRecentGroup("main|abc|ABC", "News")

        preferences.moveChannelKeys(mapOf("main|abc|ABC" to "main|abc|ABC HD"))

        assertEquals(mapOf("main|abc|ABC HD" to "News"), preferences.userState.first().recentGroups)
    }
}
