package com.nuvio.tv.ui.screens.player.openings

import com.nuvio.tv.openings.SoundPrints
import com.nuvio.tv.ui.screens.player.audiosync.PcmAnalyzer
import com.nuvio.tv.ui.screens.player.audiosync.ResampleKernel
import kotlin.math.abs
import kotlin.math.floor

/** Hands on decoded sound at the rate its fingerprint is made of. */
internal class SoundResampler(private val onSound: (samples: FloatArray, count: Int, seconds: Double) -> Unit) : PcmAnalyzer {
    private var isRunning = false
    private var startUs = 0L
    private var received = 0L
    private var rate = 0
    private var kernel: ResampleKernel? = null
    private var history = FloatArray(0)
    private var historyLength = 0
    private var historyStart = 0L
    private var nextOutput = 0.0
    private var made = 0L
    private val chunk = FloatArray(SoundPrints.SAMPLE_RATE / 10)

    override var starts = 0L
        private set
    override val lastStartReason get() = "sound begins or jumps"

    override fun reset() {
        isRunning = false
    }

    override fun accept(samples: FloatArray, count: Int, sampleRate: Int, timeUs: Long) {
        if (count <= 0 || sampleRate <= 0) return
        if (!isRunning || sampleRate != rate || abs(startUs + received * 1_000_000 / rate - timeUs) > JUMP_US) begin(sampleRate, timeUs)
        if (history.size < historyLength + count) history = history.copyOf(maxOf(historyLength + count, history.size * 2, 8_192))
        samples.copyInto(history, historyLength, 0, count)
        historyLength += count
        received += count
        resample()
    }

    private fun begin(sampleRate: Int, timeUs: Long) {
        starts++
        if (rate != sampleRate || kernel == null) kernel = ResampleKernel.create(sampleRate, SoundPrints.SAMPLE_RATE)
        rate = sampleRate
        startUs = timeUs
        received = 0
        historyLength = 0
        historyStart = 0
        nextOutput = 0.0
        made = 0
        isRunning = true
    }

    private fun resample() {
        val kernel = kernel ?: return
        val step = rate.toDouble() / SoundPrints.SAMPLE_RATE
        var filled = 0
        fun handOn() {
            if (filled == 0) return
            onSound(chunk, filled, startUs / 1e6 + made.toDouble() / SoundPrints.SAMPLE_RATE)
            made += filled
            filled = 0
        }
        while (floor(nextOutput).toLong() + kernel.halfWidth < historyStart + historyLength) {
            chunk[filled++] = kernel.interpolate(history, historyStart, historyLength, nextOutput)
            nextOutput += step
            if (filled == chunk.size) handOn()
        }
        handOn()
        val drop = (floor(nextOutput).toLong() - kernel.halfWidth - 1 - historyStart).coerceIn(0L, historyLength.toLong()).toInt()
        if (drop > 0) {
            history.copyInto(history, 0, drop, historyLength)
            historyLength -= drop
            historyStart += drop
        }
    }

    private companion object {
        const val JUMP_US = 40_000L
    }
}
