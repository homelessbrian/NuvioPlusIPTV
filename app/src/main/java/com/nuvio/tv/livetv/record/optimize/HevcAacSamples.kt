package com.nuvio.tv.livetv.record.optimize

import java.security.MessageDigest
import kotlin.math.abs

/** Compare AAC access units, independent of the container's extractor-buffer grouping. */
internal class HevcAacSamples private constructor(
    private val sampleRate: Int,
    private val frequencyIndex: Int,
    private val channelConfig: Int,
    private val adts: Boolean,
) {
    class Invalid : Exception()
    data class Result(val samples: Long, val bytes: Long, val startUs: Long, val durationUs: Long, val digest: ByteArray)

    private val hash = MessageDigest.getInstance("SHA-256")
    private val sizeBytes = ByteArray(4)
    private var count = 0L
    private var bytes = 0L
    private var first = Long.MAX_VALUE
    private var end = Long.MIN_VALUE
    private var previous: Long? = null

    fun add(timeUs: Long, data: ByteArray, size: Int) {
        if (timeUs < 0 || size !in 1..data.size || previous?.let { abs(timeUs - it) > 1_000_000L } == true) throw Invalid()
        previous = timeUs
        if (!adts) {
            // MP4 samples are already raw AAC. Their payload can itself resemble an ADTS header.
            unit(timeUs, timeUs + offsetUs(1), data, 0, size)
            return
        }
        var position = 0
        var units = 0
        while (position < size) {
            if (size - position < 7 || data.u(position) != 255 || data.u(position + 1) and 0xf6 != 0xf0) throw Invalid()
            val header = if (data.u(position + 1) and 1 == 1) 7 else 9
            val profile = (data.u(position + 2) ushr 6) + 1
            val frequency = data.u(position + 2) ushr 2 and 15
            val channels = (data.u(position + 2) and 1) * 4 + (data.u(position + 3) ushr 6)
            val length = (data.u(position + 3) and 3) * 2048 + data.u(position + 4) * 8 + (data.u(position + 5) ushr 5)
            // Multiple raw-data blocks have additional boundaries/CRC fields; never guess them.
            if (profile != 2 || frequency != frequencyIndex || channels != channelConfig ||
                data.u(position + 6) and 3 != 0 || length <= header || length > size - position) throw Invalid()
            unit(timeUs + offsetUs(units), timeUs + offsetUs(units + 1), data, position + header, length - header)
            position += length
            units++
        }
    }

    fun finish(): Result {
        if (count == 0L || end <= first) throw Invalid()
        return Result(count, bytes, first, end - first, hash.digest())
    }

    private fun offsetUs(units: Int): Long = units * 1_024_000_000L / sampleRate

    private fun unit(startUs: Long, endUs: Long, data: ByteArray, offset: Int, size: Int) {
        first = minOf(first, startUs)
        end = maxOf(end, endUs)
        count++
        bytes += size
        for (i in 0..3) sizeBytes[i] = (size ushr (24 - i * 8)).toByte()
        hash.update(sizeBytes)
        hash.update(data, offset, size)
    }

    companion object {
        private val rates = intArrayOf(96_000, 88_200, 64_000, 48_000, 44_100, 32_000, 24_000, 22_050, 16_000, 12_000, 11_025, 8_000, 7_350)
        private val channelCounts = intArrayOf(0, 1, 2, 3, 4, 5, 6, 8)

        fun create(config: ByteArray, sampleRate: Int, channels: Int, adts: Boolean): HevcAacSamples {
            // Only a proven AAC-LC/1024-sample clock is supported. SBR, PCE, extensions and
            // 960-sample frames need different timing and are kept in their original format.
            if (config.size != 2 || config.u(0) ushr 3 != 2 || config.u(1) and 7 != 0) throw Invalid()
            val frequency = (config.u(0) and 7) * 2 + (config.u(1) ushr 7)
            val channelConfig = config.u(1) ushr 3 and 15
            if (frequency !in rates.indices || rates[frequency] != sampleRate || channelConfig !in 1..7 ||
                channelCounts[channelConfig] != channels) throw Invalid()
            return HevcAacSamples(sampleRate, frequency, channelConfig, adts)
        }

        private fun ByteArray.u(index: Int): Int = this[index].toInt() and 255
    }
}
