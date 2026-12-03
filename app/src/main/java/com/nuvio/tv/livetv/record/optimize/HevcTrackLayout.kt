package com.nuvio.tv.livetv.record.optimize

import java.io.DataInputStream
import java.io.File
import java.io.RandomAccessFile
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Native extractors may omit unsupported subtitles/data. Check the original container as well. */
internal object HevcTrackLayout {
    suspend fun verify(file: File, extractedTracks: Int): Boolean {
        val ts = file.inputStream().use { it.read() == 0x47 }
        if (ts) verifyTs(file, extractedTracks) else verifyMp4(file, extractedTracks)
        return ts
    }

    private suspend fun verifyTs(file: File, extractedTracks: Int) {
        if (file.length() % 188 != 0L) unsupported()
        var pmtPid: Int? = null
        var programme: Int? = null
        var pmt: ByteArray? = null
        val patReader = SectionReader { section ->
            if (section.u(0) != 0 || section.u(6) != 0 || section.u(7) != 0) unsupported()
            var selectedPid: Int? = null
            var selectedProgramme: Int? = null
            var index = 8
            while (index < section.size - 4) {
                if (index + 4 > section.size - 4) unsupported()
                val number = section.u(index) * 256 + section.u(index + 1)
                if (number != 0) {
                    if (selectedPid != null) unsupported()
                    selectedProgramme = number
                    selectedPid = (section.u(index + 2) and 31) * 256 + section.u(index + 3)
                }
                index += 4
            }
            if (selectedPid == null || (pmtPid != null && (pmtPid != selectedPid || programme != selectedProgramme))) unsupported()
            pmtPid = selectedPid
            programme = selectedProgramme
        }
        val pmtReader = SectionReader { section ->
            if (section.u(0) != 2 || section.size < 16 || section.u(6) != 0 || section.u(7) != 0 ||
                section.u(3) * 256 + section.u(4) != programme) unsupported()
            if (pmt != null && !section.contentEquals(pmt)) unsupported()
            val end = section.size - 4
            val programmeInfoEnd = 12 + ((section.u(10) and 15) * 256 + section.u(11))
            descriptors(section, 12, programmeInfoEnd)
            var index = programmeInfoEnd
            var video = 0
            var audio = 0
            val pids = HashSet<Int>()
            while (index < end) {
                if (index + 5 > end) unsupported()
                when (section.u(index)) {
                    0x1b -> video++
                    0x0f, 0x11 -> audio++
                    else -> unsupported()
                }
                val pid = (section.u(index + 1) and 31) * 256 + section.u(index + 2)
                if (!pids.add(pid)) unsupported()
                val next = index + 5 + ((section.u(index + 3) and 15) * 256 + section.u(index + 4))
                if (next > end) unsupported()
                descriptors(section, index + 5, next)
                index = next
            }
            if (video != 1 || audio !in 0..1 || video + audio != extractedTracks) unsupported()
            pmt = section.copyOf()
        }
        val packet = ByteArray(188)
        DataInputStream(file.inputStream().buffered(256 * 1024)).use { input ->
            var remaining = file.length()
            while (remaining > 0) {
                currentCoroutineContext().ensureActive()
                input.readFully(packet)
                remaining -= packet.size
                if (packet.u(0) != 0x47 || packet.u(1) and 0x80 != 0) unsupported()
                val pid = (packet.u(1) and 31) * 256 + packet.u(2)
                val reader = when (pid) { 0 -> patReader; pmtPid -> pmtReader; else -> null } ?: continue
                if (packet.u(3) and 0xc0 != 0) unsupported()
                val control = packet.u(3) shr 4 and 3
                if (control == 0) unsupported()
                if (control == 2) continue
                val position = if (control == 3) 5 + packet.u(4) else 4
                if (position > packet.size) unsupported()
                if (position < packet.size) reader.feed(packet, position, packet.u(1) and 0x40 != 0, packet.u(3) and 15)
            }
        }
        if (pmt == null || patReader.pending || pmtReader.pending) unsupported()
    }

