package com.nuvio.tv.livetv.ondemand

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import com.nuvio.tv.R
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer

/**
 * Puts a NuTube video's picture file and sound file (YouTube keeps them apart) into one MP4, without changing
 * either: the samples are copied over as they are, in time order, so it takes about as long as copying the file.
 */
internal object VodVideoMux {
    /** Biggest picture or sound sample read at once when the file doesn't say. */
    private const val MIN_BUFFER = 2 * 1024 * 1024

    fun join(context: Context, files: VodDownloadFiles, video: Uri, audio: Uri, part: Uri, check: () -> Unit) {
        val direct = files.muxerInto(part)
        if (direct != null) {
            val (muxer, closeAfter) = direct
            try { write(files, video, audio, muxer, check) } finally { runCatching { closeAfter?.close() } }
            return
        }
        // A network folder (or a picker folder on Android 7) can't be written in place: join it on this device, then copy it over.
        val dir = File(context.noBackupFilesDir, "video-join").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val local = File(dir, "join.mp4")
        try {
            write(files, video, audio, MediaMuxer(local.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4), check)
            check()
            files.output(part).use { out -> local.inputStream().use { it.copyTo(out, 256 * 1024) } }
        } finally {
            local.delete()
        }
    }

    private fun write(files: VodDownloadFiles, videoUri: Uri, audioUri: Uri, muxer: MediaMuxer, check: () -> Unit) {
        val video = MediaExtractor()
        val audio = MediaExtractor()
        val toClose = mutableListOf<Closeable>()
        try {
            toClose += files.openForExtractor(videoUri, video)
            toClose += files.openForExtractor(audioUri, audio)
            val v = firstTrack(video, "video/") ?: throw VodDownloadError(R.string.iptv_od_err_no_video)
            val a = firstTrack(audio, "audio/") ?: throw VodDownloadError(R.string.nutube_dl_err_sound)
            video.selectTrack(v)
            audio.selectTrack(a)
            val videoFormat = video.getTrackFormat(v)
            val audioFormat = audio.getTrackFormat(a)
            val outVideo = muxer.addTrack(videoFormat)
            val outAudio = muxer.addTrack(audioFormat)
            val buffer = ByteBuffer.allocateDirect(maxOf(MIN_BUFFER, maxInput(videoFormat), maxInput(audioFormat)))
            val info = MediaCodec.BufferInfo()
            muxer.start()
            var videoDone = false
            var audioDone = false
            var samples = 0
            while (!videoDone || !audioDone) {
                if (++samples % 256 == 0) check()
                val videoTime = if (videoDone) Long.MAX_VALUE else video.sampleTime
                val audioTime = if (audioDone) Long.MAX_VALUE else audio.sampleTime
                if (!videoDone && videoTime < 0) { videoDone = true; continue }
                if (!audioDone && audioTime < 0) { audioDone = true; continue }
                val takeVideo = videoTime <= audioTime
                val from = if (takeVideo) video else audio
                if (from.sampleFlags and MediaExtractor.SAMPLE_FLAG_ENCRYPTED != 0) throw VodDownloadError(R.string.iptv_od_err_protected)
                buffer.clear()
                val size = from.readSampleData(buffer, 0)
                if (size < 0) {
                    if (takeVideo) videoDone = true else audioDone = true
                    continue
                }
                val flags = if (from.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
                info.set(0, size, from.sampleTime, flags)
                muxer.writeSampleData(if (takeVideo) outVideo else outAudio, buffer, info)
                from.advance()
            }
            check()
            muxer.stop()
        } catch (e: VodDownloadError) {
            throw e
        } catch (e: IOException) {
            throw e
        } catch (e: IllegalStateException) {
            // MediaMuxer refuses tracks it can't hold, or a stop with nothing written.
            throw VodDownloadError(R.string.iptv_od_err_verify)
        } finally {
            runCatching { muxer.release() }
            video.release()
            audio.release()
            toClose.forEach { runCatching { it.close() } }
        }
    }

    private fun firstTrack(extractor: MediaExtractor, kind: String): Int? =
        (0 until extractor.trackCount).firstOrNull { extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith(kind) == true }

    private fun maxInput(format: MediaFormat): Int =
        if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE) else 0
}
