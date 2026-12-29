package com.nuvio.tv.livetv.data

import android.content.Context
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.domain.model.UserProfile
import com.nuvio.tv.livetv.model.Reminder
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.file.Files

class LiveTvEveryProfileRemindersTest {
    @Test
    fun `a reminder rings whichever profile is in use and is then done everywhere`() = runBlocking<Unit> {
        val tempDir = Files.createTempDirectory("live_tv_every_profile_reminders_test").toFile()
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
        preferences.addReminder(Reminder("main|a|A", "A", "Second's show", 2_000_000L))
        activeProfile.value = 1
        preferences.addReminder(Reminder("main|b|B", "B", "First's show", 3_000_000L))

        assertEquals(listOf("Second's show", "First's show"), preferences.allReminders().map { it.title })
        preferences.removeReminderEverywhere("main|a|A", 2_000_000L)
        assertEquals(listOf("First's show"), preferences.allReminders().map { it.title })
        activeProfile.value = 2
        assertEquals(emptyList<Reminder>(), preferences.userState.first().reminders)
        tempDir.deleteRecursively()
    }
}