    private fun descriptors(section: ByteArray, start: Int, end: Int) {
        if (start > end || end > section.size - 4) unsupported()
        var position = start
        while (position < end) {
            if (position + 2 > end) unsupported()
            // Conditional access, teletext, DVB subtitles and ATSC caption service descriptors.
            if (section.u(position) in setOf(0x09, 0x56, 0x59, 0x86)) unsupported()
            position += 2 + section.u(position + 1)
            if (position > end) unsupported()
        }
    }

    private suspend fun verifyMp4(file: File, extractedTracks: Int) {
        var tracks = 0
        var movies = 0
        RandomAccessFile(file, "r").use { data ->
            suspend fun boxes(start: Long, end: Long, movie: Boolean) {
                var position = start
                while (position < end) {
                    currentCoroutineContext().ensureActive()
                    if (end - position < 8) unsupported()
                    data.seek(position)
                    var size = data.readInt().toLong() and 0xffffffffL
                    val type = data.readInt()
                    val header = if (size == 1L) { if (end - position < 16) unsupported(); size = data.readLong(); 16L } else 8L
                    if (size == 0L) size = end - position
                    if (size < header || size > end - position) unsupported()
                    if (!movie && type == 0x6d6f6f76) {
                        movies++
                        boxes(position + header, position + size, true)
                    } else if (movie && type == 0x7472616b) tracks++
                    position += size
                }
            }
            boxes(0, data.length(), false)
        }
        if (movies != 1 || tracks != extractedTracks) unsupported()
    }

    private class SectionReader(val onSection: (ByteArray) -> Unit) {
        private val bytes = ByteArray(1024)
        private var used = 0
        private var needed = 3
        private var counter: Int? = null
        private val lastPacket = ByteArray(188)
        val pending get() = used != 0

        fun feed(packet: ByteArray, start: Int, unitStart: Boolean, continuity: Int) {
            if (counter == continuity) {
                if (!lastPacket.contentEquals(packet)) unsupported()
                return // An identical repeated transport packet carries no new bytes.
            }
            if (counter != null && (checkNotNull(counter) + 1) and 15 != continuity && pending) unsupported()
            counter = continuity
            packet.copyInto(lastPacket)
            var position = start
            if (unitStart) {
                val next = position + 1 + packet.u(position)
                if (next > packet.size) unsupported()
                if (pending) consume(packet, position + 1, next)
                if (pending) unsupported()
                position = next
            } else if (!pending) return
            consume(packet, position, packet.size)
        }

        private fun consume(packet: ByteArray, start: Int, end: Int) {
            var position = start
            while (position < end) {
                if (used == 0 && packet.u(position) == 255) return
                bytes[used++] = packet[position++]
                if (used == 3) {
                    needed = 3 + ((bytes.u(1) and 15) * 256 + bytes.u(2))
                    if (needed !in 12..1024 || bytes.u(1) and 0x80 == 0) unsupported()
                }
                if (used == needed) {
                    val section = bytes.copyOf(used)
                    if (crc(section) != 0) unsupported()
                    if (section.u(5) and 1 != 0) onSection(section)
                    used = 0
                    needed = 3
                }
            }
        }
    }

    internal fun crc(bytes: ByteArray): Int {
        var crc = -1
        for (byte in bytes) crc = (crc shl 8) xor crcTable[(crc ushr 24) xor (byte.toInt() and 255)]
        return crc
    }
    private val crcTable = IntArray(256) { index ->
        var value = index shl 24
        repeat(8) { value = (value shl 1) xor if (value < 0) 0x04c11db7 else 0 }
        value
    }
    private fun ByteArray.u(index: Int): Int = this[index].toInt() and 255
    private fun unsupported(): Nothing = throw HevcMediaInspection.Unsupported("The recording contains unsupported, changing or unverifiable tracks and is kept in its original format.")
}
