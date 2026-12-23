package com.nuvio.tv.livetv.player

import android.content.Context
import android.os.Build
import androidx.media3.common.Format
import androidx.media3.common.PlaybackException
import androidx.media3.exoplayer.DecoderCounters
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime
import com.nuvio.tv.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.channels.Channel
import java.util.UUID

/** Observe the primary Live TV player only. Never wait for storage in a playback callback. */
internal class Mpeg2Report(private val context: Context) : AnalyticsListener {
    private var last: Snapshot? = null

    override fun onVideoInputFormatChanged(time: EventTime, format: Format, reuse: DecoderReuseEvaluation?) {
        if (format.sampleMimeType != "video/mpeg2") {
            last = null
            return
        }
        val decoder = if (reuse != null && reuse.result != DecoderReuseEvaluation.REUSE_RESULT_NO)
            reuse.decoderName else null
        record(Snapshot(format.width, format.height, format.frameRate, decoder))
    }

    override fun onVideoDecoderInitialized(time: EventTime, name: String, timestamp: Long, duration: Long) {
        last?.let { record(it.copy(decoder = name, initMs = duration, rendered = false)) }
    }

    override fun onRenderedFirstFrame(time: EventTime, output: Any, renderTimeMs: Long) {
        last?.takeUnless { it.rendered }?.let { record(it.copy(rendered = true)) }
    }

    override fun onPlayerError(time: EventTime, error: PlaybackException) {
        last?.let { record(it.copy(error = error.errorCode)) }
    }

    override fun onVideoDisabled(time: EventTime, counters: DecoderCounters) {
        last = null
    }

    private fun record(snapshot: Snapshot) {
        last = snapshot
        writer.trySend(context to snapshot.copy(at = System.currentTimeMillis()))
    }

    private data class Snapshot(
        val width: Int, val height: Int, val fps: Float, val decoder: String?,
        val initMs: Long? = null, val rendered: Boolean = false, val error: Int? = null,
        val at: Long = 0
    ) {
        fun describe(): String {
            val date = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS 'UTC'", java.util.Locale.US)
                .apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.format(java.util.Date(at))
            return "$date build=${BuildConfig.VERSION_CODE} hw=${Build.HARDWARE} SDK=${Build.VERSION.SDK_INT} " +
                "${width}x$height fps=$fps decoder=${decoder ?: "unobserved"} " +
                "initMs=${initMs ?: "unknown"} firstFrameObserved=$rendered" +
                (error?.let { " errorCode=$it" } ?: "")
        }
    }

    companion object {
        private val session by lazy { UUID.randomUUID().toString() }
        private fun prefs(context: Context) =
            context.getSharedPreferences("live_mpeg2_report", Context.MODE_PRIVATE)

        // A newer snapshot contains the earlier milestones. Never queue a backlog during zapping.
        private val writer by lazy {
            val queue = Channel<Pair<Context, Snapshot>>(Channel.CONFLATED)
            CoroutineScope(Dispatchers.IO).launch {
                var boot: Int? = null
                for ((context, snapshot) in queue) runCatching {
                    if (boot == null) boot = bootCount(context)
                    val store = prefs(context)
                    val edit = store.edit()
                    if (store.getString("session", null) != session) {
                        edit.putString("previous", store.getString("last", null))
                        edit.putInt("previousPid", store.getInt("lastPid", -1))
                        edit.putLong("previousTime", store.getLong("lastTime", 0))
                        edit.putInt("previousBoot", store.getInt("lastBoot", -1))
                        edit.putString("session", session)
                    }
                    edit.putInt("lastPid", android.os.Process.myPid())
                        .putLong("lastTime", snapshot.at)
                        .putInt("lastBoot", boot ?: -1)
                        .putString("last", snapshot.describe()).commit()
                }
            }
            queue
        }

        private fun bootCount(context: Context) = runCatching {
            android.provider.Settings.Global.getInt(context.contentResolver, "boot_count", -1)
        }.getOrDefault(-1)

        private fun exitNote(context: Context, history: Mpeg2History): String {
            if (Build.VERSION.SDK_INT < 30) return "exit history unavailable"
            return runCatching {
                val manager = context.getSystemService(android.app.ActivityManager::class.java)
                val exit = manager?.getHistoricalProcessExitReasons(context.packageName, history.pid, 5)
                    ?.firstOrNull { it.processName == context.packageName && history.matches(it.pid, it.timestamp) }
                if (exit == null) "no matching exit within 2 min"
                else "Android exit reason=${exit.reason} status=${exit.status} +${exit.timestamp - history.time}ms"
            }.getOrDefault("exit history unavailable")
        }

        // Read only when the existing Start-Up Report is requested, off the UI thread.
        fun lines(context: Context): List<String> = runCatching {
            val values = prefs(context).all
            mpeg2ReportLines(values, session) { history ->
                "${history.bootNote(bootCount(context))} · ${exitNote(context, history)}"
            }
        }.getOrDefault(emptyList())
    }
}
