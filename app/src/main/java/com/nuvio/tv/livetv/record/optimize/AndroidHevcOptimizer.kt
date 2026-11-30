package com.nuvio.tv.livetv.record.optimize

import android.content.Context
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import android.media.metrics.LogSessionId
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.Clock
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.transformer.Composition
import androidx.media3.transformer.Codec
import androidx.media3.transformer.DefaultAssetLoaderFactory
import androidx.media3.transformer.DefaultDecoderFactory
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EncoderSelector
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.InAppFragmentedMp4Muxer
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import com.google.common.collect.ImmutableList
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/** Hardware-only export of one finalized local recording. Storage publication belongs to the caller. */
@UnstableApi
class AndroidHevcOptimizer(context: Context) {
    private val context = context.applicationContext

    fun unavailableReason(): String? = when {
        Build.VERSION.SDK_INT < 29 -> "HEVC optimization requires Android 10 or newer."
        hardwareEncoders().isEmpty() -> "This device has no supported hardware HEVC encoder."
        else -> null
    }

    suspend fun convert(source: File, output: File, onProgress: (Int) -> Unit = {}): HevcConversionResult =
        withContext(Dispatchers.IO) {
            require(source.canonicalFile != output.canonicalFile) { "The original recording must be kept separate." }
            require(source.isFile && source.length() > 0) { "The recording is unavailable." }
            require(!output.exists()) { "The conversion destination already exists." }
            unavailableReason()?.let { return@withContext HevcConversionResult.Skipped(it) }
            val inputBytes = source.length()
            val modified = source.lastModified()
            var ownedOutput = false
            var ready = false
            try {
                onProgress(0)
                val input = HevcMediaInspection.inspect(source, source = true)
                val target = HevcOptimizationPolicy.targetBitrate(input.video.bytes, input.video.durationUs)
                    ?: return@withContext HevcConversionResult.Skipped("This recording's video bitrate is already low or cannot be measured.")
                val frameRate = input.video.frameRate
                val encoder = hardwareEncoders().firstOrNull { supports(it, input, frameRate, target) }
                    ?: return@withContext HevcConversionResult.Skipped("The hardware HEVC encoder cannot preserve this recording's resolution and frame rate.")
                if (output.parentFile?.usableSpace?.let { it < inputBytes + 64L * 1024 * 1024 } != false) {
                    return@withContext HevcConversionResult.Skipped("Not enough temporary space to optimize this recording safely.")
                }
                currentCoroutineContext().ensureActive()
                if (!output.createNewFile()) throw IOException("The conversion destination could not be reserved.")
                ownedOutput = true
                val result = export(source, output, input, encoder, target, onProgress)
                currentCoroutineContext().ensureActive()
                onProgress(97)
                if (!HevcMediaInspection.fragmented(output)) return@withContext HevcConversionResult.Skipped("The converted recording's fragmented MP4 could not be verified.")
                val converted = HevcMediaInspection.inspect(output, source = false)
                val reason = HevcMediaInspection.verify(input, converted, result, encoder.name)
                if (reason != null) return@withContext HevcConversionResult.Skipped(reason)
                if (source.length() != inputBytes || source.lastModified() != modified) {
                    return@withContext HevcConversionResult.Skipped("The original recording changed while it was being optimized.")
                }
                if (!HevcOptimizationPolicy.worthwhile(inputBytes, output.length())) {
                    return@withContext HevcConversionResult.Skipped("HEVC did not make this recording meaningfully smaller.")
                }
                onProgress(100)
                ready = true
                HevcConversionResult.Ready(output.length(), converted.video.durationUs / 1_000, encoder.name)
            } catch (e: HevcMediaInspection.Unsupported) {
                HevcConversionResult.Skipped(e.message ?: "The recording cannot be optimized without losing features.")
            } finally {
                if (ownedOutput && !ready && output.exists() && !output.delete()) {
                    // Never remove the source to recover from a temporary-output cleanup failure.
                    throw IOException("The incomplete HEVC output could not be removed; the original recording is unchanged.")
                }
            }
        }

