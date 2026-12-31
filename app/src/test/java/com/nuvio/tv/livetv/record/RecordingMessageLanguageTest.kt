package com.nuvio.tv.livetv.record

import android.content.Context
import com.nuvio.tv.LocaleCache
import com.nuvio.tv.R
import com.nuvio.tv.livetv.data.LiveTvPreferences
import com.nuvio.tv.livetv.data.LiveTvRepository
import com.nuvio.tv.livetv.model.EpgProgram
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.LiveTvSettings
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The app's own language choice reaches messages built outside a screen, on an English device. */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34])
class RecordingMessageLanguageTest {
    @get:Rule val files = TemporaryFolder()
    private var scope: CoroutineScope? = null
    private val before = LocaleCache.localeTag

    @After fun restore() {
        LocaleCache.localeTag = before
        scope?.cancel()
    }

    @Test fun `the message about a new recording is said in the app's language`() {
        // The application's context, as the scheduler gets it, keeps the device's language. Only a
        // context made for the app's own language reads the Arabic text. Unit tests have no IPTV
        // resources, so the two texts stand in for them.
        val arabic = mockk<Context>(relaxed = true) { every { getString(R.string.iptv_rec_schedule_saving) } returns "arabic" }
        val context = mockk<Context>(relaxed = true) {
            every { filesDir } returns files.root
            every { resources } returns RuntimeEnvironment.getApplication().resources
            every { getString(R.string.iptv_rec_schedule_saving) } returns "device language"
            every { createConfigurationContext(match { it.locales[0].language == "ar" }) } returns arabic
            every { getSystemService(Context.ALARM_SERVICE) } returns null
        }
        every { context.applicationContext } returns context
        val channel = LiveChannel(
            "news", "playlist", "Playlist", "News Channel", null, null, null,
            "news-group", "News", 1, "https://example.invalid/news.ts"
        )
        val repository = mockk<LiveTvRepository>()
        every { repository.channels } returns MutableStateFlow(listOf(channel))
        coEvery { repository.upcomingListings(any(), 7) } returns emptyList()
        coEvery { repository.recordingProgramDetails(any(), any()) } returns null
        val recorder = mockk<LiveTvRecorder>(relaxUnitFun = true)
        every { recorder.recordings } returns MutableStateFlow(emptyList<LiveTvRecording>())
        every { recorder.activeFor(any()) } returns null
        val prefs = mockk<LiveTvPreferences>()
        coEvery { prefs.currentSettings() } returns LiveTvSettings()
        val scheduler = LiveTvRecordingScheduler(context, recorder, repository, prefs)
        scope = LiveTvRecordingScheduler::class.java.getDeclaredField("scope")
            .apply { isAccessible = true }.get(scheduler) as CoroutineScope

        LocaleCache.localeTag = "ar"
        val start = System.currentTimeMillis() + 3_600_000L
        val message = scheduler.add(channel, EpgProgram(startMs = start, stopMs = start + 3_600_000L, title = "Late News"))

        assertEquals("arabic", message)
    }
}
