package com.nuvio.tv.livetv.record

import com.nuvio.tv.livetv.inAppLanguage
import android.content.Context
import com.nuvio.tv.R
import com.nuvio.tv.livetv.data.BackgroundWork
import com.nuvio.tv.livetv.model.LiveTvLoadReport
import com.nuvio.tv.livetv.player.LiveWatching
import com.nuvio.tv.livetv.record.optimize.AndroidHevcOptimizer
import com.nuvio.tv.livetv.record.optimize.HevcConversionResult
import com.nuvio.tv.livetv.record.optimize.HevcSkipReason
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Durable, one-at-a-time work. Android may stop the process: pending work resumes next open. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
internal class RecordingHevcQueue(
    private val context: Context,
    private val scope: CoroutineScope,
    private val recordings: StateFlow<List<LiveTvRecording>>,
    private val enabled: () -> Boolean,
    private val busy: (LiveTvRecording) -> Boolean,
    private val commit: (LiveTvRecording, RecordingHevcBundle.Source, File, Long) -> Unit,
    foreground: StateFlow<Boolean>? = null,
    private val engineFactory: () -> AndroidHevcOptimizer = { AndroidHevcOptimizer(context) },
    private val settleMs: Long = 2_000L,
    private val blockedRetryMs: Long = 5_000L,
) {
    data class State(val id: String, val title: String, val message: String, val progress: Int? = null, val cancellable: Boolean = false)
    private val _state = MutableStateFlow<State?>(null)
    val state: StateFlow<State?> = _state.asStateFlow()
    private val revision = MutableStateFlow(0L)
    private val resumed: StateFlow<Boolean> = foreground ?: BackgroundWork.appResumed
    private val engine by lazy { engineFactory() }
    private val skipped = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    init {
        scope.launch {
            merge(
                revision.map { Unit }, resumed.map { Unit }, BackgroundWork.nuvioPlaying.map { Unit },
                BackgroundWork.liveHold.map { Unit }, LiveWatching.active.map { Unit },
                recordings.map { list -> list.any { it.isRecording } }.distinctUntilChanged().map { Unit },
            ).collectLatest { drain() }
        }
    }

    fun changed() { revision.update { it + 1 } }

    /** Called only for newly completed recordings/downloads, never the whole existing library. */
    fun request(recording: LiveTvRecording) {
        if (!enabled() || recording.status != RecordingStatus.DONE) return
        val dir = File(recording.dir)
        if (NetworkFolderStore.isNetworkDir(dir) || recording.fromOtherTv) {
            _state.value = State(recording.id, recording.title, context.inAppLanguage().getString(R.string.iptv_rec_hevc_kept_shared_folder))
            return
        }
        runCatching {
            if (!dir.isDirectory) throw IOException("The recording folder is unavailable")
            File(dir, PENDING).writeText(recording.startedAtMs.toString())
        }.onFailure { e ->
            _state.value = State(recording.id, recording.title, context.inAppLanguage().getString(R.string.iptv_rec_hevc_couldnt_queue, e.message ?: context.inAppLanguage().getString(R.string.iptv_rec_start_failure_storage)))
            LiveTvLoadReport.add("Recording optimization: couldn't save pending work (${e.javaClass.simpleName})")
        }
        changed()
    }

    /** The user cancelled from the menu: says so only when a conversion was actually waiting or running. */
    fun cancel(id: String) {
        recordings.value.firstOrNull { it.id == id }?.let { rec ->
            val hadWork = File(rec.dir, PENDING).delete() || _state.value?.let { it.id == id && it.cancellable } == true
            skipped += id
            if (hadWork) _state.value = State(id, rec.title, context.inAppLanguage().getString(R.string.iptv_rec_hevc_cancelled))
        }
        changed()
    }

    /** The recording is being deleted: drop its pending work and any message about it, quietly. */
    fun forget(id: String) {
        recordings.value.firstOrNull { it.id == id }?.let { rec -> runCatching { File(rec.dir, PENDING).delete() } }
        skipped += id
        _state.update { if (it?.id == id) null else it }
        changed()
    }

    /** A finished message has been shown: don't show it again on the next visit to Recordings. */
    fun dismiss(shown: State) {
        if (!shown.cancellable) _state.compareAndSet(shown, null)
    }

    private fun blocked(rec: LiveTvRecording): Boolean =
        !enabled() || !resumed.value || BackgroundWork.nuvioPlaying.value || BackgroundWork.liveHold.value ||
            LiveWatching.active.value != null || busy(rec)

    private fun next(): LiveTvRecording? = recordings.value.asReversed().firstOrNull { rec ->
        rec.status == RecordingStatus.DONE && rec.id !in skipped && !rec.fromOtherTv &&
            !NetworkFolderStore.isNetworkDir(File(rec.dir)) &&
            runCatching { File(rec.dir, PENDING).let { it.length() in 1..32 && it.readText().trim() == rec.startedAtMs.toString() } }.getOrDefault(false)
    }

    private suspend fun drain() {
        while (true) {
            // Off must not scan every recording folder on navigation or playback events.
            if (!enabled()) {
                _state.value?.takeIf { it.cancellable }?.let {
                    _state.value = it.copy(message = context.inAppLanguage().getString(R.string.iptv_rec_hevc_paused_off), progress = null)
                }
                return
            }
            val rec = next() ?: return
            if (blocked(rec)) {
                _state.value = State(rec.id, rec.title, if (!enabled()) context.inAppLanguage().getString(R.string.iptv_rec_hevc_paused_off) else context.inAppLanguage().getString(R.string.iptv_rec_hevc_waiting), cancellable = true)
                // A recently closed recording reader has no flow event when its grace period expires.
                if (enabled() && resumed.value && !BackgroundWork.nuvioPlaying.value && !BackgroundWork.liveHold.value &&
                    LiveWatching.active.value == null && recordings.value.none { it.isRecording }) {
                    delay(blockedRetryMs)
                    continue
                }
                return
            }
            // A transition between screens/episodes must not briefly start an encoder.
            delay(settleMs)
            // A reader can arrive after the first check. Re-enter the waiting path
            // so the expiry of its grace period doesn't need another flow event.
            if (blocked(rec)) continue
            val dir = File(rec.dir)
            val work = File(dir, WORK)
            try {
                val why = withContext(Dispatchers.Default) { engine.unavailableReason() }
                if (why != null) { finish(rec, context.inAppLanguage().getString(R.string.iptv_rec_hevc_kept_original, HevcSkipReason.resolve(context, why))); continue }
                BackgroundWork.recordingConversionActive.value = true
                _state.value = State(rec.id, rec.title, context.inAppLanguage().getString(R.string.iptv_rec_hevc_preparing), cancellable = true)
                val jobContext = currentCoroutineContext()
                val source = withContext(Dispatchers.IO) {
                    RecordingHevcBundle.prepare(dir, rec.id, rec.startedAtMs, work) { jobContext.ensureActive() }
                }
                if (blocked(rec)) continue
                val output = File(work, "output.mp4")
                val result = engine.convert(source.input, output) { progress ->
                    if (rec.id !in skipped) _state.value = State(rec.id, rec.title, context.inAppLanguage().getString(R.string.iptv_rec_hevc_converting), progress.coerceIn(0, 100), true)
                }
                currentCoroutineContext().ensureActive()
                when (result) {
                    is HevcConversionResult.Skipped -> finish(rec, context.inAppLanguage().getString(R.string.iptv_rec_hevc_kept_original, HevcSkipReason.resolve(context, result.reason)))
                    is HevcConversionResult.Ready -> {
                        if (blocked(rec)) continue
                        val committed = withContext(Dispatchers.IO) {
                            currentCoroutineContext().ensureActive()
                            if (blocked(rec)) return@withContext false
                            commit(rec, source, output, result.durationMs)
                            true
                        }
                        if (!committed) continue
                        finish(rec, context.inAppLanguage().getString(R.string.iptv_rec_hevc_saved, RecordingStorage.sizeLabel((source.bytes - result.bytes).coerceAtLeast(0))))
                    }
                }
            } catch (e: CancellationException) {
                // Leave the durable request: no output is published until the final guarded commit.
                throw e
            } catch (e: Exception) {
                finish(rec, context.inAppLanguage().getString(R.string.iptv_rec_hevc_failed, failureDetail(e)))
            } finally {
                BackgroundWork.recordingConversionActive.value = false
                withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) {
                    runCatching { RecordingHevcBundle.cleanupWork(dir, work) }.onFailure { failure ->
                        _state.value = State(rec.id, rec.title, context.inAppLanguage().getString(R.string.iptv_rec_hevc_cleanup_failed))
                        LiveTvLoadReport.add("Recording optimization: temporary cleanup failed (${failure.javaClass.simpleName})")
                    }
                }
            }
        }
    }

    /** Resolve a stored failure code to display text; unknown failures show their raw detail. */
    private fun failureDetail(e: Throwable): String {
        val code = e.message
        val messageRes = code?.let { HevcSkipReason.fromCode(it)?.messageRes ?: HevcBundleReason.fromCode(it)?.messageRes }
        return messageRes?.let { context.getString(it) }
            ?: code ?: context.inAppLanguage().getString(R.string.iptv_rec_hevc_failed_unknown)
    }

    private fun finish(rec: LiveTvRecording, message: String) {
        File(rec.dir, PENDING).delete()
        // Deleted while converting: no message about a recording that's gone.
        val gone = recordings.value.none { it.id == rec.id }
        skipped += rec.id
        if (!gone) _state.value = State(rec.id, rec.title, message)
        LiveTvLoadReport.add("Recording optimization: $message")
    }

    companion object {
        const val PENDING = "hevc.pending"
        private const val WORK = ".hevc-work"
    }
}
