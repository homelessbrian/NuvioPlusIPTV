package com.nuvio.tv.youtube

import android.app.Application
import android.content.Context
import com.nuvio.tv.applicationWithTexts
import io.mockk.every
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [28])
class YouTubeProgressLimitTest {
    private val context = applicationWithTexts()
    private val saved get() = context.getSharedPreferences("progress-limit-test", Context.MODE_PRIVATE)

    @Before fun setUp() {
        mockkObject(YouTubeAccountScopes)
        every { YouTubeAccountScopes.file(any()) } returns "progress-limit-test"
    }

    @After fun tearDown() = unmockkObject(YouTubeAccountScopes)

    @Test fun `only the newest 500 videos are remembered`() {
        fill(510)

        YouTubeProgress.seed(context, "new", 60_000L, 600_000L)

        assertEquals(YouTubeProgress.MAX_VIDEOS, saved.all.size)
        assertEquals(60_000L, YouTubeProgress.resumeMs(context, "new"))
        // 499 older ones stay next to the new one: video11 to video509.
        assertFalse(saved.contains("video10"))
        assertTrue(saved.contains("video11"))
        assertTrue(saved.contains("video509"))
    }

    @Test fun `nothing is dropped while there is room`() {
        fill(499)

        YouTubeProgress.seed(context, "new", 60_000L, 600_000L)

        assertEquals(500, saved.all.size)
        assertEquals(30_000L, YouTubeProgress.resumeMs(context, "video0"))
    }

    @Test fun `entries from older versions go first`() {
        fill(499)
        saved.edit().putString("old", "30000,600000").commit()

        YouTubeProgress.seed(context, "new", 60_000L, 600_000L)

        assertFalse(saved.contains("old"))
        assertTrue(saved.contains("video0"))
    }

    /** video0 was played longest ago. */
    private fun fill(count: Int) {
        val edit = saved.edit()
        repeat(count) { edit.putString("video$it", """{"p":30000,"d":600000,"at":${1_000L + it}}""") }
        edit.commit()
    }
}
