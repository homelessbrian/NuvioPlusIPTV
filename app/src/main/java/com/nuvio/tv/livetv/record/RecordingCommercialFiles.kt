package com.nuvio.tv.livetv.record

import android.content.Context
import java.io.ByteArrayOutputStream
import java.io.File

/** Called on an IO dispatcher once when a finished recording opens with commercial skipping on. */
internal fun recordingCommercialBreaks(context: Context, recording: LiveTvRecording, playlist: File): List<CommercialBreak> {
    if (recording.status != RecordingStatus.DONE) return emptyList()
    val dir = playlist.parentFile ?: return emptyList()
    val durationMs = (recording.durationSec * 1000).toLong()
    return commercialSidecarBreaks(context, dir, durationMs)
        ?: RecordingCommercials.playbackBreaks(playlist, recording.detectedCommercials, durationMs)
}

/** A usable external EDL overrides both provider cues and on-device detection. */
internal fun commercialSidecarBreaks(context: Context, dir: File, durationMs: Long): List<CommercialBreak>? {
    val limit = RecordingCommercials.MAX_EDL_BYTES.toLong()
    val edl = runCatching {
        // A Comskip EDL times one media file. Multi-part EDLs would need each part's time offset.
        val file = JoinIndex.read(dir)?.files?.singleOrNull()?.takeIf { it.done } ?: return@runCatching null
        if (!file.path.endsWith(".ts", ignoreCase = true)) return@runCatching null
        val path = RecordingCommercials.sidecarName(file.path)
        if (path.split('/', '\\').any { it.isBlank() || it == ".." || it == "." }) return@runCatching null
        if (file.onNetwork) {
            val share = NetworkFolderStore.folder(context) ?: return@runCatching null
            if (NetworkMarker.folder(dir) != share.config.label) return@runCatching null
            val size = share.size(path)?.takeIf { it in 1..limit } ?: return@runCatching null
            val buffer = ByteArrayOutputStream(size.toInt())
            share.read(path, 0L, size, buffer)
            if (buffer.size().toLong() == size) buffer.toString("UTF-8") else null
        } else {
            val sidecar = File(dir, path)
            if (sidecar.canonicalFile.parentFile != dir.canonicalFile || sidecar.length() !in 1..limit) return@runCatching null
            java.io.DataInputStream(sidecar.inputStream().buffered()).use { input ->
                val bytes = ByteArray(sidecar.length().coerceAtMost(limit).toInt())
                input.readFully(bytes)
                if (input.read() == -1) bytes.toString(Charsets.UTF_8) else null
            }
        }
    }.getOrNull()
    return edl?.let { RecordingCommercials.edl(it, durationMs) }?.takeIf { it.isNotEmpty() }
}