    private fun hardwareEncoders(): List<MediaCodecInfo> = if (Build.VERSION.SDK_INT < 29) emptyList() else runCatching {
        MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter {
            it.isEncoder && it.isHardwareAccelerated && !it.isSoftwareOnly &&
                it.supportedTypes.any { type -> type.equals(MimeTypes.VIDEO_H265, true) }
        }
    }.getOrDefault(emptyList())

    private fun supports(info: MediaCodecInfo, input: HevcMediaInspection.Media, rate: Double, bitrate: Int): Boolean = runCatching {
        val capabilities = info.getCapabilitiesForType(MimeTypes.VIDEO_H265)
        val video = capabilities.videoCapabilities ?: return@runCatching false
        video.areSizeAndRateSupported(input.video.width, input.video.height, rate) &&
            video.bitrateRange.contains(bitrate) &&
            capabilities.encoderCapabilities?.isBitrateModeSupported(MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR) == true
    }.getOrDefault(false)

    private suspend fun export(
        source: File,
        output: File,
        input: HevcMediaInspection.Media,
        encoder: MediaCodecInfo,
        bitrate: Int,
        onProgress: (Int) -> Unit,
    ): ExportResult = withContext(Dispatchers.Main.immediate) {
        val completed = CompletableDeferred<ExportResult>()
        val decoderFactory = DefaultDecoderFactory.Builder(context)
            .setEnableDecoderFallback(false)
            .setMediaCodecSelector { mime, secure, tunnel ->
                MediaCodecSelector.DEFAULT.getDecoderInfos(mime, secure, tunnel).filter { it.hardwareAccelerated && !it.softwareOnly }
            }.build()
        val videoEncoderFactory = DefaultEncoderFactory.Builder(context)
            .setEnableFallback(false)
            .setVideoEncoderSelector(EncoderSelector { mime ->
                if (mime == MimeTypes.VIDEO_H265) ImmutableList.of(encoder) else ImmutableList.of()
            })
            .setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder()
                .setBitrate(bitrate)
                .setiFrameIntervalSeconds(2f)
                .setEncoderPerformanceParameters(kotlin.math.ceil(input.video.frameRate).toInt(), 1)
                .build())
            .build()
        val encoderFactory = object : Codec.EncoderFactory by videoEncoderFactory {
            override fun createForAudioEncoding(format: Format, logSessionId: LogSessionId?): Codec =
                throw ExportException.createForCodec(
                    IOException("Original audio must be copied without encoding."),
                    ExportException.ERROR_CODE_ENCODING_FORMAT_UNSUPPORTED,
                    ExportException.CodecInfo(format.toString(), false, false, null),
                )
        }
        val transformer = Transformer.Builder(context)
            .setVideoMimeType(MimeTypes.VIDEO_H265)
            .setEncoderFactory(encoderFactory)
            .setAssetLoaderFactory(DefaultAssetLoaderFactory(context, decoderFactory, Clock.DEFAULT, null))
            .setMuxerFactory(InAppFragmentedMp4Muxer.Factory(2_000L))
            .setMaxDelayBetweenMuxerSamplesMs(60_000)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) { completed.complete(exportResult) }
                override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                    completed.completeExceptionally(exportException)
                }
            }).build()
        try {
            transformer.start(MediaItem.fromUri(Uri.fromFile(source)), output.absolutePath)
            val progress = ProgressHolder()
            var previous = -1
            // A two-hour recording may legitimately take several hours on a small hardware encoder.
            withTimeout(24L * 60 * 60 * 1_000) {
                while (!completed.isCompleted) {
                    currentCoroutineContext().ensureActive()
                    if (transformer.getProgress(progress) == Transformer.PROGRESS_STATE_AVAILABLE && progress.progress != previous) {
                        previous = progress.progress
                        onProgress(progress.progress.coerceIn(1, 95))
                    }
                    delay(500)
                }
                completed.await()
            }
        } finally {
            // Transformer requires its application looper. Await cancellation before deleting its file.
            withContext(NonCancellable + Dispatchers.Main.immediate) { transformer.cancel() }
            completed.cancel()
        }
    }
}
