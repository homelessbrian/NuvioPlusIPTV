package com.nuvio.tv.livetv.data

import android.content.Context
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.domain.model.UserProfile
import com.nuvio.tv.livetv.profile.LiveTvProfileCleanup
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.file.Files
import javax.inject.Provider

class LiveTvRemovedProfileTest {
    @Test
    fun `a removed profile's Live TV data is not left for the next profile with its number`() = runBlocking<Unit> {
        val tempDir = Files.createTempDirectory("live_tv_removed_profile_test").toFile()
        val context = mockk<Context>(relaxed = true) {
            every { applicationContext } returns this
            every { filesDir } returns tempDir
        }
        val activeProfile = MutableStateFlow(2)
        val profileManager = mockk<ProfileManager> {
            every { activeProfileId } returns activeProfile
            every { profiles } returns MutableStateFlow(
                listOf(UserProfile(1, "Primary", "#1E88E5"), UserProfile(2, "Second", "#43A047"))
            )
        }
        val preferences = LiveTvPreferences(context, profileManager, mockk(relaxed = true), mockk(relaxed = true),
            mockk(relaxed = true), mockk(relaxed = true) { every { changes } returns kotlinx.coroutines.flow.flowOf(Unit) },
            sharingNative = mockk(relaxed = true))
        preferences.toggleFavorite("main|abc|ABC")
        assertEquals(listOf("main|abc|ABC"), preferences.userState.first().favorites)

        activeProfile.value = 1
        LiveTvProfileCleanup(Provider { preferences }).removeProfile(2)
        activeProfile.value = 2

        assertEquals(emptyList<String>(), preferences.userState.first().favorites)
        tempDir.deleteRecursively()
    }
}
