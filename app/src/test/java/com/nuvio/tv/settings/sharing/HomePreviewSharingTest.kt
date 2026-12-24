package com.nuvio.tv.settings.sharing

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class HomePreviewSharingTest {
    @Test fun homePreviewSettingsCanBeSharedAndCopied() {
        val types = mapOf(
            "keep_live_on_home" to "b",
            "preview_home_channels" to "b",
            "mute_home_preview" to "b",
            "home_preview_minutes" to "i",
        )
        for ((key, type) in types) {
            val field = assertNotNull(SharingCatalog.byId["live/$key"], key)
            assertEquals(type, field.valueType, key)
            assertEquals(SharingCategory.HOME, field.category, key)
            assertTrue(field.canCopy && field.canBridge && field.defaultSync && SharingOrder.shown(field), key)
        }
    }
}
