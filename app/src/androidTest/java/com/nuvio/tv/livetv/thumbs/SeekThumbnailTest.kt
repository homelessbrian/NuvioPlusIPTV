package com.nuvio.tv.livetv.thumbs

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class SeekThumbnailTest {
    private fun picture() = Bitmap.createBitmap(240, 134, Bitmap.Config.RGB_565).apply {
        eraseColor(Color.BLACK)
    }

    @Test
    fun blackKeyframeIsReplacedByTheRetry() {
        val first = picture()
        val next = picture().apply { eraseColor(Color.YELLOW) }
        assertSame(next, first.usableThumbnail { next })
        assertTrue(first.isRecycled)
        assertFalse(next.isRecycled)
    }

    @Test
    fun nearBlackFrameIsReplacedByTheRetry() {
        val nearBlack = picture().apply { eraseColor(Color.rgb(16, 16, 16)) }
        val next = picture().apply { eraseColor(Color.YELLOW) }
        assertSame(next, nearBlack.usableThumbnail { next })
        assertTrue(nearBlack.isRecycled)
        assertFalse(next.isRecycled)
    }

    @Test
    fun darkDetailOutsideTheCentreDoesNotTriggerAnotherRead() {
        val dark = picture().apply { setPixel(0, height - 1, Color.rgb(0, 24, 0)) }
        assertSame(dark, dark.usableThumbnail { error("Unexpected retry") })
    }

    @Test
    fun repeatedBlackFramesAreDiscardedAfterOneRetry() {
        var retries = 0
        val second = picture()
        assertNull(picture().usableThumbnail { retries++; second })
        assertEquals(1, retries)
        assertTrue(second.isRecycled)
        assertNull(picture().usableThumbnail { null })
    }

    @Test
    fun oldBlackJpegIsRejectedEvenWhenItDecodesSuccessfully() {
        val bytes = ByteArrayOutputStream().use {
            assertTrue(picture().compress(Bitmap.CompressFormat.JPEG, 78, it))
            it.toByteArray()
        }
        val cached = requireNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size))
        assertNull(cached.usableThumbnail())
        assertTrue(cached.isRecycled)
    }
}
