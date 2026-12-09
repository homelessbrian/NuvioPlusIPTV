package com.nuvio.tv.livetv.record

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class NetworkFolderLocationsTest {
    @Test
    fun existingFolderRemainsHome() {
        val source = """{"host":"home.test","share":"TV","path":"Recordings"}"""
        val folder = requireNotNull(NetworkFolderStore.fromJson(source))

        assertEquals(folder.host, folder.activeHost)
        assertEquals(folder.label, folder.activeLabel)
        assertFalse(folder.awaySelected)
    }

    @Test
    fun awayRoundTripKeepsRecordingIdentityAndSharedCredentials() {
        val home = NetworkFolderConfig("home.test", "TV", "Recordings", "viewer", "fixture", awayHost = "away.test:445")
        val away = home.copy(useAway = true)
        val stored = requireNotNull(NetworkFolderStore.fromJson(NetworkFolderStore.toJson(away)))

        assertEquals(away, stored)
        assertEquals("away.test:445", stored.activeHost)
        assertEquals(home.label, stored.label)
        assertEquals(home.activeLabel, stored.copy(useAway = false).activeLabel)

        val seed = requireNotNull(NetworkFolderStore.fromJson(NetworkFolderStore.toJson(away, includeLocations = false)))
        assertEquals(home.copy(awayHost = ""), seed)
    }

    @Test
    fun awayAddressIsOptionalAndAcceptsOnlyAHost() {
        assertTrue(NetworkFolderConfig.isValidAwayHost(""))
        assertTrue(NetworkFolderConfig.isValidAwayHost("[fd00::12]:445"))
        assertFalse(NetworkFolderConfig.isValidAwayHost("away.test/TV"))
        assertEquals("home.test", NetworkFolderConfig("home.test", "TV", useAway = true).activeHost)
    }
}
