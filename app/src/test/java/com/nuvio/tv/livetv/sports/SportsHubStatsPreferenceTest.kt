package com.nuvio.tv.livetv.sports

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34])
class SportsHubStatsPreferenceTest {
    @Test fun olderProfilesKeepAllSportsDetails() {
        assertTrue(SportsSettings.fromJson("""{"videoWindow":false}""").showStatsAndTables)
    }

    @Test fun lighterHubKeepsScoreAndChannelPreferencesThroughRestore() {
        val settings = SportsSettings(showStatsAndTables = false, hideScores = false, onlyOnMyChannels = true)
        assertEquals(settings, SportsSettings.fromJson(settings.toJson()))
    }
}
