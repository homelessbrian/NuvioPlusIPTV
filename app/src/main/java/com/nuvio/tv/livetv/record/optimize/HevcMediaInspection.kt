package com.nuvio.tv.livetv.record.optimize

import android.media.MediaExtractor
import android.media.MediaFormat
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.container.NalUnitUtil
import androidx.media3.transformer.ExportResult
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.security.MessageDigest
import kotlin.math.abs
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Bounded-memory inspection of actual samples; TS often has no usable declared duration. */
@UnstableApi
internal object HevcMediaInspection {
    class Unsupported(message: String) : Exception(message)
    data class Track(
        val mime: String,
        val width: Int,
        val height: Int,
        val sampleRate: Int,
        val channels: Int,
        val samples: Long,
        val bytes: Long,
        val startUs: Long,
        val durationUs: Long,
        val frameRate: Double,
        val digest: ByteArray,
    )
    data class Media(val video: Track, val audio: Track?)

    suspend fun inspect(file: File, source: Boolean): Media {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(file.absolutePath)
            if (extractor.trackCount !in 1..16 || !extractor.psshInfo.isNullOrEmpty()) unsupported("Encrypted or unsupported recording tracks must be kept in their original format.")
            val transportStream = if (source) HevcTrackLayout.verify(file, extractor.trackCount) else false
            var video: Samples? = null
            var audio: Samples? = null
            var avcHeader: ByteArray? = null
            val selected = HashMap<Int, Samples>()
            for (index in 0 until extractor.trackCount) {
                currentCoroutineContext().ensureActive()
                val format = extractor.getTrackFormat(index)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: unsupported("A recording track has no supported media type.")
                val aac = if (mime == MimeTypes.AUDIO_AAC) {
                    // A TS extractor may return whole PES buffers containing several ADTS frames.
                    // Container provenance and the extractor flag fix the framing; never sniff raw AAC.
                    if (format.int(MediaFormat.KEY_IS_ADTS) != if (transportStream) 1 else 0) unsupported("The recording's AAC framing cannot be verified.")
                    val config = format.getByteBuffer("csd-0")?.duplicate() ?: unsupported("The recording's AAC clock cannot be verified.")
                    if (config.remaining() != 2) unsupported("This recording's AAC format is kept in its original format.")
                    HevcAacSamples.create(ByteArray(config.remaining()).also { config.get(it) },
                        format.int(MediaFormat.KEY_SAMPLE_RATE), format.int(MediaFormat.KEY_CHANNEL_COUNT), transportStream)
                } else null
                val samples = Samples(format, mime, aac)
                when {
                    mime.startsWith("video/") && video == null -> {
                        if (source && mime == MimeTypes.VIDEO_H265) unsupported("This recording already uses HEVC.")
                        if (mime != if (source) MimeTypes.VIDEO_H264 else MimeTypes.VIDEO_H265) unsupported("This video's format cannot be optimized safely on this device.")
                        if (samples.width !in 1..3840 || samples.height !in 1..2160 || format.int("rotation-degrees") != 0) unsupported("This recording's resolution or rotation cannot be preserved.")
                        val transfer = format.int(MediaFormat.KEY_COLOR_TRANSFER)
                        if (transfer == MediaFormat.COLOR_TRANSFER_ST2084 || transfer == MediaFormat.COLOR_TRANSFER_HLG ||
                            format.int(MediaFormat.KEY_COLOR_STANDARD) == MediaFormat.COLOR_STANDARD_BT2020 || format.containsKey(MediaFormat.KEY_HDR_STATIC_INFO)) {
                            unsupported("HDR recordings are kept in their original format.")
                        }
                        if (source) avcHeader = checkAvcHeader(format)
                        video = samples
                    }
                    mime == MimeTypes.AUDIO_AAC && audio == null -> audio = samples
                    else -> unsupported("Recordings with extra audio, subtitles or unsupported tracks are kept in their original format.")
                }
                selected[index] = samples
                extractor.selectTrack(index)
            }
            if (video == null) unsupported("This recording has no supported video track.")
            var bytes = ByteArray(256 * 1024)
            var buffer = ByteBuffer.wrap(bytes)
            while (extractor.sampleTrackIndex >= 0) {
                currentCoroutineContext().ensureActive()
                val sampleSize = extractor.sampleSize
                if (sampleSize !in 1..HevcOptimizationPolicy.MAX_SAMPLE_BYTES.toLong() ||
                    extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_ENCRYPTED != 0) unsupported("An encrypted or oversized media sample cannot be converted safely.")
                if (sampleSize > bytes.size) {
                    bytes = ByteArray(sampleSize.toInt())
                    buffer = ByteBuffer.wrap(bytes)
                }
                buffer.clear()
                val read = extractor.readSampleData(buffer, 0)
                if (read != sampleSize.toInt()) unsupported("The recording's media could not be read completely.")
                val stats = selected[extractor.sampleTrackIndex] ?: unsupported("The recording's tracks changed while reading.")
                if (source && stats === video) checkAvcSample(bytes, read, checkNotNull(avcHeader))
                stats.add(extractor.sampleTime, bytes, read)
                if (!extractor.advance()) break
            }
            val videoTrack = video.finish(video = true)
            if (videoTrack.durationUs !in 1..HevcOptimizationPolicy.MAX_DURATION_US || videoTrack.samples < 2) unsupported("The recording's complete video duration cannot be measured.")
            val audioTrack = audio?.finish(video = false)
            if (audio != null && (audioTrack == null || audioTrack.samples == 0L)) unsupported("The recording's audio cannot be verified.")
            return Media(videoTrack, audioTrack)
        } catch (_: HevcAacSamples.Invalid) {
            unsupported("The recording's original AAC audio and timing cannot be verified safely.")
        } finally { extractor.release() }
    }

    fun verify(before: Media, after: Media, export: ExportResult, encoderName: String): String? {
        if (export.videoEncoderName != encoderName || export.videoMimeType != MimeTypes.VIDEO_H265 ||
            after.video.mime != MimeTypes.VIDEO_H265 || export.videoConversionProcess != ExportResult.CONVERSION_PROCESS_TRANSCODED) return "The requested hardware HEVC export could not be verified."
        if (before.video.width != after.video.width || before.video.height != after.video.height ||
            !HevcOptimizationPolicy.framesMatch(before.video.samples, after.video.samples) ||
            !HevcOptimizationPolicy.durationMatches(before.video.durationUs, after.video.durationUs)) return "The converted video did not preserve the complete recording."
        val audio = before.audio
        if (audio == null) {
            if (after.audio != null) return "The converted recording's tracks changed."
        } else {
            val converted = after.audio ?: return "The converted recording is missing audio."
            if (export.audioEncoderName != null || export.audioConversionProcess != ExportResult.CONVERSION_PROCESS_TRANSMUXED ||
                converted.mime != audio.mime || converted.sampleRate != audio.sampleRate || converted.channels != audio.channels ||
                converted.samples != audio.samples || !converted.digest.contentEquals(audio.digest) ||
                !HevcOptimizationPolicy.durationMatches(audio.durationUs, converted.durationUs) ||
                abs((audio.startUs - before.video.startUs) - (converted.startUs - after.video.startUs)) > 100_000L) {
                return "The converted recording did not preserve its original audio and synchronization."
            }
        }
        return null
    }

    fun fragmented(file: File): Boolean = runCatching {
        RandomAccessFile(file, "r").use { data ->
            var position = 0L
            var moov = false
            var moof = false
            while (position <= data.length() - 8) {
                data.seek(position)
                var size = data.readInt().toLong() and 0xffffffffL
                val type = data.readInt()
                val header = if (size == 1L) { size = data.readLong(); 16L } else 8L
                if (size == 0L) size = data.length() - position
                if (size < header || size > data.length() - position) return@use false
                if (type == 0x6d6f6f76) moov = true
                if (type == 0x6d6f6f66) moof = true
                position += size
            }
            moov && moof && position == data.length()
        }
    }.getOrDefault(false)

    private class Samples(val format: MediaFormat, val mime: String, val aac: HevcAacSamples?) {
        val width = format.int(MediaFormat.KEY_WIDTH)
        val height = format.int(MediaFormat.KEY_HEIGHT)
        var count = 0L
        var bytes = 0L
        var first = Long.MAX_VALUE
        var last = Long.MIN_VALUE
        var previous: Long? = null
        val hash = MessageDigest.getInstance("SHA-256")

        fun add(timeUs: Long, data: ByteArray, size: Int) {
            if (aac != null) {
                aac.add(timeUs, data, size)
                return
            }
            if (timeUs < 0 || previous?.let { abs(timeUs - it) > 1_000_000L } == true) unsupported("The recording has discontinuous timestamps and is kept in its original format.")
            previous = timeUs
            first = minOf(first, timeUs)
            last = maxOf(last, timeUs)
            count++
            bytes += size
        }

        fun finish(video: Boolean): Track {
            if (aac != null) {
                val audio = aac.finish()
                return Track(mime, width, height, format.int(MediaFormat.KEY_SAMPLE_RATE), format.int(MediaFormat.KEY_CHANNEL_COUNT),
                    audio.samples, audio.bytes, audio.startUs, audio.durationUs, 0.0, audio.digest)
            }
            if (count == 0L) unsupported("The recording has an empty media track.")
            val rate = if (count > 1 && last > first) (count - 1) * 1_000_000.0 / (last - first) else 0.0
            if (video && (rate !in 1.0..120.0 || !rate.isFinite())) unsupported("The recording's frame rate cannot be preserved.")
            val tail = if (video && rate > 0) (1_000_000 / rate).toLong() else {
                val sampleRate = format.int(MediaFormat.KEY_SAMPLE_RATE)
                if (sampleRate > 0) 1_024_000_000L / sampleRate else 0
            }
            return Track(mime, width, height, format.int(MediaFormat.KEY_SAMPLE_RATE), format.int(MediaFormat.KEY_CHANNEL_COUNT),
                count, bytes, first, last - first + tail, rate, hash.digest())
        }
    }

    private fun checkAvcHeader(format: MediaFormat): ByteArray {
        val csd = format.getByteBuffer("csd-0")?.duplicate() ?: unsupported("The AVC video header cannot be verified.")
        if (csd.remaining() !in 1..65_536) unsupported("The AVC video header cannot be verified.")
        val data = ByteArray(csd.remaining()).also { csd.get(it) }
        var offset = NalUnitUtil.findNalUnit(data, 0, data.size, BooleanArray(3))
        if (offset >= data.size) {
            if (data[0].toInt() and 31 != 7) unsupported("The AVC video header cannot be verified.")
            offset = -3
        }
        val start = offset + 3
        val end = NalUnitUtil.findNalUnit(data, start, data.size, BooleanArray(3))
        checkSps(data, start, end)
        return spsBytes(data, start, end)
    }

    private fun checkSps(data: ByteArray, start: Int, end: Int) {
        val sps = runCatching { NalUnitUtil.parseSpsNalUnit(data, start, end) }.getOrElse { unsupported("The AVC video header cannot be verified.") }
        if (!sps.frameMbsOnlyFlag || sps.bitDepthLumaMinus8 != 0 || sps.bitDepthChromaMinus8 != 0 ||
            abs(sps.pixelWidthHeightRatio - 1f) > 0.001f || sps.colorSpace == C.COLOR_SPACE_BT2020 ||
            sps.colorTransfer == C.COLOR_TRANSFER_ST2084 || sps.colorTransfer == C.COLOR_TRANSFER_HLG) {
            unsupported("Interlaced, HDR or non-square-pixel video is kept in its original format.")
        }
    }

    private fun checkAvcSample(data: ByteArray, size: Int, originalSps: ByteArray) {
        var nal = NalUnitUtil.findNalUnit(data, 0, size, BooleanArray(3))
        if (nal < size) {
            var count = 0
            while (nal < size) {
                if (++count > 4_096) unsupported("The AVC recording has unsupported sample headers.")
                val start = nal + 3
                val next = NalUnitUtil.findNalUnit(data, start, size, BooleanArray(3))
                checkNal(data, start, next, originalSps)
                nal = next
            }
        } else {
            // Android's MP4 extractor can expose four-byte length-prefixed AVC NAL units.
            var position = 0
            while (position < size) {
                if (size - position < 4) unsupported("The AVC recording has unsupported sample headers.")
                val length = (0..3).fold(0L) { n, i -> (n shl 8) or (data[position + i].toLong() and 255) }
                position += 4
                if (length !in 1..(size - position).toLong()) unsupported("The AVC recording has unsupported sample headers.")
                checkNal(data, position, position + length.toInt(), originalSps)
                position += length.toInt()
            }
        }
    }

    private fun checkNal(data: ByteArray, start: Int, end: Int, originalSps: ByteArray) {
        if (start >= end) return
        when (data[start].toInt() and 31) {
            7 -> {
                checkSps(data, start, end)
                if (!spsBytes(data, start, end).contentEquals(originalSps)) unsupported("The recording's video format changes and is kept in its original format.")
            }
            6 -> checkSei(data, start + 1, end)
        }
    }

    internal fun checkSei(data: ByteArray, start: Int, end: Int) {
        if (end - start !in 1..65_536) unsupported("The recording's embedded video metadata cannot be preserved safely.")
        // SEI payload lengths count RBSP bytes, not emulation-prevention bytes in the NAL.
        // Copy only this small metadata NAL; compressed picture payloads retain their reusable buffer.
        val sei = data.copyOfRange(start, end)
        val limit = NalUnitUtil.unescapeStream(sei, sei.size)
        var position = 0
        while (position < limit) {
            if (sei[position].toInt() and 255 == 0x80 && (position + 1 until limit).all { sei[it] == 0.toByte() }) return
            var type = 0
            while (position < limit && sei[position].toInt() and 255 == 255) { type += 255; position++ }
            if (position >= limit) unsupported("The recording's embedded video metadata is incomplete.")
            type += sei[position++].toInt() and 255
            if (type == 4 || type == 137 || type == 144 || type == 147) unsupported("Embedded captions or HDR metadata require keeping this recording's original video.")
            var length = 0
            while (position < limit && sei[position].toInt() and 255 == 255) { length += 255; position++ }
            if (position >= limit) unsupported("The recording's embedded video metadata is incomplete.")
            length += sei[position++].toInt() and 255
            if (length > limit - position) unsupported("The recording's embedded video metadata is incomplete.")
            position += length
        }
        unsupported("The recording's embedded video metadata is incomplete.")
    }

    private fun spsBytes(data: ByteArray, start: Int, end: Int): ByteArray {
        var limit = end
        while (limit > start && data[limit - 1] == 0.toByte()) limit--
        return data.copyOfRange(start, limit)
    }

    private fun MediaFormat.int(key: String): Int = if (containsKey(key)) runCatching { getInteger(key) }.getOrDefault(0) else 0
    private fun unsupported(reason: String): Nothing = throw Unsupported(reason)
}
