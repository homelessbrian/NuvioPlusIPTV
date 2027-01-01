@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.nuvio.tv.ui.screens.player.openings

import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import com.nuvio.tv.ui.screens.player.audiosync.AudioSampleSink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class MpvSoundTest {
    /** mpv loads [speed] seconds of the episode in one from [from] on, and writes them [delay] later. */
    private fun MpvSoundClock.checkFor(seconds: Double, from: Double, speed: Double, delay: Double, at: Double = 0.0, begin: Double = from): Boolean {
        var isRight = true
        for (step in 1..(seconds * 4).toInt()) {
            val loaded = from + step / 4.0 * speed
            isRight = check(loaded - delay - begin, loaded, at + step / 4.0)
        }
        return isRight
    }

    @Test
    fun aRecordingFromTheFilesFirstPacketNeedsNoWaiting() {
        val clock = MpvSoundClock(startsAtBeginning = true)
        assertEquals(0.0, clock.start!!, 0.0)
        assertTrue(clock.checkFor(5.0, from = 0.0, speed = 30.0, delay = 1.0))
        assertEquals(0.0, clock.start!!, 0.0)
    }

    @Test
    fun whereItBeganIsToldOnceMpvLoadsNoFasterThanItPlays() {
        val clock = MpvSoundClock(startsAtBeginning = false)
        // At full speed a moment is a lot of the episode.
        clock.checkFor(3.0, from = 600.0, speed = 20.0, delay = 4.0)
        assertNull(clock.start)
        clock.checkFor(2.0, from = 660.0, speed = 1.0, delay = 0.1, at = 3.0, begin = 600.0)
        assertEquals(600.1, clock.start!!, 0.05)
    }

    @Test
    fun noticesWhenItGoesOnSomewhereElse() {
        val clock = MpvSoundClock(startsAtBeginning = true)
        assertTrue(clock.checkFor(3.0, from = 0.0, speed = 1.0, delay = 0.2))
        // One wrong answer can be a busy moment.
        assertTrue(clock.check(3.0, 700.0, 4.0))
        assertTrue(clock.check(3.5, 3.6, 4.25))
        assertFalse(clock.checkFor(1.0, from = 700.0, speed = 1.0, delay = 0.2, at = 5.0, begin = 696.0))
    }

    @Test
    fun readsWhatMpvRecords() {
        assertEquals(Triple(MimeTypes.AUDIO_AAC, 142, 12_359), heard("mpv-aac.mkv"))
        // Its samples come in block groups, with their size in front.
        assertEquals(Triple(MimeTypes.AUDIO_OPUS, 151, 15_747), heard("mpv-opus.mkv"))
    }

    /** What it is, and how many samples and bytes of it. */
    private fun heard(recording: String): Triple<String?, Int, Int> {
        val times = mutableListOf<Long>()
        var mime: String? = null
        var bytes = 0
        readMatroskaSound(javaClass.getResourceAsStream("/openings/$recording")!!, object : AudioSampleSink {
            override fun wantsSamples(format: Format) = true
            override fun onSample(format: Format, timeUs: Long, data: ByteArray, offset: Int, size: Int) {
                mime = format.sampleMimeType
                times += timeUs
                bytes += size
            }
            override fun onDiscontinuity() = Unit
        })
        assertEquals(times.sorted(), times)
        assertEquals(3_000_000.0, times.last().toDouble(), 100_000.0)
        return Triple(mime, times.size, bytes)
    }
}
