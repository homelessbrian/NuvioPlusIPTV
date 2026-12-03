package com.nuvio.tv.livetv.player

import android.media.MediaFormat
import android.util.Log

/**
 * Amlogic boxes: an H.264 channel whose stream doesn't announce its frame rate is decoded as if
 * it were 30 fps, and interlaced 25/50 fps TV is then re-timed on that grid (a steady judder).
 * The rate the video itself declares (in its SPS) is handed to the decoder before it opens.
 * Only on Amlogic, only when the format has no frame rate, and never stops playback on a failure.
 */
internal object LiveH264Cadence {
    private const val TAG = "LiveH264Cadence"

    /** Adds the frame rate from the SPS to [format] when it's H.264 with none set. */
    fun apply(format: MediaFormat) {
        try {
            if (format.getString(MediaFormat.KEY_MIME) != "video/avc") return
            if (format.containsKey(MediaFormat.KEY_FRAME_RATE)) return
            val csd = format.getByteBuffer("csd-0") ?: return
            val copy = csd.duplicate().apply { rewind() }
            val sps = ByteArray(copy.remaining()).also { copy.get(it) }
            val fps = frameRate(sps)
            if (fps > 0f) {
                format.setFloat(MediaFormat.KEY_FRAME_RATE, fps)
                Log.i(TAG, "decoder told the video's frame rate: $fps")
            }
        } catch (t: Throwable) {
            Log.w(TAG, "frame rate not set", t)
        }
    }

    /** Frames per second an SPS declares (VUI timing), or -1 when it isn't an SPS or says none. */
    fun frameRate(data: ByteArray): Float = try { parse(data) } catch (_: RuntimeException) { -1f }

    private fun parse(data: ByteArray): Float {
        var start = 0
        while (start + 2 < data.size && data[start].toInt() == 0) start++
        if (start > 0 && data[start].toInt() == 1) start++ else start = 0
        if (start >= data.size || (data[start].toInt() and 0x1f) != 7) return -1f
        val b = Bits(data, start + 1)
        val profile = b.u(8)
        b.u(16) // constraint flags, level
        b.ue() // seq_parameter_set_id
        if (profile in HIGH_PROFILES) {
            val chroma = b.ue()
            if (chroma == 3) b.u(1)
            b.ue(); b.ue() // bit depths
            b.u(1) // qpprime_y_zero_transform_bypass_flag
            if (b.u(1) == 1) { // seq_scaling_matrix_present_flag
                val lists = if (chroma != 3) 8 else 12
                for (i in 0 until lists) if (b.u(1) == 1) skipScalingList(b, if (i < 6) 16 else 64)
            }
        }
        b.ue() // log2_max_frame_num_minus4
        when (b.ue()) { // pic_order_cnt_type
            0 -> b.ue()
            1 -> { b.u(1); b.se(); b.se(); repeat(b.ue()) { b.se() } }
        }
        b.ue() // max_num_ref_frames
        b.u(1) // gaps_in_frame_num_value_allowed_flag
        b.ue(); b.ue() // picture size
        if (b.u(1) == 0) b.u(1) // frame_mbs_only_flag, mb_adaptive_frame_field_flag
        b.u(1) // direct_8x8_inference_flag
        if (b.u(1) == 1) { b.ue(); b.ue(); b.ue(); b.ue() } // cropping
        if (b.u(1) == 0) return -1f // vui_parameters_present_flag
        if (b.u(1) == 1 && b.u(8) == 255) { b.u(16); b.u(16) } // aspect ratio
        if (b.u(1) == 1) b.u(1) // overscan
        if (b.u(1) == 1) { b.u(4); if (b.u(1) == 1) b.u(24) } // video signal type
        if (b.u(1) == 1) { b.ue(); b.ue() } // chroma location
        if (b.u(1) == 0) return -1f // timing_info_present_flag
        val unitsInTick = (b.u(16).toLong() shl 16) or b.u(16).toLong()
        val timeScale = (b.u(16).toLong() shl 16) or b.u(16).toLong()
        if (unitsInTick == 0L || timeScale == 0L) return -1f
        val fps = timeScale.toFloat() / (2f * unitsInTick)
        return if (fps in 10f..300f) fps else -1f
    }

    private val HIGH_PROFILES = setOf(100, 110, 122, 244, 44, 83, 86, 118, 128, 138, 139, 134, 135)

    private fun skipScalingList(b: Bits, size: Int) {
        var last = 8
        var next = 8
        repeat(size) {
            if (next != 0) next = (last + b.se() + 256) % 256
            if (next != 0) last = next
        }
    }

    /** Bits of a NAL unit's payload, skipping emulation-prevention bytes (00 00 03). */
    private class Bits(private val d: ByteArray, private var pos: Int) {
        private var bit = 0
        private var zeros = 0

        private fun next(): Int {
            if (bit == 0 && zeros >= 2 && pos < d.size && d[pos].toInt() == 3) { pos++; zeros = 0 }
            if (pos >= d.size) throw IllegalStateException("end of SPS")
            val v = (d[pos].toInt() shr (7 - bit)) and 1
            if (++bit == 8) {
                zeros = if (d[pos].toInt() == 0) zeros + 1 else 0
                bit = 0
                pos++
            }
            return v
        }

        fun u(n: Int): Int { var v = 0; repeat(n) { v = (v shl 1) or next() }; return v }

        fun ue(): Int {
            var z = 0
            while (next() == 0) if (++z > 31) throw IllegalStateException("bad exp-golomb")
            return (1 shl z) - 1 + u(z)
        }

        fun se(): Int { val k = ue(); return if (k and 1 == 1) (k + 1) / 2 else -(k / 2) }
    }
}
