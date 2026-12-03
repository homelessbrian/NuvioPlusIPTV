package com.nuvio.tv.livetv.record.optimize

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class HevcTrackLayoutTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun `TS accepts one AVC and AAC programme including a split PMT`() = runBlocking {
        assertTrue(HevcTrackLayout.verify(ts(pmt()), 2))
        assertTrue(HevcTrackLayout.verify(ts(pmt(descriptors = ByteArray(210) { if (it % 3 == 0) 0x52 else if (it % 3 == 1) 1 else 0 })), 2))
    }

    @Test fun `hidden subtitle or private TS streams are rejected`() {
        rejected(ts(pmt(extraStream = true)), 2)
        rejected(ts(pmt(descriptors = byteArrayOf(0x86.toByte(), 1, 0))), 2)
        rejected(ts(pmt()), 1)
    }

    @Test fun `later programme map changes and corrupted tables are rejected`() {
        val before = ts(pmt())
        before.appendBytes(packets(pmt(version = 0xc3), 256, 1))
        rejected(before, 2)
        val corrupted = pmt().apply { this[lastIndex] = (this[lastIndex].toInt() xor 1).toByte() }
        rejected(ts(corrupted), 2)
        val changedSameCounter = ts(pmt())
        changedSameCounter.appendBytes(packets(pmt(version = 0xc3), 256, 0))
        rejected(changedSameCounter, 2)
    }

    @Test fun `MP4 native track count must include every container track`() = runBlocking {
        val file = temporary.newFile()
        file.writeBytes(box("ftyp") + box("moov", box("trak") + box("trak")) + box("mdat"))
        assertFalse(HevcTrackLayout.verify(file, 2))
        rejected(file, 1)
        val truncated = temporary.newFile().apply { writeBytes(box("moov", box("trak")).dropLast(1).toByteArray()) }
        rejected(truncated, 1)
    }

    private fun rejected(file: File, count: Int) {
        assertThrows(HevcMediaInspection.Unsupported::class.java) { runBlocking { HevcTrackLayout.verify(file, count) } }
    }

    private fun ts(pmt: ByteArray): File = temporary.newFile().apply {
        val pat = section(byteArrayOf(0, 0xb0.toByte(), 13, 0, 1, 0xc1.toByte(), 0, 0, 0, 1, 0xe1.toByte(), 0))
        writeBytes(packets(pat, 0, 0) + packets(pmt, 256, 0))
    }

    private fun pmt(descriptors: ByteArray = byteArrayOf(), extraStream: Boolean = false, version: Int = 0xc1): ByteArray {
        val streams = byteArrayOf(0x1b, 0xe1.toByte(), 1, 0xf0.toByte(), 0, 0x0f, 0xe1.toByte(), 2, 0xf0.toByte(), 0) +
            if (extraStream) byteArrayOf(6, 0xe1.toByte(), 3, 0xf0.toByte(), 0) else byteArrayOf()
        val length = 9 + descriptors.size + streams.size + 4
        return section(byteArrayOf(2, (0xb0 or (length shr 8)).toByte(), length.toByte(), 0, 1, version.toByte(), 0, 0,
            0xe1.toByte(), 1, (0xf0 or (descriptors.size shr 8)).toByte(), descriptors.size.toByte()) + descriptors + streams)
    }

    private fun section(body: ByteArray): ByteArray {
        val crc = HevcTrackLayout.crc(body)
        return body + ByteArray(4) { (crc ushr (24 - it * 8)).toByte() }
    }

    private fun packets(section: ByteArray, pid: Int, firstCounter: Int): ByteArray {
        val output = ByteArrayOutputStream()
        var position = 0
        var counter = firstCounter
        while (position < section.size) {
            val packet = ByteArray(188) { 0xff.toByte() }
            packet[0] = 0x47
            packet[1] = ((pid shr 8) or if (position == 0) 0x40 else 0).toByte()
            packet[2] = pid.toByte()
            packet[3] = (0x10 or (counter++ and 15)).toByte()
            val start = if (position == 0) { packet[4] = 0; 5 } else 4
            val count = minOf(section.size - position, 188 - start)
            section.copyInto(packet, start, position, position + count)
            position += count
            output.write(packet)
        }
        return output.toByteArray()
    }

    private fun box(type: String, body: ByteArray = byteArrayOf()): ByteArray = ByteArrayOutputStream().also { bytes ->
        DataOutputStream(bytes).use { it.writeInt(8 + body.size); it.writeBytes(type); it.write(body) }
    }.toByteArray()
}
