package com.nuvio.tv.livetv.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class BackupChannelNameTest {
    @Test fun qualityMatchDoesNotLeakBetweenFeeds() {
        val matchers = ChannelNameMatchers()
        val names = listOf("News 4K", "Weather", "Channel 1080i", "Music HD", "720p", "SD", "BBC", "Drama ᴴᴰ")
        repeat(3) {
            for (name in names) assertEquals(name, backupQuality(name), backupQuality(name, matchers))
        }
    }

    @Test
    fun `one worker can reuse matchers without changing provider name matching`() {
        val normalizer = backupNameNormalizer()
        val names = mapOf(
            "US: ESPN HD (Backup)" to "espn",
            "UK | ITV 1 1080p 50fps" to "itv1",
            "CA - TVA Sports [Québec] 5.1" to "tvasports",
            "NBC 12.0" to "nbc120",
            "BBC News 24" to "bbcnews24",
            "ESPN+" to "espn",
            "日本語 4K" to "日本語",
            "FHD" to ""
        )
        repeat(3) {
            for ((name, expected) in names) {
                assertEquals(name, expected, backupName(name))
                assertEquals(name, expected, normalizer(name))
            }
        }
    }
}
