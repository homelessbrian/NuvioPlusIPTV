package com.nuvio.tv.livetv.record.optimize

import kotlin.math.abs
import org.junit.Assert.*
import org.junit.Test

class HevcAacSamplesTest {
    private val config = byteArrayOf(0x11, 0x90.toByte()) // AAC-LC, 48 kHz, stereo, 1024 samples.

    @Test fun `PES grouping and transport headers do not change access unit identity`() {
        val payloads = (0 until 20).map { index -> ByteArray(index + 1) { (it + index).toByte() } }
        val raw = inspect(payloads, false)
        val individual = inspect(payloads.map { adts(it) }, true)
        val grouped = aac(true)
        payloads.chunked(8).forEachIndexed { index, group ->
            val buffer = group.fold(byteArrayOf()) { bytes, payload -> bytes + adts(payload) }
            grouped.add(index * 8 * 1_024_000_000L / 48_000, buffer, buffer.size)
        }
        for (result in listOf(individual, grouped.finish())) {
            assertEquals(20L, result.samples)
            assertEquals(raw.bytes, result.bytes)
            assertArrayEquals(raw.digest, result.digest)
            assertTrue(abs(raw.durationUs - result.durationUs) <= 1)
        }
    }

    @Test fun `CRC headers are excluded while their AAC payload remains unchanged`() {
        val payloads = listOf(byteArrayOf(1, 2, 3), byteArrayOf(4, 5))
        val raw = inspect(payloads, false)
        val crc = inspect(payloads.map { adts(it, crc = true) }, true)
        assertEquals(raw.bytes, crc.bytes)
        assertEquals(raw.samples, crc.samples)
        assertArrayEquals(raw.digest, crc.digest)
    }

    @Test fun `changed reordered and missing payloads never compare equal`() {
        val units = listOf(byteArrayOf(1, 2), byteArrayOf(3, 4), byteArrayOf(5, 6))
        val original = inspect(units, false)
        for (changed in listOf(listOf(units[1], units[0], units[2]), units.dropLast(1),
            listOf(units[0], byteArrayOf(3, 9), units[2]))) {
            assertFalse(original.digest.contentEquals(inspect(changed.map { adts(it) }, true).digest))
        }
        // Length-prefix each unit: a different partition of the same concatenated bytes differs too.
        assertFalse(inspect(listOf(byteArrayOf(1), byteArrayOf(2, 3)), false).digest.contentEquals(
            inspect(listOf(byteArrayOf(1, 2), byteArrayOf(3)), false).digest))
    }

    @Test fun `truncated malformed and trailing transport bytes are rejected without resync`() {
        val valid = adts(byteArrayOf(1, 2, 3))
        val badLength = valid.copyOf().apply { this[4] = 127 }
        val emptyPayload = adts(byteArrayOf())
        for (data in listOf(valid.copyOf(6), valid.copyOf(valid.size - 1), badLength, emptyPayload,
            byteArrayOf(0) + valid, valid + byteArrayOf(0), adts(byteArrayOf(1), crc = true).copyOf(8))) {
            assertThrows(HevcAacSamples.Invalid::class.java) { aac(true).add(0, data, data.size) }
        }
    }

    @Test fun `multiple raw blocks and changing ADTS format are kept original`() {
        val valid = adts(byteArrayOf(1, 2, 3))
        for (data in listOf(valid.copyOf().apply { this[6] = (this[6].toInt() or 1).toByte() },
            valid.copyOf().apply { this[2] = (this[2].toInt() xor 4).toByte() },
            valid.copyOf().apply { this[2] = (this[2].toInt() xor 64).toByte() },
            valid.copyOf().apply { this[3] = (this[3].toInt() xor 64).toByte() },
            valid.copyOf().apply { this[1] = (this[1].toInt() or 2).toByte() })) {
            assertThrows(HevcAacSamples.Invalid::class.java) { aac(true).add(0, data, data.size) }
        }
    }

    @Test fun `raw MP4 access unit that resembles ADTS is never stripped or split`() {
        val looksLikeAdts = adts(byteArrayOf(1, 2, 3)) + adts(byteArrayOf(4, 5, 6))
        val raw = inspect(listOf(looksLikeAdts), false)
        assertEquals(1L, raw.samples)
        assertEquals(looksLikeAdts.size.toLong(), raw.bytes)
        assertFalse(raw.digest.contentEquals(inspect(listOf(looksLikeAdts), true).digest))
    }

    @Test fun `ambiguous HE AAC PCE and nonstandard clocks are kept original`() {
        for (csd in listOf(byteArrayOf(0x29, 0x90.toByte()), config + byteArrayOf(0),
            byteArrayOf(0x11, 0x94.toByte()), byteArrayOf(0x11, 0x80.toByte()))) {
            assertThrows(HevcAacSamples.Invalid::class.java) { HevcAacSamples.create(csd, 48_000, 2, false) }
        }
        // A doubled decoded rate alone does not prove an HE-AAC core clock.
        assertThrows(HevcAacSamples.Invalid::class.java) { HevcAacSamples.create(config, 96_000, 2, true) }
        assertThrows(HevcAacSamples.Invalid::class.java) { HevcAacSamples.create(config, 48_000, 1, true) }
    }

    @Test fun `grouped final buffer contributes all remaining audio time and gaps remain visible`() {
        val data = (0 until 8).fold(byteArrayOf()) { bytes, _ -> bytes + adts(byteArrayOf(1)) }
        val grouped = aac(true)
        grouped.add(0, data, data.size)
        assertEquals(8L * 1_024_000_000L / 48_000, grouped.finish().durationUs)
        val gap = aac(true)
        gap.add(0, adts(byteArrayOf(1)), 8)
        gap.add(500_000, adts(byteArrayOf(2)), 8)
        assertEquals(521_333L, gap.finish().durationUs)
        assertThrows(HevcAacSamples.Invalid::class.java) { aac(true).add(-1, data, data.size) }
        assertThrows(HevcAacSamples.Invalid::class.java) { aac(false).finish() }
    }

    private fun aac(adts: Boolean) = HevcAacSamples.create(config, 48_000, 2, adts)

    private fun inspect(buffers: List<ByteArray>, adts: Boolean): HevcAacSamples.Result = aac(adts).apply {
        buffers.forEachIndexed { index, data -> add(index * 1_024_000_000L / 48_000, data, data.size) }
    }.finish()

    private fun adts(payload: ByteArray, crc: Boolean = false): ByteArray {
        val length = payload.size + if (crc) 9 else 7
        return byteArrayOf(0xff.toByte(), if (crc) 0xf0.toByte() else 0xf1.toByte(), 0x4c,
            (0x80 or (length ushr 11)).toByte(), (length ushr 3).toByte(),
            (((length and 7) shl 5) or 31).toByte(), 0xfc.toByte()) +
            (if (crc) byteArrayOf(0x12, 0x34) else byteArrayOf()) + payload
    }
}
