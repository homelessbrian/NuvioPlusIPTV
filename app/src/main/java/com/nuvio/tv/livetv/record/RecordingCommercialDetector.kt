package com.nuvio.tv.livetv.record

import android.content.Context
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import android.system.Os
import android.system.OsConstants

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
        // Live streams drop and repeat frames, so the frame count runs a little off the saved
        // length. A scan that stopped well short of the end (a cut-off read) is still refused.
        check(rate > 0 && frames > 0 && durationMs > 0 &&
            scannedMs >= durationMs - maxOf(30_000.0, durationMs * 0.05) &&
            scannedMs <= durationMs * 1.25 + 30_000) {
            "Scan duration does not match the recording (read ${(scannedMs / 60_000).toInt()} min of ${durationMs / 60_000} min)"
        }
        val breaks = RecordingCommercials.edl(edl, durationMs)
        if (breaks.sumOf { it.endMs - it.startMs } > durationMs * 0.65) return ""
        // Very short black transitions at the credits can look like a full break to Comskip.
        val retained = breaks.filter { it.endMs - it.startMs >= 5_000 }
        return if (retained.isNotEmpty() && retained.size == breaks.size) edl else
            retained.joinToString("\n") { "${it.startMs / 1000.0}\t${it.endMs / 1000.0}\t0" }
    }

    /** What went wrong with a try, in plain words for the app's log. */
    internal fun plainReason(e: Throwable): String {
        val m = e.message.orEmpty()
        return when {
            e is Dropped -> "it was paused and the TV ran low on memory"
            m.startsWith("Commercial scan timed out") -> "it ran out of time"
            m.startsWith("Commercial detector exited with code ") -> {
                val code = m.removePrefix("Commercial detector exited with code ").substringBefore(' ').toIntOrNull()
                when {
                    code == 137 || code == 9 -> "Android shut the commercial finder down (usually to free memory)"
                    code == 139 || code == 134 || code == 11 || code == 6 -> "the commercial finder crashed (code $code)"
                    else -> "the commercial finder stopped with an error (code $code)"
                }
            }
            m.startsWith("Incomplete commercial scan") -> "the commercial finder didn't finish reading the recording"
            m.startsWith("Scan duration does not match") -> "the commercial finder's length didn't match the recording, " + m.substringAfter('(').removeSuffix(")")
            m.startsWith("On-device commercial detector unavailable") -> "the commercial finder is missing from this build"
            m.contains("unfinished") || m.contains("Non-local") -> "the recording's files aren't complete"
            else -> "${e.javaClass.simpleName}${if (m.isNotEmpty()) ": $m" else ""}"
        }
    }

    /** The system ran short of memory while the check was paused: it's dropped and starts again later. */
    class Dropped : IOException("Paused commercial scan dropped to free memory")

    /**
     * Decoding threads: most of the box (the check only runs while nothing plays), one core left
     * free. Each thread holds frames, so small-memory boxes use fewer.
     */
    internal fun threads(context: Context): Int {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager
        val small = am == null || am.isLowRamDevice || am.memoryClass <= 192
        return (Runtime.getRuntime().availableProcessors() - 1).coerceIn(1, if (small) 2 else 4)
    }

    /** The detector's own report of how far it has decoded: "<frames> <fps> <phase>". */
    internal fun progress(text: String, durationMs: Long): CommercialScanProgress? {
        val parts = text.trim().split(' ')
        val frames = parts.getOrNull(0)?.toLongOrNull() ?: return null
        val fps = parts.getOrNull(1)?.toDoubleOrNull() ?: return null
        // 1.0 is the detector's value before it has read the video's frame rate.
        if (!fps.isFinite() || fps <= 1.0 || frames < 0 || durationMs <= 0) return null
        return when (parts.getOrNull(2)) {
            "logo" -> CommercialScanProgress.LearningLogo((frames / fps).toLong())
            // A report left behind by an earlier build has no phase field.
            "scan", null -> CommercialScanProgress.Scanning((frames * 1000.0 / fps / durationMs).toFloat().coerceIn(0f, 0.99f))
            else -> null
        }
    }

    /**
     * A check that was under way when the app last closed leaves its scratch folder behind:
     * "<title>" and how far it had got, or null. Read before the next check clears it.
     */
    internal fun leftover(context: Context): Pair<String, Float?>? = runCatching {
        val work = File(context.cacheDir, "dvr-comskip")
        val about = File(work, "for").takeIf { it.isFile }?.readLines() ?: return null
        val title = about.getOrNull(0)?.takeIf { it.isNotBlank() } ?: return null
        val durationMs = about.getOrNull(1)?.toLongOrNull() ?: 0L
        val last = runCatching { progress(File(work, "progress").readText(), durationMs) }.getOrNull()
        title to (last as? CommercialScanProgress.Scanning)?.fraction
    }.getOrNull()

    private fun signal(pid: Int, sig: Int): Boolean = pid > 0 && runCatching { Os.kill(pid, sig) }.isSuccess

    /**
     * [paused] true stops the detector where it is (nothing is lost) and false lets it carry on,
     * so playback and recording get the box to themselves without the check starting over.
     */
    suspend fun scan(context: Context, recording: LiveTvRecording, paused: StateFlow<Boolean>, onProgress: (CommercialScanProgress) -> Unit): String = withContext(Dispatchers.IO) {
        val dir = File(recording.dir)
        validatePlaylist(File(dir, "index.m3u8"))
        val binary = File(context.applicationInfo.nativeLibraryDir, "libnuvio_comskip.so")
        check(binary.canExecute()) { "On-device commercial detector unavailable" }
        // Only one scan runs at a time. Clear private scratch left after a process death.
        val work = File(context.cacheDir, "dvr-comskip")
        check(work.deleteRecursively() && work.mkdirs())
        try {
            File(work, "for").writeText("${recording.title.replace('\n', ' ')}\n${(recording.durationSec * 1000).toLong()}\n")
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
            val durationMs = (recording.durationSec * 1000).toLong()
            val child = ProcessBuilder(binary.absolutePath, "--threads=${threads(context)}", "--ini=comskip.ini", "--output=.", input)
                .directory(work).redirectErrorStream(true).apply {
                    environment()["LD_LIBRARY_PATH"] = context.applicationInfo.nativeLibraryDir
                }.start()
            // Keep reading what the detector prints, so a full pipe can never hold it up.
            val drain = Thread {
                runCatching { child.inputStream.bufferedReader().use { r -> while (r.readLine() != null) Unit } }
            }.apply { isDaemon = true; start() }
            var pid = 0
            var stopped = false
            // A paused detector still holds its memory: give it up if the system runs short.
            val memoryLow = java.util.concurrent.atomic.AtomicBoolean(false)
            val trim = object : android.content.ComponentCallbacks2 {
                override fun onTrimMemory(level: Int) {
                    // Running low / critical, or the app's own memory wanted back (not just leaving the screen).
                    if (level == android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
                        level == android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ||
                        level >= android.content.ComponentCallbacks2.TRIM_MEMORY_MODERATE) memoryLow.set(true)
                }
                override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {}
                @Deprecated("Deprecated in Java")
                override fun onLowMemory() { memoryLow.set(true) }
            }
            context.applicationContext.registerComponentCallbacks(trim)
            try {
                // Only time spent decoding counts: a pause doesn't use up the time allowed.
                val budgetMs = (recording.durationSec * 3000).toLong().coerceIn(300_000L, 24 * 3600_000L)
                var ranMs = 0L
                var last = android.os.SystemClock.elapsedRealtime()
                val pidFile = File(work, "pid")
                val progressFile = File(work, "progress")
                child.outputStream.close()
                var exit: Int?
                do {
                    currentCoroutineContext().ensureActive()
                    val now = android.os.SystemClock.elapsedRealtime()
                    if (!stopped) ranMs += now - last
                    last = now
                    check(ranMs < budgetMs) { "Commercial scan timed out" }
                    if (stopped && memoryLow.get()) throw Dropped()
                    if (!stopped) memoryLow.set(false)
                    exit = try { child.exitValue() } catch (_: IllegalThreadStateException) { null }
                    if (exit == null) {
                        if (pid <= 0) pid = runCatching { pidFile.readText().trim().toInt() }.getOrDefault(0)
                        val pause = paused.value
                        if (pause != stopped && signal(pid, if (pause) OsConstants.SIGSTOP else OsConstants.SIGCONT)) stopped = pause
                        if (!stopped) runCatching { progress(progressFile.readText(), durationMs) }.getOrNull()?.let(onProgress)
                        delay(if (stopped) 200 else 500)
                    }
                } while (exit == null)
                check(exit == 0 || exit == 1) { "Commercial detector exited with code $exit" }
            } finally {
                context.applicationContext.unregisterComponentCallbacks(trim)
                withContext(NonCancellable) {
                    // A stopped detector only acts on a plain stop request once it's let go.
                    if (stopped) signal(pid, OsConstants.SIGCONT)
                    if (Build.VERSION.SDK_INT >= 26) child.destroyForcibly() else child.destroy()
                    child.waitFor()
                    drain.join(2_000)
                    child.inputStream.close()
                    child.errorStream.close()
                }
            }
            val summary = File(work, "$name.txt").useLines { it.firstOrNull().orEmpty() }
            val edl = File(work, "$name.edl")
            check(edl.length() <= RecordingCommercials.MAX_EDL_BYTES)
            verifiedEdl(summary, if (edl.isFile) edl.readText() else "", durationMs).also {
                onProgress(CommercialScanProgress.Scanning(1f))
            }
        } finally {
            work.deleteRecursively()
        }
    }
}
