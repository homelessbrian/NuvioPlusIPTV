package com.nuvio.tv.youtube

import android.app.Application
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.TrackGroup
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import com.liskovsoft.mediaserviceinterfaces.ServiceManager
import com.liskovsoft.mediaserviceinterfaces.data.SponsorSegment
import com.nuvio.tv.applicationWithTexts
import com.nuvio.tv.data.local.PlayerSettingsDataStore
import io.mockk.Runs
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.newSingleThreadContext
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [28])
class YouTubePlaybackOrderTest {
    @OptIn(ExperimentalCoroutinesApi::class, DelicateCoroutinesApi::class)
    @Test fun `Next after Previous goes back to the Short you came from`() = runBlocking {
        val main = newSingleThreadContext("nutube-order-test-main")
        Dispatchers.setMain(main)
        mockkObject(YouTubeAccountScopes, YouTubeContentRegion)
        var model: YouTubeViewModel? = null
        try {
            every { YouTubeAccountScopes.current() } returns AccountScope(Any())
            every { YouTubeAccountScopes.engine(any(), any()) } returns mockk<ServiceManager>(relaxed = true)
            every { YouTubeContentRegion.apply(any()) } just Runs
            val settings = mockk<PlayerSettingsDataStore>()
            every { settings.playerSettings } returns emptyFlow()
            val opened = withContext(main) { YouTubeViewModel(applicationWithTexts(), settings) }
            model = opened
            val shorts = listOf("a", "b", "c", "d", "e").map(::short)
            // The streams are looked up already, so only the order is at work here.
            shorts.forEach { opened.resolved()[it.videoId!!] = YtPlayable("file:${it.videoId}", it.title, null, it.videoId!!, isShorts = true) }

            suspend fun step(start: ((YtPlayable) -> Unit, () -> Unit) -> Unit): String? {
                val answer = kotlinx.coroutines.CompletableDeferred<String?>()
                withContext(main) { start({ answer.complete(it.videoId) }, { answer.complete(null) }) }
                return withTimeout(10_000L) { answer.await() }
            }
            assertEquals("a", step { ready, _ -> opened.activate(shorts[0], shorts, ready) })
            assertEquals("b", step { ready, none -> opened.playNext("a", ready, none) })
            // The Short on screen picks its own next one ahead of time.
            withContext(main) { opened.prepareNext("b") }
            withTimeout(10_000L) { while (opened.upNext.value?.videoId != "c") kotlinx.coroutines.delay(10) }
            // The three after it are looked up as well, nearest first.
            withTimeout(10_000L) { while (opened.shortsAhead.value?.second?.size != 3) kotlinx.coroutines.delay(10) }
            assertEquals("b" to listOf("c", "d", "e"), opened.shortsAhead.value?.let { (after, next) -> after to next.map { it.videoId } })

            assertEquals("a", step { ready, none -> opened.playPrevious("b", ready, none) })
            assertEquals("b", step { ready, none -> opened.playNext("a", ready, none) })
            assertEquals("a", step { ready, none -> opened.playPrevious("b", ready, none) })
        } finally {
            model?.let { it.viewModelScope.coroutineContext[Job]!!.cancelAndJoin() }
            unmockkObject(YouTubeAccountScopes, YouTubeContentRegion)
            Dispatchers.resetMain()
            main.close()
        }
    }

    @Test fun `a sponsor part is skipped once each time the video plays`() {
        val session = SponsorBlockSession(applicationWithTexts(), "video")
        val part = mockk<SponsorSegment>(relaxed = true) {
            every { startMs } returns 1_000L
            every { endMs } returns 5_000L
            every { category } returns "sponsor"
        }
        SponsorBlockSession::class.java.getDeclaredField("segments").apply { isAccessible = true }.set(session, listOf(part))
        val jumps = mutableListOf<Long>()

        session.onPosition(2_000L) { jumps += it }
        session.onPosition(2_000L) { jumps += it }
        assertEquals(listOf(5_000L), jumps)

        session.startOver()
        session.onPosition(2_000L) { jumps += it }
        assertEquals(listOf(5_000L, 5_000L), jumps)
    }

    @Test fun `the quality limit counts an upright video's width`() {
        fun limited(limit: Int, upright: Boolean) =
            TrackSelectionParameters.Builder(applicationWithTexts()).limitQuality(limit, upright).build().let { it.maxVideoWidth to it.maxVideoHeight }

        assertEquals(Int.MAX_VALUE to 1080, limited(1080, upright = false))
        assertEquals(1080 to Int.MAX_VALUE, limited(1080, upright = true))
        assertEquals(Int.MAX_VALUE to Int.MAX_VALUE, limited(0, upright = true))
        assertTrue(tracks(1080, 1920).hasUprightVideo())
        assertFalse(tracks(1920, 1080).hasUprightVideo())
        assertFalse(tracks(1080, 1080).hasUprightVideo())
        assertFalse(Tracks.EMPTY.hasUprightVideo())
    }

    @Test fun `subtitles come on only once asked for, in the chosen languages`() {
        assertFalse(YouTubeSettings.autoSubtitles(applicationWithTexts()))
        fun languages(preferred: String?, secondary: String?) =
            YouTubeCaptionTracks.preferredLanguages(preferred, secondary, device = listOf("nl"))

        assertEquals(listOf("tr", "en"), languages("tr-TR", "en"))
        assertEquals(listOf("nl"), languages("device", null))
        assertEquals(listOf("en"), languages("en", "en-GB"))
        assertEquals(emptyList<String>(), languages("none", "forced"))
    }

    private fun tracks(width: Int, height: Int): Tracks {
        val format = Format.Builder().setSampleMimeType(MimeTypes.VIDEO_H264).setWidth(width).setHeight(height).build()
        return Tracks(listOf(Tracks.Group(TrackGroup(format), false, intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(true))))
    }

    @Suppress("UNCHECKED_CAST")
    private fun YouTubeViewModel.resolved() = YouTubeViewModel::class.java.getDeclaredField("resolved")
        .apply { isAccessible = true }.get(this) as MutableMap<String, YtPlayable>

    private fun short(id: String) = YtItem(
        kind = YtKind.VIDEO, videoId = id, title = id, author = null, thumbnail = null, badge = null, isLive = false,
        channelId = null, percentWatched = 0, source = mockk(relaxed = true), isShorts = true
    )
}
