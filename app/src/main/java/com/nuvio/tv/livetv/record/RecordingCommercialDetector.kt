package com.nuvio.tv.livetv.record

import android.content.Context
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import kotlin.math.abs

/** Run Comskip on a finished recording and keep its recording-relative markers. */
internal object RecordingCommercialDetector {
    private val localName = Regex("""[A-Za-z0-9_-][A-Za-z0-9._-]*""")
    private val uriAttribute = Regex("""\bURI="([^"]*)"""", RegexOption.IGNORE_CASE)
    private val report = Regex("""FILE PROCESSING COMPLETE\s+(\d+) FRAMES AT\s+(\d+)""")

    internal fun validatePlaylist(playlist: File, visited: MutableSet<File> = mutableSetOf()) {
        if (!visited.add(playlist)) return
        require(visited.size <= 8 && playlist.isFile)
        var master = false
        var ended = false
        val children = mutableSetOf<String>()
        fun local(name: String) {
            require(localName.matches(name) && !name.contains("..")) { "Non-local recording reference" }
            if (name.endsWith(".m3u8")) children += name
        }
        playlist.forEachLine { raw ->
            val line = raw.trim()
            if (line.startsWith("#EXT-X-STREAM-INF:")) master = true
            if (line == "#EXT-X-ENDLIST") ended = true
            if (line.isNotEmpty() && !line.startsWith('#')) local(line)
            else if (line.contains("URI=", ignoreCase = true)) {
                val fields = uriAttribute.findAll(line).toList()
                require(fields.isNotEmpty() && !uriAttribute.replace(line, "").contains("URI=", ignoreCase = true))
                fields.forEach { local(it.groupValues[1]) }
            }
        }
        require(ended || (master && children.isNotEmpty())) { "Recording playlist is unfinished" }
        children.forEach { validatePlaylist(File(playlist.parentFile, it), visited) }
    }

    /** Refuse an incomplete scan or a heuristic result that would skip most of the show. */
    internal fun verifiedEdl(summary: String, edl: String, durationMs: Long): String {
        val counts = report.matchEntire(summary.trim()) ?: throw IOException("Incomplete commercial scan")
        val frames = counts.groupValues[1].toDouble()
        val rate = counts.groupValues[2].toDouble() / 100
        val scannedMs = frames * 1000 / rate
        check(rate > 0 && frames > 0 && durationMs > 0 && abs(scannedMs - durationMs) <= maxOf(5_000.0, durationMs * 0.02)) {
            "Scan duration does not match the recording"
        }
        val breaks = RecordingCommercials.edl(edl, durationMs)
        if (breaks.sumOf { it.endMs - it.startMs } > durationMs * 0.65) return ""
        // Very short black transitions at the credits can look like a full break to Comskip.
        val retained = breaks.filter { it.endMs - it.startMs >= 5_000 }
        return if (retained.isNotEmpty() && retained.size == breaks.size) edl else
            retained.joinToString("\n") { "${it.startMs / 1000.0}\t${it.endMs / 1000.0}\t0" }
    }

    suspend fun scan(context: Context, recording: LiveTvRecording): String = withContext(Dispatchers.IO) {
        val dir = File(recording.dir)
        validatePlaylist(File(dir, "index.m3u8"))
        val binary = File(context.applicationInfo.nativeLibraryDir, "libnuvio_comskip.so")
        check(binary.canExecute()) { "On-device commercial detector unavailable" }
        // Only one scan runs at a time. Clear private scratch left after a process death.
        val work = File(context.cacheDir, "dvr-comskip")
        check(work.deleteRecursively() && work.mkdirs())
        try {
            File(work, "comskip.ini").writeText("output_edl=1\nedl_skip_field=0\nedl_offset=0\noutput_default=1\nverbose=0\n")
            // Read finalized local/USB media directly. Virtual pieces and SMB use the DVR server.
            val joined = JoinIndex.read(dir)
            val single = joined?.files?.singleOrNull()?.takeIf { it.done && !it.onNetwork }?.let {
                File(dir, it.path).takeIf { f -> f.isFile && f.extension.equals("ts", true) && f.canonicalFile.parentFile == dir.canonicalFile }
            }
            val local = (single ?: File(dir, "index.m3u8").takeIf {
                joined?.mode != JoinIndex.Mode.JOIN && !NetworkFolderStore.isNetworkDir(dir)
            })?.takeIf { it.absolutePath.toByteArray().size < 180 }
            val input = local?.absolutePath ?: LiveTvRecordingServer.urlFor(recording.id, dir)
            val name = local?.nameWithoutExtension ?: "index"
            val child = ProcessBuilder(binary.absolutePath, "--threads=1", "--playnice", "--ini=comskip.ini", "--output=.", input)
                .directory(work).redirectErrorStream(true).apply {
                    environment()["LD_LIBRARY_PATH"] = context.applicationInfo.nativeLibraryDir
                }.start()
            try {
                val started = android.os.SystemClock.elapsedRealtime()
                val budgetMs = (recording.durationSec * 3000).toLong().coerceIn(300_000L, 24 * 3600_000L)
                child.outputStream.close()
                var exit: Int?
                do {
                    currentCoroutineContext().ensureActive()
                    check(android.os.SystemClock.elapsedRealtime() - started < budgetMs) { "Commercial scan timed out" }
                    exit = try { child.exitValue() } catch (_: IllegalThreadStateException) { null }
                    if (exit == null) delay(300)
                } while (exit == null)
                check(exit == 0 || exit == 1) { "Commercial detector exited with code $exit" }
            } finally {
                withContext(NonCancellable) {
                    if (Build.VERSION.SDK_INT >= 26) child.destroyForcibly() else child.destroy()
                    child.waitFor()
                    child.inputStream.close()
                    child.errorStream.close()
                }
            }
            val summary = File(work, "$name.txt").useLines { it.firstOrNull().orEmpty() }
            val edl = File(work, "$name.edl")
            check(edl.length() <= RecordingCommercials.MAX_EDL_BYTES)
            verifiedEdl(summary, if (edl.isFile) edl.readText() else "", (recording.durationSec * 1000).toLong())
        } finally {
            work.deleteRecursively()
        }
    }
}
