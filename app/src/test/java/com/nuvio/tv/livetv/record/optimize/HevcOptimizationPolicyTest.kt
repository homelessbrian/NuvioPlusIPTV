package com.nuvio.tv.livetv.record.optimize

import java.io.DataOutputStream
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class HevcOptimizationPolicyTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun `balanced bitrate is based on measured video payload`() {
        assertEquals(4_800_000, HevcOptimizationPolicy.targetBitrate(30_000_000, 30_000_000))
        assertEquals(500_000, HevcOptimizationPolicy.targetBitrate(3_000_000, 30_000_000))
    }

    @Test fun `low bitrate empty and unknown duration media is skipped`() {
        assertNull(HevcOptimizationPolicy.targetBitrate(1_000_000, 30_000_000))
        assertNull(HevcOptimizationPolicy.targetBitrate(0, 1_000_000))
        assertNull(HevcOptimizationPolicy.targetBitrate(50_000_000, 0))
        assertNull(HevcOptimizationPolicy.targetBitrate(50_000_000, -1))
        assertNull(HevcOptimizationPolicy.targetBitrate(50_000_000, HevcOptimizationPolicy.MAX_DURATION_US + 1))
    }

    @Test fun `no output is retained without meaningful space savings`() {
        assertFalse(HevcOptimizationPolicy.worthwhile(10_000, 0))
        assertFalse(HevcOptimizationPolicy.worthwhile(0, 100))
        assertFalse(HevcOptimizationPolicy.worthwhile(10_000, 10_500))
        assertFalse(HevcOptimizationPolicy.worthwhile(10_000, 9_501))
        assertTrue(HevcOptimizationPolicy.worthwhile(10_000, 9_500))
        assertTrue(HevcOptimizationPolicy.worthwhile(Long.MAX_VALUE, Long.MAX_VALUE / 2))
    }

    @Test fun `end truncation is rejected even for long recordings`() {
        val duration = 2L * 60 * 60 * 1_000_000
        assertFalse(HevcOptimizationPolicy.durationMatches(duration, duration - 1_000_000))
        assertTrue(HevcOptimizationPolicy.durationMatches(duration, duration + 33_334))
        assertFalse(HevcOptimizationPolicy.durationMatches(0, 0))
        assertFalse(HevcOptimizationPolicy.framesMatch(100_000, 99_000))
        assertTrue(HevcOptimizationPolicy.framesMatch(100_000, 99_999))
        assertFalse(HevcOptimizationPolicy.framesMatch(1, 1))
    }

    @Test fun `fragmented MP4 requires a complete movie header and fragment`() {
        assertTrue(HevcMediaInspection.fragmented(mp4("ftyp", "moov", "moof", "mdat")))
        assertFalse(HevcMediaInspection.fragmented(mp4("ftyp", "moov", "mdat")))
        assertFalse(HevcMediaInspection.fragmented(mp4("ftyp", "moof", "mdat")))
    }

    @Test fun `malformed and truncated boxes never pass fragmented validation`() {
        val truncated = mp4("moov", "moof").apply { appendBytes(byteArrayOf(1)) }
        assertFalse(HevcMediaInspection.fragmented(truncated))
        val oversized = temporary.newFile().apply {
            DataOutputStream(outputStream()).use { it.writeInt(1024); it.writeBytes("moof") }
        }
        assertFalse(HevcMediaInspection.fragmented(oversized))
        val negativeExtended = temporary.newFile().apply {
            DataOutputStream(outputStream()).use { it.writeInt(1); it.writeBytes("moof"); it.writeLong(-1) }
        }
        assertFalse(HevcMediaInspection.fragmented(negativeExtended))
    }

    @Test fun `caption metadata after escaped user data is never overlooked`() {
        val escapedUserDataThenCaptions = byteArrayOf(5, 5, 1, 0, 0, 3, 0, 2, 4, 1, 42, 0x80.toByte())
        assertThrows(HevcMediaInspection.Unsupported::class.java) {
            HevcMediaInspection.checkSei(escapedUserDataThenCaptions, 0, escapedUserDataThenCaptions.size)
        }
        val escapedUserDataOnly = byteArrayOf(5, 5, 1, 0, 0, 3, 0, 2, 0x80.toByte())
        HevcMediaInspection.checkSei(escapedUserDataOnly, 0, escapedUserDataOnly.size)
    }

    @Test fun `malformed or oversized SEI is retained in the original recording`() {
        for (bytes in listOf(byteArrayOf(5, 10, 1, 2), byteArrayOf(0xff.toByte()), ByteArray(65_537))) {
            assertThrows(HevcMediaInspection.Unsupported::class.java) { HevcMediaInspection.checkSei(bytes, 0, bytes.size) }
        }
    }

    private fun mp4(vararg types: String): File = temporary.newFile().apply {
        DataOutputStream(outputStream()).use { out -> types.forEach { out.writeInt(8); out.writeBytes(it) } }
    }
}
