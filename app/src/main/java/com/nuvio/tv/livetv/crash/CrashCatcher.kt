package com.nuvio.tv.livetv.crash

import com.nuvio.tv.livetv.inAppLanguage
import android.app.Activity
import android.app.ActivityManager
import android.app.Application
import android.app.ApplicationExitInfo
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.util.AtomicFile
import android.util.Log
import com.nuvio.tv.BuildConfig
import com.nuvio.tv.R
import com.nuvio.tv.core.player.MovieStartupTrace
import java.io.File
import java.lang.ref.WeakReference
import kotlin.system.exitProcess

/**
 * Shows crashes on screen instead of just closing the app, so they can be reported without a
 * computer. Installed by [CrashCatcherInitProvider] before anything else in the app starts.
 *
 * Three kinds of problems are reported:
 *  - app crashes (caught here, shown straight away),
 *  - the app freezing (noticed by a watchdog, shown next time the app opens),
 *  - the app being closed by Android for any other reason, such as running out of memory or a
 *    crash in native code (read from Android's own record on Android 11 and newer, shown next
 *    time the app opens).
 */
object CrashCatcher {
    private const val TAG = "LiveTvCrashCatcher"
    private const val FILE_NAME = "last_crash.txt"
    private const val FREEZE_FILE = "pending_freeze.txt"
    private const val BUSY_FILE = "busy_report.txt"
    private const val SLOW_START_FILE = "slow_movie_startup.txt"
    private const val RECOVERED_FILE = "recovered_movie_freeze.txt"
    internal const val SLOW_START_HEADING = "SAVED SLOW MOVIE START"
    internal const val RECOVERED_HEADING = "RECOVERED MOVIE STARTUP FREEZE"
    private val startupFileLock = Any()
    private const val PREFS = "livetv_crash_catcher"
    private const val KEY_EXIT_SEEN = "exit_seen_at"
    private const val KEY_SELF_KILL = "self_kill_at"
    const val EXTRA_REPORT = "report"

    private val main = Handler(Looper.getMainLooper())
    @Volatile private var resumed: WeakReference<Activity>? = null
    @Volatile private var pendingReport: String? = null

