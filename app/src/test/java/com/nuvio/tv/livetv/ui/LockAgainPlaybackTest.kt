package com.nuvio.tv.livetv.ui

import com.nuvio.tv.applicationWithTexts
import com.nuvio.tv.livetv.data.LiveTvPreferences
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.livetv.parental.ParentalControls
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Locking a group that was opened with the PIN closes it again, so its channel stops. */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [28])
class LockAgainPlaybackTest {
    @After fun lockAgain() = ParentalControls.relockAll()

    @Test fun `locking a group already opened with the PIN stops its channel`() = runBlocking {
        val settings = LiveTvSettings(parentalPin = "1234")
        val prefs = LiveTvPreferences(applicationWithTexts(),
            mockk(relaxed = true) { every { activeProfileId } returns MutableStateFlow(1) },
            mockk(relaxed = true), mockk(relaxed = true), mockk(relaxed = true),
            mockk(relaxed = true) { every { changes } returns flowOf(Unit) }, mockk(relaxed = true))
        val playing = LiveChannel("one", "source", "Source", "Channel", null, null, null,
            "opened-again", "opened-again", 1, "http://example.invalid/one")
        ParentalControls.unlock("opened-again", "1234", settings)

        // As the guide does it: save the lock, then ask whether what's playing has to stop.
        prefs.setGroupLocked("opened-again", true)

        assertTrue(lockStopsPlaying(playing, "opened-again", settings))
    }
}
