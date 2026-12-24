package com.nuvio.tv.ui.screens.addon

import com.nuvio.tv.core.sync.homeCatalogKey
import com.nuvio.tv.domain.model.Addon
import com.nuvio.tv.domain.model.CatalogDescriptor
import com.nuvio.tv.domain.model.ContentType
import org.junit.Assert.assertEquals
import org.junit.Test

class AddonManagerHiddenCatalogsTest {

    private fun addon(id: String, enabled: Boolean) = Addon(
        id = id,
        name = id,
        version = "1.0.0",
        description = null,
        logo = null,
        baseUrl = "https://$id.example.com",
        catalogs = listOf(CatalogDescriptor(type = ContentType.MOVIE, rawType = "movie", id = "top", name = "Top")),
        types = listOf(ContentType.MOVIE),
        resources = emptyList(),
        enabled = enabled
    )

    @Test
    fun `hidden catalogs of a turned off add-on are kept`() {
        val off = homeCatalogKey("off", "movie", "top")
        val on = homeCatalogKey("on", "movie", "top")

        val kept = hiddenKeysOfTurnedOffAddons(
            addons = listOf(addon("off", enabled = false), addon("on", enabled = true)),
            hiddenKeys = setOf(off, on, "gone")
        )

        assertEquals(listOf(off), kept)
    }
}