    fun install(context: Context) {
        val app = context.applicationContext
        appContext = app
        // Before the report below is put together: it reads the last run's samples.
        MemorySamples.start(app)
        // Reports from last time (freeze, or Android closing the app) are put together off the
        // main thread and saved. Nothing pops up: the report waits in Settings › Live TV ›
        // Help › Crash report, for when someone is asked to send it.
        Thread({
            runCatching {
                val parts = mutableListOf<String>()
                val frozen = File(app.filesDir, FREEZE_FILE)
                if (frozen.exists()) {
                    // A crash saved after the freeze began is what actually closed the app: keep
                    // it on top. (This used to be overwritten by the freeze note, which hid the
                    // real error.)
                    val crash = File(app.filesDir, FILE_NAME)
                    if (crash.exists() && crash.lastModified() >= frozen.lastModified() - 2_000) {
                        runCatching { crash.readText() }.getOrNull()?.takeIf { it.isNotBlank() }?.let {
                            parts += it.trimEnd()
                            parts += "BEFORE THAT CRASH:"
                        }
                    }
                    parts += frozen.readText()
                    frozen.delete()
                }
                val exit = exitReport(app)
                exit?.let { parts += it }
                // Android 10 and older keep no record of why the app closed; a crash in native
                // code (video decoder, MPV, VLC) still leaves its last lines in the app's log.
                if (exit == null && Build.VERSION.SDK_INT < Build.VERSION_CODES.R) olderNativeCrashReport(app)?.let { parts += it }
                if (parts.isNotEmpty()) {
                    val report = parts.joinToString("\n\n")
                    File(app.filesDir, FILE_NAME).writeText(report)
                    Log.e(TAG, report)
                }
            }
        }, "CrashCatcherStart").apply { isDaemon = true }.start()

        startFreezeWatchdog(app)
        startBusyWatch(app)

        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                val report = buildReport(thread, error)
                val file = File(app.filesDir, FILE_NAME)
                // Saved for Settings › Live TV › Help › Crash report (no screen pops up).
                runCatching { file.writeText(report) }
                Log.e(TAG, report)
                runCatching {
                    app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                        .putLong(KEY_SELF_KILL, System.currentTimeMillis()).commit()
                }
                Process.killProcess(Process.myPid())
                exitProcess(10)
            } catch (t: Throwable) {
                previous?.uncaughtException(thread, error)
            }
        }
    }

    /** Keeps track of the app's screen that is showing, so a report can be opened over it. */
    private object Tracker : Application.ActivityLifecycleCallbacks {
        override fun onActivityResumed(activity: Activity) {
            if (activity is CrashReportActivity) return
            resumed = WeakReference(activity)
            showPending()
        }
        override fun onActivityPaused(activity: Activity) {
            if (resumed?.get() === activity) resumed = null
        }
        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
        override fun onActivityStarted(activity: Activity) {}
        override fun onActivityStopped(activity: Activity) {}
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
        override fun onActivityDestroyed(activity: Activity) {}
    }

    /** Opens a waiting report, 2 seconds after the app's screen is up (main thread only). */
    private fun showPending() {
        if (pendingReport == null || resumed?.get() == null) return
        main.postDelayed({
            val activity = resumed?.get() ?: return@postDelayed
            val report = pendingReport ?: return@postDelayed
            if (activity.isFinishing || activity.isDestroyed) return@postDelayed
            pendingReport = null
            runCatching {
                activity.startActivity(Intent(activity, CrashReportActivity::class.java).putExtra(EXTRA_REPORT, report))
            }
        }, 2_000)
    }

    /** Opens the last saved crash or freeze report (developer tools in Live TV settings). */
    fun openLastReport(context: Context) {
        runCatching {
            context.startActivity(
                Intent(context, CrashReportActivity::class.java)
                    .putExtra(EXTRA_REPORT, lastReport(context) ?: context.inAppLanguage().getString(R.string.iptv_crash_no_report_saved))
                    .apply { if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
            )
        }
    }

    fun lastReport(context: Context): String? {
        val crashFile = File(context.filesDir, FILE_NAME)
        val crash = runCatching { crashFile.takeIf { it.exists() }?.readText()?.trimEnd()?.ifBlank { null } }.getOrNull()
        val slowFile = File(context.filesDir, SLOW_START_FILE)
        val recoveredFile = File(context.filesDir, RECOVERED_FILE)
        fun storedStartup(file: File): String? = runCatching {
            synchronized(startupFileLock) { AtomicFile(file).openRead().bufferedReader().use { it.readText() }.trimEnd().ifBlank { null } }
        }.getOrNull()
        val slow = storedStartup(slowFile)
        val recovered = storedStartup(recoveredFile)
        val busy = runCatching {
            val file = File(context.filesDir, BUSY_FILE).takeIf { it.exists() } ?: return@runCatching null
            val report = file.readText().trimEnd().ifBlank { return@runCatching null }
            // Older snapshots have no date inside them. Keep them, but don't imply that a saved
            // CPU sample came from the same run as the crash or freeze displayed above it.
            val savedAt = file.lastModified().takeIf { it > 0L }?.let { reportTime(it) } ?: "unknown"
            "SAVED CPU SNAPSHOT (file last saved: $savedAt)\n" +
                "This snapshot may be from a different app run than any crash or freeze report.\n\n$report"
        }.getOrNull()
        // The latest movie incident may be the one the viewer reopened this report to share.
        val incidents = listOfNotNull(crash?.let { crashFile to it }, recovered?.let { recoveredFile to it }, slow?.let { slowFile to it })
            .sortedByDescending { it.first.lastModified() }
            .mapIndexed { index, (file, report) ->
                if (index > 0 && file == crashFile) "PREVIOUS SAVED CRASH OR FREEZE\n$report" else report
            }
        return (incidents + listOfNotNull(busy))
            .joinToString("\n\n────────\n\n").ifBlank { null }
    }

    private fun saveSlowStart(app: Context, snapshot: String) {
        val description = "The UI answered at least ${MovieStartupTrace.SLOW_STARTUP_MS / 1000}s into player startup with no first picture reported. " +
            "This sample is separate from any saved crash."
        saveStartupIncident(app, SLOW_START_FILE, SLOW_START_HEADING, "$description\n$snapshot")
    }

    private fun saveStartupIncident(app: Context, name: String, heading: String, snapshot: String) {
        val text = "$heading (observed: ${reportTime(System.currentTimeMillis())})\n" +
            "Nuvio + IPTV ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) · kit ${com.nuvio.tv.livetv.model.LiveTvLoadReport.KIT_STAMP}\n" +
            "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · ${Build.MANUFACTURER} ${Build.MODEL}\n$snapshot"
        synchronized(startupFileLock) {
            val file = AtomicFile(File(app.filesDir, name))
            val stream = file.startWrite()
            try {
                stream.write(text.toByteArray(Charsets.UTF_8))
                file.finishWrite(stream)
            } catch (failure: Throwable) {
                file.failWrite(stream)
                throw failure
            }
        }
    }

    // ------------------------------------------------------------------ busy processor

    /**
     * Notices when the app keeps the processor busy while it's on screen (more than 60% of one
     * core over half a minute) and writes down which of its threads use it and what they run.
     * Checking costs almost nothing: two small reads every 30 seconds. At most 3 reports per
     * app start, 5 minutes apart; the newest is shown under Crash report.
     */
    private fun startBusyWatch(app: Context) {
        Thread({
            val tick = runCatching { android.system.Os.sysconf(android.system.OsConstants._SC_CLK_TCK) }.getOrDefault(100L).coerceAtLeast(1L)
            var lastCpu = processTicks()
            var lastAt = SystemClock.elapsedRealtime()
            var reports = 0
            while (reports < 3) {
                try { Thread.sleep(30_000) } catch (_: InterruptedException) { return@Thread }
                val cpu = processTicks()
                val at = SystemClock.elapsedRealtime()
                val pct = if (cpu >= 0 && lastCpu >= 0) (cpu - lastCpu) * 100_000.0 / tick / (at - lastAt).coerceAtLeast(1L) else 0.0
                lastCpu = cpu; lastAt = at
                if (pct < 60.0 || !onScreen()) continue
                val report = runCatching { busyReport(app, pct, tick) }.getOrNull() ?: continue
                runCatching { File(app.filesDir, BUSY_FILE).writeText(report) }
                Log.w(TAG, report)
                reports++
                try { Thread.sleep(5 * 60_000L) } catch (_: InterruptedException) { return@Thread }
                lastCpu = processTicks(); lastAt = SystemClock.elapsedRealtime()
            }
        }, "BusyWatch").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }.start()
    }

    private fun onScreen(): Boolean = runCatching {
        val info = ActivityManager.RunningAppProcessInfo()
        ActivityManager.getMyMemoryState(info)
        info.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
    }.getOrDefault(false)

    /** The processor time a /proc stat line has used (user + system), in clock ticks; -1 if unreadable. */
    private fun ticksOf(stat: String): Long {
        val rest = stat.substringAfterLast(") ").trim().split(' ')
        // After the name: state is field 3, utime 14 and stime 15 (so 11 and 12 here).
        return (rest.getOrNull(11)?.toLongOrNull() ?: return -1L) + (rest.getOrNull(12)?.toLongOrNull() ?: return -1L)
    }

    private fun processTicks(): Long = runCatching { ticksOf(File("/proc/self/stat").readText()) }.getOrDefault(-1L)

    /** Thread id -> (its name as Android keeps it, up to 15 letters; processor ticks). */
    private fun threadTicks(): Map<Int, Pair<String, Long>> {
        val out = HashMap<Int, Pair<String, Long>>()
        File("/proc/self/task").listFiles()?.forEach { dir ->
            val tid = dir.name.toIntOrNull() ?: return@forEach
            runCatching {
                val stat = File(dir, "stat").readText()
                val name = stat.substringAfter('(').substringBeforeLast(')')
                out[tid] = name to ticksOf(stat)
            }
        }
        return out
    }

    private fun busyReport(app: Context, pct: Double, tick: Long): String {
        // Five seconds of looking: each thread's processor time, and what the app's threads run
        // (sampled 20 times).
        val before = threadTicks()
        val started = SystemClock.elapsedRealtime()
        val ownLines = HashMap<String, HashMap<String, Int>>()
        val mainThread = Looper.getMainLooper().thread
        repeat(20) {
            try { Thread.sleep(250) } catch (_: InterruptedException) { return@repeat }
            runCatching {
                Thread.getAllStackTraces().forEach { (t, stack) ->
                    if (t.state != Thread.State.RUNNABLE) return@forEach
                    val key = if (t === mainThread) "main" else t.name.take(15)
                    val lines = ownLines.getOrPut(key) { HashMap() }
                    stack.map { it.toString() }
                        .filter { it.startsWith("com.nuvio.tv.") && !it.startsWith("com.nuvio.tv.livetv.crash.") }
                        .distinct().take(6)
                        .forEach { lines[it] = (lines[it] ?: 0) + 1 }
                }
            }
        }
        val after = threadTicks()
        val ms = (SystemClock.elapsedRealtime() - started).coerceAtLeast(1L)
        val pid = Process.myPid()
        val busiest = after.mapNotNull { (tid, a) ->
            val b = before[tid] ?: return@mapNotNull null
            val used = (a.second - b.second) * 100_000.0 / tick / ms
            Triple(if (tid == pid) "main" else a.first, used, tid)
        }.filter { it.second >= 3.0 }.sortedByDescending { it.second }.take(8)
        return buildString {
            appendLine("Nuvio + IPTV ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) · kit ${com.nuvio.tv.livetv.model.LiveTvLoadReport.KIT_STAMP}")
            appendLine("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine(situation(app))
            appendLine("When: ${reportTime(System.currentTimeMillis())}")
            appendLine()
            appendLine("APP KEPT THE PROCESSOR BUSY (${pct.toInt()}% of one core over the last 30 s, while on screen)")
            appendLine("Busiest threads (% of one core over 5 s):")
            if (busiest.isEmpty()) appendLine("    (none stood out)")
            busiest.forEach { (name, used, _) -> appendLine("    ${used.toInt()}%  $name") }
            busiest.map { it.first }.distinct().forEach { name ->
                // Several threads can share a name (the pool threads): their samples go together.
                val lines = ownLines.entries.filter { it.key == name || (name != "main" && it.key.startsWith(name)) }
                    .flatMap { it.value.entries }
                    .groupBy({ it.key }, { it.value }).mapValues { it.value.sum() }
                if (lines.isEmpty()) return@forEach
                appendLine()
                appendLine("$name runs (app's own code, times seen in 20 looks):")
                lines.entries.sortedByDescending { it.value }.take(12).forEach { (l, n) -> appendLine("    ${n}x  $l") }
            }
        }.trimEnd()
    }

    /**
     * Why Android closed the app last time, when it wasn't a normal close or a crash this class
     * already reported: out of memory, frozen (ANR), a crash in native code, and so on.
     */
    private fun exitReport(app: Context): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val am = app.getSystemService(ActivityManager::class.java) ?: return null
        val exits = runCatching { am.getHistoricalProcessExitReasons(app.packageName, 0, 5) }.getOrNull()
            ?: return null
        val last = exits.firstOrNull { it.processName == app.packageName } ?: return null
        val seenAt = prefs.getLong(KEY_EXIT_SEEN, 0L)
        prefs.edit().putLong(KEY_EXIT_SEEN, last.timestamp).apply()
        // First start with this feature: only remember where we are.
        if (seenAt == 0L || last.timestamp <= seenAt) return null
        val selfKillAt = prefs.getLong(KEY_SELF_KILL, 0L)
        val reason = when (last.reason) {
            ApplicationExitInfo.REASON_ANR -> "FROZE (Android closed it for not responding)"
            ApplicationExitInfo.REASON_CRASH_NATIVE -> "CRASHED IN NATIVE CODE (video decoder, graphics or a library)"
            ApplicationExitInfo.REASON_LOW_MEMORY -> "RAN OUT OF MEMORY (Android closed it to free memory)"
            ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "USED TOO MUCH OF THE DEVICE (Android closed it)"
            ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "FAILED TO START"
            ApplicationExitInfo.REASON_SIGNALED ->
                // Our own crash handler ends the app this way; that crash was already shown.
                if (kotlin.math.abs(last.timestamp - selfKillAt) < 15_000) return null
                else "KILLED (signal ${last.status})"
            else -> return null
        }
        return buildString {
            appendLine("Nuvio + IPTV ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) · kit ${com.nuvio.tv.livetv.model.LiveTvLoadReport.KIT_STAMP}")
            appendLine("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine()
            appendLine("APP $reason")
            appendLine("When: ${reportTime(last.timestamp)}")
            last.description?.takeIf { it.isNotBlank() }?.let { appendLine("Android says: $it") }
            appendLine("Was ${if (last.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND) "on screen" else "in the background"}")
            appendLine("Last sampled process memory: PSS ${last.pss / 1024} MiB, RSS ${last.rss / 1024} MiB")
            appendLine("Historical samples, not Java heap usage/limit or exact memory at exit.")
            runCatching {
                val mi = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
                appendLine("Device total RAM: ${mi.totalMem / (1024 * 1024)} MiB, Java heap class ${am.memoryClass} MiB / large ${am.largeMemoryClass} MiB")
            }
            // The rest of the report matters more: it goes out even if this part can't be made.
            runCatching { appendLine(MemorySamples.report(app, last.pid)) }
            if (last.reason == ApplicationExitInfo.REASON_CRASH_NATIVE) {
                runCatching { previousProcessLog() }.getOrNull()?.let { (_, lines) ->
                    appendLine("Last lines before it closed:")
                    append(lines)
                }
            }
            if (last.reason == ApplicationExitInfo.REASON_ANR) {
                val stuck = runCatching { mainThreadFromAnr(last) }.getOrNull()
                if (!stuck.isNullOrBlank()) {
                    appendLine("Main thread was stuck at:")
                    append(stuck)
                }
            }
        }.trimEnd()
    }

    private const val KEY_NATIVE_SEEN = "native_crash_seen"

    /**
     * The last lines the app's previous run wrote before a crash in native code ("Fatal signal"),
     * read from the app's own log (Android lets an app read only its own lines). Returns the
     * crash line, used to tell crashes apart, and up to [keep] lines before it.
     */
    private fun previousProcessLog(keep: Int = 40): Pair<String, String>? {
        val me = Process.myPid()
        val proc = ProcessBuilder("logcat", "-d", "-v", "time", "-t", "4000").redirectErrorStream(true).start()
        val all = proc.inputStream.bufferedReader().use { it.readLines() }
        runCatching { proc.waitFor() }
        // "11-20 08:40:01.123 F/libc    ( 1234): Fatal signal 11 (SIGSEGV) ..."
        val pidOf = Regex("""\(\s*(\d+)\)""")
        fun pid(line: String) = pidOf.find(line)?.groupValues?.get(1)
        val crashAt = all.indexOfLast { line ->
            line.contains("Fatal signal") && pid(line)?.toIntOrNull()?.let { it != me } == true
        }
        if (crashAt < 0) return null
        val crashPid = pid(all[crashAt])
        val before = all.subList(0, crashAt + 1).filter { pid(it) == crashPid }
        // The signal's details, written just after, are kept too.
        val after = all.subList(crashAt + 1, all.size).filter { pid(it) == crashPid }.take(10)
        return all[crashAt] to (before.takeLast(keep) + after).joinToString("\n")
    }

    /** A native crash on Android 10 and older, from the previous run's log (once per crash). */
    private fun olderNativeCrashReport(app: Context): String? {
        val (crashLine, lines) = runCatching { previousProcessLog() }.getOrNull() ?: return null
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getString(KEY_NATIVE_SEEN, null) == crashLine) return null
        prefs.edit().putString(KEY_NATIVE_SEEN, crashLine).apply()
        return buildString {
            appendLine("Nuvio + IPTV ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) · kit ${com.nuvio.tv.livetv.model.LiveTvLoadReport.KIT_STAMP}")
            appendLine("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine()
            appendLine("APP CRASHED IN NATIVE CODE (video decoder, graphics or a library)")
            appendLine("Last lines before it closed:")
            append(lines)
        }.trimEnd()
    }

    /** The main thread's part of Android's freeze (ANR) report. */
    private fun mainThreadFromAnr(info: ApplicationExitInfo): String? {
        val text = info.traceInputStream?.bufferedReader()?.use { r ->
            val out = StringBuilder()
            var inMain = false
            var lines = 0
            while (true) {
                val line = r.readLine() ?: break
                if (!inMain && line.startsWith("\"main\"")) inMain = true
                if (inMain) {
                    if (line.isBlank() && lines > 0) break
                    // Keep the stack lines ("at ...") and lock lines, they're what matter.
                    val t = line.trim()
                    if (t.startsWith("at ") || t.startsWith("- ") || t.startsWith("native:") || lines == 0) {
                        out.appendLine("    $t")
                        if (++lines >= 40) break
                    }
                }
            }
            out.toString()
        }
        return text
    }

    /**
     * Notices when the app stops responding: every second it asks the main thread to answer;
     * if it hasn't for 4 seconds, what the main thread is stuck on is written down. If the app
     * recovers, the note is thrown away; if Android closes it while frozen, the note is shown
     * as a crash report next time the app opens.
     */
    private fun startFreezeWatchdog(app: Context) {
        Thread({
            val answeredAt = java.util.concurrent.atomic.AtomicLong(SystemClock.uptimeMillis())
            var askedAt = 0L
            var written = false
            var lastLoop = SystemClock.uptimeMillis()
            // While frozen, the main thread is looked at every half second. One look only shows
            // a single moment (often deep inside a library); the app's own lines seen across all
            // the looks show which part of the app is keeping it busy.
            val ownLines = LinkedHashMap<String, Int>()
            val samples = ArrayList<String>()
            var looks = 0
            var nextLookAt = 0L
            var lastWriteAt = 0L
            val playbackSamples = PlaybackFreezeSamples()
            var nextSlowCheck = 0L
            var savedSlowSnapshot: String? = null
            while (true) {
                try { Thread.sleep(500) } catch (_: InterruptedException) { return@Thread }
                // This checker must never be what closes the app. When memory is completely full,
                // the app freezes while Android tries to free some; writing the freeze note then
                // needed a little more memory and ended the app (a 224 MB TV in a Discord report).
                // Anything that goes wrong here is dropped and the checker carries on.
                try {
                val now = SystemClock.uptimeMillis()
                // The whole app was paused (in the background, device asleep): start over.
                if (now - lastLoop > 3_000) { answeredAt.set(now); askedAt = 0L }
                lastLoop = now
                val responseAt = answeredAt.get()
                val heartbeatAnswered = askedAt != 0L && responseAt >= askedAt
                if (askedAt == 0L || heartbeatAnswered) {
                    if (written) {
                        if (heartbeatAnswered && !memoryNearlyFull()) {
                            playbackSamples.recovered(responseAt - askedAt, samples)?.let {
                                runCatching {
                                    saveStartupIncident(app, RECOVERED_FILE, RECOVERED_HEADING, it)
                                    // This heartbeat already has a more informative record. A later
                                    // startup milestone can still update the separate slow-start file.
                                    savedSlowSnapshot = MovieStartupTrace.slowSnapshot()
                                }
                            }
                        }
                        runCatching { File(app.filesDir, FREEZE_FILE).delete() }
                        written = false
                    }
                    if (looks > 0) playbackSamples.reset()
                    ownLines.clear(); samples.clear(); looks = 0; nextLookAt = 0L; lastWriteAt = 0L
                    askedAt = now
                    main.post { answeredAt.set(SystemClock.uptimeMillis()) }
                    if (heartbeatAnswered && now >= nextSlowCheck) {
                        nextSlowCheck = now + 1_000
                        val snapshot = MovieStartupTrace.slowSnapshot()
                        if (snapshot != null && snapshot != savedSlowSnapshot && !memoryNearlyFull()) {
                            saveSlowStart(app, snapshot)
                            savedSlowSnapshot = snapshot
                        }
                    }
                } else if (now - askedAt > 1_500 && now >= nextLookAt && looks < 60) {
                    // Looks start after 1.5 s (well before Android or the user gives up).
                    nextLookAt = now + 500
                    looks++
                    val stack = runCatching { Looper.getMainLooper().thread.stackTrace }.getOrNull().orEmpty()
                    stack.map { it.toString() }
                        .filter { it.startsWith("com.nuvio.tv.") && !it.startsWith("com.nuvio.tv.livetv.crash.") }
                        .distinct()
                        .forEach { ownLines[it] = (ownLines[it] ?: 0) + 1 }
                    val tight = memoryNearlyFull()
                    if (!tight) playbackSamples.observe(now - askedAt, stack, MovieStartupTrace.snapshot())
                    // A few full looks, spread out, for reading by hand (left out when memory is
                    // nearly full: they're the biggest part of the note).
                    if (!tight && (looks == 1 || looks == 5 || looks == 10 || looks == 20)) {
                        samples += buildString {
                            appendLine("Look $looks (${(now - askedAt) / 100 / 10.0}s into the freeze):")
                            stack.take(45).forEach { appendLine("    at $it") }
                        }.trimEnd()
                    }
                    // Written down from 4 s on, then kept up to date every 2 s.
                    // With memory nearly full the note is written once, short, instead of every 2 s.
                    if (now - askedAt > 4_000 && now - lastWriteAt >= 2_000 && !(tight && written)) {
                        written = true
                        lastWriteAt = now
                        val report = buildString {
                            appendLine("Nuvio + IPTV ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) · kit ${com.nuvio.tv.livetv.model.LiveTvLoadReport.KIT_STAMP}")
                            appendLine("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · ${Build.MANUFACTURER} ${Build.MODEL}")
                            appendLine(situation(app))
                            appendLine()
                            appendLine("APP FROZE (stopped responding for ${(now - askedAt) / 1000}s and was closed)")
                            if (!tight) playbackSamples.appendTo(this)
                            appendLine("The app's own code seen in $looks looks (most often first):")
                            if (ownLines.isEmpty()) appendLine("    (none: only Android or library code)")
                            ownLines.entries.sortedByDescending { it.value }.take(if (tight) 10 else 25)
                                .forEach { (line, n) -> appendLine("    ${n}x  $line") }
                            if (tight) appendLine("(memory nearly full: full looks left out)")
                            samples.forEach { appendLine(); appendLine(it) }
                        }
                        runCatching { File(app.filesDir, FREEZE_FILE).writeText(report) }
                        if (!tight) Log.e(TAG, report)
                    }
                }
                } catch (_: Throwable) {
                    // Out of memory (or anything else) while looking: forget what was gathered so
                    // far, so it can be freed, and keep watching.
                    ownLines.clear(); samples.clear()
                }
            }
        }, "FreezeWatchdog").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }.start()
    }

    @Volatile private var appContext: Context? = null

    /** More than 90% of the memory the app may use is taken. */
    private fun memoryNearlyFull(): Boolean {
        val rt = Runtime.getRuntime()
        val max = rt.maxMemory().takeIf { it in 1 until Long.MAX_VALUE } ?: return false
        return rt.totalMemory() - rt.freeMemory() > max * 0.90
    }

    private fun reportTime(timestamp: Long): String =
        java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).format(java.util.Date(timestamp))

    /**
     * One line on when it happened: how long after the app started, how long the box had been on
     * (problems that a restart of the box clears), when the app was last updated, and memory.
     */
    private fun situation(context: Context?): String = runCatching {
        val ctx = context ?: appContext
        val sinceStart = (SystemClock.uptimeMillis() - Process.getStartUptimeMillis()) / 1000
        val boxOn = SystemClock.elapsedRealtime() / 60_000
        val rt = Runtime.getRuntime()
        val usedMb = (rt.totalMemory() - rt.freeMemory()) / (1024 * 1024)
        val maxMb = rt.maxMemory() / (1024 * 1024)
        val updated = ctx?.let { c ->
            runCatching {
                val at = c.packageManager.getPackageInfo(c.packageName, 0).lastUpdateTime
                val ago = (System.currentTimeMillis() - at) / 60_000
                if (ago < 120) "${ago}m ago" else "${ago / 60}h ago"
            }.getOrNull()
        } ?: "?"
        "App open ${sinceStart}s · box on ${boxOn / 1440}d ${boxOn / 60 % 24}h ${boxOn % 60}m · app updated $updated · Java heap ${usedMb}/${maxMb} MiB used/max"
    }.getOrDefault("")

    private fun buildReport(thread: Thread, error: Throwable): String {
        // Put the root cause first: it's the most useful line when reading from a TV screen.
        var root = error
        while (root.cause != null && root.cause !== root) root = root.cause!!
        return buildString {
            appendLine("Nuvio + IPTV ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) · kit ${com.nuvio.tv.livetv.model.LiveTvLoadReport.KIT_STAMP}")
            appendLine("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine(situation(null))
            appendLine("Thread: ${thread.name}")
            appendLine()
            appendLine("ROOT CAUSE: $root")
            if (root !is OutOfMemoryError && !memoryNearlyFull()) MovieStartupTrace.snapshot()?.let { appendLine(it) }
            root.stackTrace.take(12).forEach { appendLine("    at $it") }
            appendLine()
            appendLine("FULL TRACE:")
            append(Log.getStackTraceString(error))
        }
    }
}

/** Runs before Application.onCreate, so crashes during startup are caught too. */
class CrashCatcherInitProvider : ContentProvider() {
    override fun onCreate(): Boolean {
        context?.let { CrashCatcher.install(it) }
        return true
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
}
