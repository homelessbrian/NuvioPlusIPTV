package com.nuvio.tv.data.local

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.data.remote.dto.trakt.TraktTokenResponseDto
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** What a sync or a token refresh writes goes to the profile it was started for. */
class SyncProfileTargetTest {
    private class MemoryStore : DataStore<Preferences> {
        private val state = MutableStateFlow(emptyPreferences())
        override val data = state
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            transform(state.value).also { state.value = it }
    }

    private val stores = HashMap<Pair<Int, String>, MemoryStore>()
    private val activeProfileId = MutableStateFlow(1)
    private val factory = mockk<ProfileDataStoreFactory> {
        every { get(any(), any()) } answers { stores.getOrPut(firstArg<Int>() to secondArg<String>()) { MemoryStore() } }
    }
    private val profileManager = mockk<ProfileManager> {
        every { this@mockk.activeProfileId } returns this@SyncProfileTargetTest.activeProfileId
        every { profiles } returns MutableStateFlow(emptyList())
        every { activeProfile } returns null
    }

    @Test
    fun `an add-on list pulled for one profile stays with it after a switch`() = runBlocking {
        val addons = AddonPreferences(factory, profileManager)
        val target = addons.syncTarget()
        activeProfileId.value = 2
        val secondBefore = addons.installedAddonUrls(2).first()

        addons.setUserSetNames(mapOf("https://one.example" to "One"), target)
        addons.setAddonOrder(listOf("https://one.example"), target)
        addons.setAddonEnabledStates(mapOf("https://one.example" to false), target)

        assertEquals(listOf("https://one.example"), addons.installedAddonUrls(1).first())
        assertEquals(mapOf("https://one.example" to "One"), addons.userSetNames(1).first())
        assertEquals(mapOf("https://one.example" to false), addons.addonEnabledStates(1).first())
        assertEquals(secondBefore, addons.installedAddonUrls(2).first())
        assertEquals(emptyMap<String, String>(), addons.userSetNames(2).first())
        assertEquals(emptyMap<String, Boolean>(), addons.addonEnabledStates(2).first())
    }

    @Test
    fun `a refreshed Trakt sign-in is saved to the profile it was read from`() = runBlocking {
        val trakt = TraktAuthDataStore(factory, profileManager)
        trakt.saveToken(token("first"))
        val read = trakt.getCurrentState()
        activeProfileId.value = 2

        trakt.saveToken(token("renewed"), read.profileId)

        assertEquals("renewed", trakt.getCurrentState(1).accessToken)
        assertNull(trakt.getCurrentState(2).accessToken)

        trakt.saveToken(token("second"))
        trakt.clearAuth(read.profileId)

        assertNull(trakt.getCurrentState(1).accessToken)
        assertEquals("second", trakt.getCurrentState(2).accessToken)
    }

    private fun token(access: String) = TraktTokenResponseDto(
        accessToken = access, tokenType = "bearer", expiresIn = 3600, refreshToken = "$access-refresh",
        scope = "public", createdAt = 1L
    )
}
