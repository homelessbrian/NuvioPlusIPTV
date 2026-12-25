package com.nuvio.tv.livetv.ondemand

import com.nuvio.tv.core.profile.ProtectedProfilePreferences
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.unmockkConstructor
import io.mockk.verify
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class VodDownloadSignOutTest {
    @Before
    fun setUp() = mockkConstructor(ProtectedProfilePreferences::class)

    @After
    fun tearDown() = unmockkConstructor(ProtectedProfilePreferences::class)

    @Test
    fun `signing out keeps the downloads list`() {
        val row = SavedVod(VodDownload("one", "Movie", VodDownloadStatus.COMPLETE), "uid", null, null, null,
            VodDownloadFolder("folder", "Drive"))
        every { anyConstructed<ProtectedProfilePreferences>().read(0) } returns
            Json.encodeToString(DownloadLibrary.serializer(), DownloadLibrary(items = listOf(row)))
        every { anyConstructed<ProtectedProfilePreferences>().profileIds() } returns listOf(0)
        every { anyConstructed<ProtectedProfilePreferences>().clear() } returns Unit
        val store = VodDownloadStore(mockk(relaxed = true))
        store.read()

        store.clearAllProfiles()

        verify(exactly = 0) { anyConstructed<ProtectedProfilePreferences>().clear() }
        assertEquals(listOf("one"), store.read().items.map { it.view.id })
        assertEquals(listOf("one"), store.entries().value.map { it.id })
    }
}
