package com.nuvio.tv.livetv.record

import com.nuvio.tv.livetv.inAppLanguage
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.nuvio.tv.R
import com.nuvio.tv.livetv.data.CatchupUrlBuilder
import com.nuvio.tv.livetv.data.LiveTvPreferences
import com.nuvio.tv.livetv.data.LiveTvRepository
import com.nuvio.tv.livetv.model.CatchupInfo
import com.nuvio.tv.livetv.model.EpgProgram
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.guideDescriptionText
import com.nuvio.stalker.StalkerContentKind
import com.nuvio.stalker.StalkerStreamRef
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.Normalizer
import javax.inject.Inject
import javax.inject.Singleton

/** The channel a recording is set for, saved with it so it can start without loading Live TV. */
data class ChannelSnapshot(
    val key: String,
    val sourceId: String,
    val name: String,
    val logo: String?,
    val url: String,
    val headers: Map<String, String>,
    val catchup: CatchupInfo?,
    val stalkerRef: StalkerStreamRef? = null,
) {
    fun toChannel(): LiveChannel = LiveChannel(
        key = key, sourceId = sourceId, sourceName = "", name = name, tvgId = null, tvgName = null,
        logo = logo, groupId = "", group = "", number = 0, url = url, headers = headers, catchup = catchup, stalkerRef = stalkerRef
    )

    fun toJson(): JSONObject = JSONObject().apply {
        put("key", key); put("sourceId", sourceId); put("name", name); put("logo", logo ?: "")
        put("url", url); put("headers", JSONObject(headers as Map<*, *>))
        stalkerRef?.let { put("stalkerRef", it.encode()) }
        catchup?.let { c ->
            put("catchup", JSONObject().apply {
                put("type", c.type); put("source", c.source ?: ""); put("days", c.days); put("correction", c.correctionHours)
            })
        }
    }

    companion object {
        // Recordings belong to the original channel, whichever spot they were set from.
        fun of(c: LiveChannel) = ChannelSnapshot(com.nuvio.tv.livetv.model.ChannelPlacement.baseKeyOf(c.key), c.sourceId, c.name, c.logo,
            if (c.stalkerRef != null) "" else c.url, if (c.stalkerRef != null) emptyMap() else c.headers, c.catchup, c.stalkerRef)

        fun fromJson(o: JSONObject): ChannelSnapshot {
            val h = o.optJSONObject("headers")
            val headers = HashMap<String, String>()
            h?.keys()?.forEach { k -> headers[k] = h.optString(k) }
            val c = o.optJSONObject("catchup")?.let {
                CatchupInfo(it.optString("type"), it.optString("source").ifBlank { null }, it.optInt("days"), it.optDouble("correction", 0.0))
            }
            return ChannelSnapshot(
                o.optString("key"), o.optString("sourceId"), o.optString("name"), o.optString("logo").ifBlank { null },
                o.optString("url"), headers, c, StalkerStreamRef.decode(o.optString("stalkerRef"))
            )
        }
    }
}

/** A show set to record. */
data class RecordingSchedule(
    val id: String,
    val channel: ChannelSnapshot,
    val title: String,
    val episode: String?,
    val description: String?,
    val startMs: Long,
    val stopMs: Long,
    /** Downloaded from the provider's catch-up after it ends (the reliable way), not recorded live. */
    val useCatchup: Boolean,
    /** Set by a series rule (its id), or null for a single show. */
    val seriesId: String? = null,
    val attempts: Int = 0,
    /** Next time to try (catch-up downloads retry a few times). */
    val nextTryMs: Long = 0L,
    /** Extra time before and after, from the settings when it was set (-1: the old 2 and 5 min). */
    val preMs: Long = -1L,
    val postMs: Long = -1L,
    val providerProgramId: String? = null,
    val providerSourceIdentity: String? = null,
    /** The guide marked it as new (null: not known, set before this was saved). */
    val isNew: Boolean? = null,
    /** Stored listing time, before the user's display offset. Used if its synopsis arrives later. */
    val guideStartMs: Long? = null,
    /** Channels this airing's catch-up already failed on (the series' channel, then backups tried). */
    val tried: List<String> = emptyList(),
) {
    val pre: Long get() = if (preMs >= 0) preMs else LiveTvRecordingScheduler.PRE_MS
    val post: Long get() = if (postMs >= 0) postMs else LiveTvRecordingScheduler.POST_MS

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("channel", channel.toJson()); put("title", title)
        put("episode", episode ?: ""); put("description", description ?: "")
        put("startMs", startMs); put("stopMs", stopMs); put("useCatchup", useCatchup)
        put("seriesId", seriesId ?: ""); put("attempts", attempts); put("nextTryMs", nextTryMs)
        put("preMs", preMs); put("postMs", postMs)
        providerProgramId?.let { put("providerProgramId", it) }
        providerSourceIdentity?.let { put("providerSourceIdentity", it) }
        isNew?.let { put("isNew", it) }
        guideStartMs?.let { put("guideStartMs", it) }
        if (tried.isNotEmpty()) put("tried", JSONArray(tried))
    }

    companion object {
        fun fromJson(o: JSONObject) = RecordingSchedule(
            id = o.optString("id"),
            channel = ChannelSnapshot.fromJson(o.getJSONObject("channel")),
            title = o.optString("title"),
            episode = o.optString("episode").ifBlank { null },
            description = o.optString("description").ifBlank { null },
            startMs = o.optLong("startMs"),
            stopMs = o.optLong("stopMs"),
            useCatchup = o.optBoolean("useCatchup"),
            seriesId = o.optString("seriesId").ifBlank { null },
            attempts = o.optInt("attempts"),
            nextTryMs = o.optLong("nextTryMs"),
            preMs = o.optLong("preMs", -1L),
            postMs = o.optLong("postMs", -1L),
            providerProgramId = o.optString("providerProgramId").ifBlank { null },
            providerSourceIdentity = o.optString("providerSourceIdentity").ifBlank { null },
            isNew = if (o.has("isNew")) o.optBoolean("isNew") else null,
            guideStartMs = o.optLong("guideStartMs").takeIf { it > 0 },
            tried = o.optJSONArray("tried")?.let { a -> (0 until a.length()).map { a.optString(it) }.filter { it.isNotBlank() } }.orEmpty(),
        )
    }
}

/** A copy of a series' channel in another playlist (Backup Channels). */
data class SeriesBackupCopy(
    val channel: LiveChannel,
    val playlistName: String,
    val catchupDays: Int,
    /** Has catch-up, so it can be used. */
    val usable: Boolean,
    /** Unticked in Backup Channels. */
    val skipped: Boolean,
)

/** A recording rule for one channel, matching a series title or a keyword phrase. */
data class SeriesRule(
    val id: String,
    val channel: ChannelSnapshot,
    val title: String,
    /** Keep only the newest this many episodes (0 = keep them all). */
    val keepLast: Int = 0,
    /**
     * Episodes this series has recorded (see [LiveTvRecordingScheduler.episodeKey]), kept even
     * after a recording is deleted or dropped by "keep the last N", so a repeat later in the
     * week is never recorded again.
     */
    val seen: List<String> = emptyList(),
    /** Only airings the guide marks as new ("NEW", "(New)", or the guide's own new tag). */
    val newOnly: Boolean = false,
    /** This series' own extra time before / after each episode, in minutes (-1 = the Recordings setting). */
    val preMin: Int = -1,
    val postMin: Int = -1,
    val matchKeyword: Boolean = false,
    /** Guide start times of individual keyword airings canceled by hand. */
    val skippedStarts: List<Long> = emptyList(),
    /** Backup channels turned off for this series (catch-up isn't tried from other playlists). */
    val backupsOff: Boolean = false,
    /** Copies in other playlists (channel keys) unticked in Backup Channels. */
    val backupSkip: List<String> = emptyList()
) {
    val norm: String get() = LiveTvRepository.normalize(title)
    val hasOwnTimes: Boolean get() = preMin >= 0 || postMin >= 0
    internal val keyword = if (matchKeyword) {
        normalizeRecordingKeyword(title).takeIf { it.any(Char::isLetterOrDigit) }.orEmpty()
    } else ""

    internal fun matchesKeyword(programTitle: String): Boolean =
        keyword.isNotEmpty() && normalizeRecordingKeyword(programTitle).contains(keyword)

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("channel", channel.toJson()); put("title", title); put("keepLast", keepLast)
        put("seen", org.json.JSONArray(seen)); put("newOnly", newOnly)
        put("preMin", preMin); put("postMin", postMin)
        if (matchKeyword) put("matchKeyword", true)
        if (skippedStarts.isNotEmpty()) put("skippedStarts", JSONArray(skippedStarts))
        if (backupsOff) put("backupsOff", true)
        if (backupSkip.isNotEmpty()) put("backupSkip", JSONArray(backupSkip))
    }

    companion object {
        fun fromJson(o: JSONObject) = SeriesRule(
            o.optString("id"), ChannelSnapshot.fromJson(o.getJSONObject("channel")), o.optString("title"), o.optInt("keepLast"),
            o.optJSONArray("seen")?.let { a -> (0 until a.length()).map { a.optString(it) }.filter { it.isNotBlank() } }.orEmpty(),
            o.optBoolean("newOnly", false),
            o.optInt("preMin", -1),
            o.optInt("postMin", -1),
            o.optBoolean("matchKeyword"),
            o.optJSONArray("skippedStarts")?.let { a -> (0 until a.length()).map { a.optLong(it) }.filter { it > 0L } }.orEmpty(),
            o.optBoolean("backupsOff"),
            o.optJSONArray("backupSkip")?.let { a -> (0 until a.length()).map { a.optString(it) }.filter { it.isNotBlank() } }.orEmpty()
        )
    }
}

enum class KeywordRecordingResult { ADDED, ALREADY_EXISTS, INVALID }

private val keywordWhitespace = Regex("""[\p{Z}\s]+""")

private fun recordingKeywordPhrase(text: String): String = keywordWhitespace.replace(text, " ").trim()

private fun normalizeRecordingKeyword(text: String): String =
    Normalizer.normalize(recordingKeywordPhrase(text), Normalizer.Form.NFC).lowercase()

/**
 * A recording set by hand that repeats: the same time on the chosen days of the week
 * ([days] as Calendar.SUNDAY..SATURDAY). The next week's airings are set ahead of time.
 */
data class RepeatRule(
    val id: String,
    val channel: ChannelSnapshot,
    val title: String,
    /** Start, in minutes after midnight (local time). */
    val minuteOfDay: Int,
    val lengthMin: Int,
    val days: Set<Int>,
    /** Airings cancelled by hand (their start times), so they aren't set again. */
    val skipped: List<Long> = emptyList()
) {
    /** A repeat uses a named set of days or a custom list. */
    enum class DaysKind { EVERY_DAY, WEEKDAYS, WEEKENDS, LIST }

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("channel", channel.toJson()); put("title", title)
        put("minuteOfDay", minuteOfDay); put("lengthMin", lengthMin)
        put("days", JSONArray(days.sorted())); put("skipped", JSONArray(skipped))
    }

    companion object {
        fun fromJson(o: JSONObject) = RepeatRule(
            o.optString("id"), ChannelSnapshot.fromJson(o.getJSONObject("channel")), o.optString("title"),
            o.optInt("minuteOfDay"), o.optInt("lengthMin", 60).coerceAtLeast(1),
            o.optJSONArray("days")?.let { a -> (0 until a.length()).map { a.optInt(it) }.filter { it in 1..7 }.toSet() }.orEmpty(),
            o.optJSONArray("skipped")?.let { a -> (0 until a.length()).map { a.optLong(it) } }.orEmpty()
        )

        /** The shape of [days], compared by day set — never by the translated label. */
        fun daysKind(days: Set<Int>): DaysKind {
            val weekdays = setOf(2, 3, 4, 5, 6)
            return when {
                days.size == 7 -> DaysKind.EVERY_DAY
                days == weekdays -> DaysKind.WEEKDAYS
                days == setOf(1, 7) -> DaysKind.WEEKENDS
                else -> DaysKind.LIST
            }
        }

        /** "Every day", "Weekdays", "Weekends" or "Mon, Wed, Fri", in the device's language. */
        fun daysLabel(context: Context, days: Set<Int>): String {
            return when (daysKind(days)) {
                DaysKind.EVERY_DAY -> context.inAppLanguage().getString(R.string.iptv_manual_recording_repeat_every_day)
                DaysKind.WEEKDAYS -> context.inAppLanguage().getString(R.string.iptv_manual_recording_repeat_weekdays)
                DaysKind.WEEKENDS -> context.inAppLanguage().getString(R.string.iptv_manual_recording_repeat_weekends)
                DaysKind.LIST -> {
                    val names = java.text.DateFormatSymbols.getInstance().shortWeekdays
                    // Monday first, Sunday last.
                    listOf(2, 3, 4, 5, 6, 7, 1).filter { it in days }.joinToString(", ") { names[it] }
                }
            }
        }
    }
}

/**
 * Scheduled recordings: shows set to record from the guide, and series rules. Each one gets an
 * alarm that wakes the app at the right time:
 *  - Channels with catch-up: after the show ends, the whole show is downloaded from the
 *    provider's catch-up (the box doesn't have to be on at air time, and nothing's lost to a
 *    dropped connection). Tried again later if the provider hasn't got it yet.
 *  - Other channels: recorded live, from 2 minutes before until 5 minutes after.
 * Series rules add each new airing they find in the guide.
 */
@Singleton
class LiveTvRecordingScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val recorder: LiveTvRecorder,
    private val repository: LiveTvRepository,
    private val prefs: LiveTvPreferences
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val file = File(File(context.filesDir, "livetv"), "recording_schedules.json")

    private val _schedules = MutableStateFlow<List<RecordingSchedule>>(emptyList())
    val schedules: StateFlow<List<RecordingSchedule>> = _schedules.asStateFlow()
    private val _series = MutableStateFlow<List<SeriesRule>>(emptyList())
    val series: StateFlow<List<SeriesRule>> = _series.asStateFlow()
    private val _repeats = MutableStateFlow<List<RepeatRule>>(emptyList())
    val repeats: StateFlow<List<RepeatRule>> = _repeats.asStateFlow()
    /** One pass over the series rules at a time (two at once could each set the same episode). */
    private val expandLock = Mutex()

    @Volatile private var started = false
    private var loaded = false
    /** Extra time before and after recordings (Settings → Live TV → Recordings), kept up to date. */
    @Volatile private var padPreMs = PRE_MS
    @Volatile private var padPostMs = POST_MS

    /** Loads the schedules and sets their alarms (called when the app starts, or by an alarm). */
    @OptIn(FlowPreview::class)
    fun start() {
        if (started) return
        started = true
        scope.launch {
            prefs.settings.collect { st ->
                padPreMs = st.recordPreMinutes.coerceAtLeast(0) * 60_000L
                padPostMs = st.recordPostMinutes.coerceAtLeast(0) * 60_000L
            }
        }
        scope.launch {
            load()
            // Before the alarms: a show cut off part way goes on ahead of the one after it.
            runCatching { resumeInterrupted() }.onFailure { Log.w(TAG, "Couldn't carry on a cut off recording", it) }
            armAll()
            expandRepeats()
            watchNetwork()
            scope.launch { forgetDeletedPlaylists() }
            // New guide listings: look for new airings of series.
            repository.guideContentChanges.debounce(10_000).collect { if (_series.value.isNotEmpty()) expandSeries() }
        }
    }

    // ------------------------------------------------------------------ after a restart

    /**
     * Recordings cut off by the app closing or the TV turning off. A live one still in its time
     * carries on as a second recording (what was saved stays as it is). A catch-up save is set
     * to download again while the provider still keeps the show.
     */
    suspend fun resumeInterrupted() {
        load()
        for (cut in recorder.takeInterrupted()) {
            val rec = cut.recording
            val now = System.currentTimeMillis()
            if (rec.fromCatchup) {
                saveAgain(cut, now)
            } else if (rec.stopAtMs - now > MIN_RESUME_MS) {
                val channel = freshChannel(cut.channel)
                recorder.awaitSettings()
                recorder.start(channel, channel.url, rec.title, rec.episode, rec.description,
                    rec.programStartMs, rec.programStopMs, rec.stopAtMs,
                    onFinished = { rec.seriesId?.let { keepOnlyNewest(it) } }, seriesId = rec.seriesId)
            }
        }
    }

    private suspend fun saveAgain(cut: InterruptedRecording, now: Long) {
        val s = cut.schedule?.let { runCatching { RecordingSchedule.fromJson(JSONObject(it)) }.getOrNull() } ?: return
        // Cut off counts as a try, so a download that brings the app down doesn't go round for good.
        if (s.attempts >= MAX_TRIES) return
        val days = (s.channel.catchup?.days ?: 1).coerceAtLeast(1)
        if (s.stopMs + days * 24 * 60 * 60_000L <= now) return
        val again = s.copy(attempts = s.attempts + 1, nextTryMs = now)
        mutex.withLock {
            if (_schedules.value.any { it.channel.key == again.channel.key && it.startMs == again.startMs }) return@withLock
            val next = (_schedules.value + again).sortedBy { it.startMs }
            if (persistChange(schedules = next) { _schedules.value = next }) arm(again)
        }
    }

    // ------------------------------------------------------------------ setting recordings

    /** Extra time before and after recordings (Settings → Live TV → Recordings), in ms. */
    fun padding(): Pair<Long, Long> = padPreMs to padPostMs

    /** Extra time for an episode of series [seriesId]: its own times, else the Recordings setting. */
    private fun paddingFor(seriesId: String?): Pair<Long, Long> {
        val rule = seriesId?.let { id -> _series.value.firstOrNull { it.id == id } }
        val pre = rule?.preMin?.takeIf { it >= 0 }?.let { it * 60_000L } ?: padPreMs
        val post = rule?.postMin?.takeIf { it >= 0 }?.let { it * 60_000L } ?: padPostMs
        return pre to post
    }

    /** True if [program] on [channelKey] is set to record. */
    fun isScheduled(channelKey: String, program: EpgProgram): Boolean =
        _schedules.value.any { it.channel.key == com.nuvio.tv.livetv.model.ChannelPlacement.baseKeyOf(channelKey) && it.startMs == program.startMs }

    fun seriesFor(channelKey: String, title: String): SeriesRule? {
        val n = LiveTvRepository.normalize(title)
        return _series.value.firstOrNull { !it.matchKeyword && it.channel.key == com.nuvio.tv.livetv.model.ChannelPlacement.baseKeyOf(channelKey) && it.norm == n }
    }

    /**
     * A recording set by hand (Schedule a Recording): [title] from [startMs] to [stopMs] on
     * [channel], for channels with no listings. Recorded like a show from the guide.
     */
    fun addManual(channel: LiveChannel, title: String, startMs: Long, stopMs: Long, days: Set<Int> = emptySet()): String {
        if (days.isEmpty()) return add(channel, EpgProgram(startMs = startMs, stopMs = stopMs, title = title))
        val cal = java.util.Calendar.getInstance().apply { timeInMillis = startMs }
        val rule = RepeatRule(
            id = "m" + System.nanoTime(),
            channel = ChannelSnapshot.of(channel),
            title = title,
            minuteOfDay = cal.get(java.util.Calendar.HOUR_OF_DAY) * 60 + cal.get(java.util.Calendar.MINUTE),
            lengthMin = ((stopMs - startMs) / 60_000L).toInt().coerceAtLeast(1),
            days = days
        )
        val manualMessage = manualRecordingMessage(title, startMs, days)
        scope.launch {
            val saved = mutex.withLock {
                val next = _repeats.value + rule
                persistChange(repeats = next) { _repeats.value = next }
            }
            if (saved) {
                expandRepeats()
                LiveTvNotice.show(manualMessage)
            }
        }
        return context.inAppLanguage().getString(R.string.iptv_rec_schedule_saving)
    }

    private fun manualRecordingMessage(title: String, startMs: Long, days: Set<Int>): String {
        val time = java.text.SimpleDateFormat("h:mm a", java.util.Locale.getDefault()).format(java.util.Date(startMs))
        return when (RepeatRule.daysKind(days)) {
            RepeatRule.DaysKind.LIST -> context.inAppLanguage().getString(
                R.string.iptv_rec_manual_recording_on_days, title, RepeatRule.daysLabel(context, days), time
            )
            else -> context.inAppLanguage().getString(
                R.string.iptv_rec_manual_recording, title,
                RepeatRule.daysLabel(context, days).lowercase(), time
            )
        }
    }

    /** Stops a repeating recording (and cancels the airings it set that haven't started). */
    fun removeRepeat(id: String) {
        scope.launch {
            mutex.withLock {
                val repeats = _repeats.value.filterNot { it.id == id }
                val gone = _schedules.value.filter { it.seriesId == id }
                val schedules = _schedules.value - gone.toSet()
                persistChange(schedules = schedules, repeats = repeats) {
                    _repeats.value = repeats
                    _schedules.value = schedules
                    gone.forEach { disarm(it) }
                }
            }
        }
    }

    /**
     * Sets [program] on [channel] to record. A show on now on a channel without catch-up starts
     * recording straight away. Returns a message to show.
     */
    fun add(channel: LiveChannel, program: EpgProgram, seriesId: String? = null): String {
        val (s, message) = prepare(channel, program, seriesId)
        if (s == null) return message
        scope.launch { insert(s, onSaved = { LiveTvNotice.show(message) }) }
        return context.inAppLanguage().getString(R.string.iptv_rec_schedule_saving)
    }

    private suspend fun currentGuideOffset(): Long? = try {
        prefs.currentSettings().epgOffsetMinutes * 60_000L
    } catch (_: java.io.IOException) {
        null
    }

    private suspend fun RecordingSchedule.withGuideDetails(guideOffsetMs: Long? = null): RecordingSchedule {
        if (!guideDescriptionText(description).isNullOrBlank()) return this
        val offset = guideStartMs?.let { startMs - it } ?: guideOffsetMs ?: currentGuideOffset() ?: return this
        val listing = EpgProgram(startMs, stopMs, title, description, episode = episode,
            providerProgramId = providerProgramId, providerSourceIdentity = providerSourceIdentity)
        val full = listing.withRecordingGuideDetails(offset) { repository.recordingProgramDetails(channel.key, it) }
        return copy(episode = full.episode, description = full.description, guideStartMs = startMs - offset)
    }

    /** Puts a show in the list (unless that airing is already in it) and sets its alarm. */
    private suspend fun insert(schedule: RecordingSchedule, guideOffsetMs: Long? = null, matchKeyword: Boolean = false, onSaved: (() -> Unit)? = null) {
        val s = schedule.withGuideDetails(guideOffsetMs)
        mutex.withLock {
            if (_schedules.value.any {
                    it.channel.key == s.channel.key && (it.startMs == s.startMs ||
                        matchKeyword && s.guideStartMs != null && it.guideStartMs == s.guideStartMs)
                }) return@withLock
            if (matchKeyword) {
                // The guide lookup above suspended. The user may have removed the rule or canceled
                // this airing through another rule while it was in progress.
                val rule = _series.value.firstOrNull { it.id == s.seriesId && it.matchKeyword } ?: return@withLock
                val guideStart = s.guideStartMs ?: s.startMs
                if (s.startMs <= System.currentTimeMillis() || guideStart in rule.skippedStarts ||
                    recorder.recordings.value.any { it.channelKey == s.channel.key && it.programStartMs == s.startMs }
                ) return@withLock
            }
            val next = (_schedules.value + s).sortedBy { it.startMs }
            if (!persistChange(schedules = next) { _schedules.value = next }) return@withLock
            arm(s)
            onSaved?.invoke()
        }
    }

    /**
     * The recording for [program] and the message to show; null when it records straight away
     * (on now, no catch-up) or can't record.
     */
    private fun prepare(
        channel: LiveChannel,
        program: EpgProgram,
        seriesId: String?,
        startImmediately: Boolean = true
    ): Pair<RecordingSchedule?, String> {
        val now = System.currentTimeMillis()
        val useCatchup = channel.catchup != null && (channel.catchup.days > 0) &&
            (channel.stalkerRef == null || (!program.providerProgramId.isNullOrBlank() &&
                program.providerSourceIdentity == channel.stalkerRef.sourceIdentity))
        val title = cleanTitle(program.title)
        val (padPre, padPost) = paddingFor(seriesId)
        if (program.stopMs <= now && !useCatchup) return null to context.inAppLanguage().getString(R.string.iptv_rec_show_already_on)
        val s = RecordingSchedule(
            id = "s" + System.nanoTime(),
            channel = ChannelSnapshot.of(channel),
            title = title,
            episode = program.episode,
            description = program.description,
            startMs = program.startMs,
            stopMs = program.stopMs,
            useCatchup = useCatchup,
            seriesId = seriesId,
            preMs = padPre,
            postMs = padPost,
            providerProgramId = program.providerProgramId,
            providerSourceIdentity = program.providerSourceIdentity,
            isNew = isNew(program),
        )
        if (startImmediately && !useCatchup && now >= program.startMs) {
            // On now, no catch-up: record from now.
            val running = recorder.activeFor(channel.key)
            if (running == null) {
                scope.launch {
                    val full = s.withGuideDetails()
                    recorder.awaitSettings()
                    runCatching {
                        recorder.start(channel, channel.url, title, full.episode, full.description,
                            program.startMs, program.stopMs, program.stopMs + padPost,
                            onFinished = { seriesId?.let { keepOnlyNewest(it) } }, seriesId = seriesId)
                    }.onFailure { LiveTvNotice.show(context.inAppLanguage().getString(R.string.iptv_rec_couldnt_start_recording, title, it.message ?: context.inAppLanguage().getString(R.string.iptv_rec_start_failure_storage))) }
                }
                return null to context.inAppLanguage().getString(R.string.iptv_rec_starting_recording_now, title)
            }
            if (running.programStartMs == program.startMs) return null to context.inAppLanguage().getString(R.string.iptv_guide_already_recording)
            // The channel is still recording something else (the extra time after the show before):
            // set this one like any other, and it starts when that recording ends.
        }
        val clash = clashWith(s)
        val whenText = timeLabel(program.startMs)
        return s to when {
            clash != null -> context.inAppLanguage().getString(R.string.iptv_rec_set_overlap, title, whenText, clash.title)
            useCatchup && program.stopMs <= now -> context.inAppLanguage().getString(R.string.iptv_rec_saving_from_catchup, title)
            useCatchup -> context.inAppLanguage().getString(R.string.iptv_rec_set_catchup, title, whenText)
            else -> context.inAppLanguage().getString(R.string.iptv_rec_set_to_record, title, whenText)
        }
    }

    /**
     * Shows and series set to record on a playlist that has been deleted can never record: they
     * go when it's deleted (or at start, for ones deleted before). Not while there are no
     * playlists at all at start (a fresh install or a restore on its way), only when the last
     * one is deleted while the app is open.
     */
    private suspend fun forgetDeletedPlaylists() {
        var hadAny = false
        prefs.playlists.map { list -> list.mapTo(HashSet()) { it.id } }.distinctUntilChanged().collect { ids ->
            if (ids.isEmpty() && !hadAny) return@collect
            hadAny = ids.isNotEmpty()
            mutex.withLock {
                fun gone(c: ChannelSnapshot) = c.sourceId.isNotEmpty() && c.sourceId !in ids
                val deadSchedules = _schedules.value.filter { gone(it.channel) }
                val deadSeries = _series.value.filter { gone(it.channel) }
                val deadRepeats = _repeats.value.filter { gone(it.channel) }
                if (deadSchedules.isEmpty() && deadSeries.isEmpty() && deadRepeats.isEmpty()) return@withLock
                deadSchedules.forEach { disarm(it) }
                _schedules.value = _schedules.value - deadSchedules.toSet()
                _series.value = _series.value - deadSeries.toSet()
                _repeats.value = _repeats.value - deadRepeats.toSet()
                save()
                Log.i(TAG, "Deleted playlists: took out ${deadSchedules.size} scheduled recordings and ${deadSeries.size} series")
            }
        }
    }

    /** Cancels a scheduled show. */
    fun cancel(channelKey: String, startMs: Long) {
        val base = com.nuvio.tv.livetv.model.ChannelPlacement.baseKeyOf(channelKey)
        scope.launch {
            mutex.withLock {
                val gone = _schedules.value.filter { it.channel.key == base && it.startMs == startMs }
                cancelLocked(gone)
            }
        }
    }

    fun cancel(id: String) {
        scope.launch {
            mutex.withLock {
                cancelLocked(_schedules.value.filter { it.id == id })
            }
        }
    }

    // Stage the cancellation markers with the schedule before touching alarms.
    private fun cancelLocked(gone: List<RecordingSchedule>) {
        if (gone.isEmpty()) return
        var rules = _series.value
        var repeats = _repeats.value
        for (item in gone) {
            val updated = markSeen(item, rules, repeats)
            rules = updated.first
            repeats = updated.second
        }
        val schedules = _schedules.value - gone.toSet()
        persistChange(schedules, rules, repeats) {
            _series.value = rules
            _repeats.value = repeats
            _schedules.value = schedules
            gone.forEach { disarm(it) }
        }
    }

    /**
     * Record series: every episode of this show's title on this channel ([newOnly]: only the
     * airings the guide marks as new). The airing it was picked from is recorded too when it
     * counts (it may be on now), so a later repeat of that episode isn't recorded instead.
     */
    fun addSeries(channel: LiveChannel, program: EpgProgram, newOnly: Boolean = false): String {
        val title = cleanTitle(program.title)
        seriesFor(channel.key, title)?.let { return context.inAppLanguage().getString(R.string.iptv_rec_already_set, title) }
        val rule = SeriesRule("r" + System.nanoTime(), ChannelSnapshot.of(channel), title, newOnly = newOnly)
        val now = System.currentTimeMillis()
        val takePicked = program.stopMs > now && (!newOnly || isNew(program))
        val savedMessage = if (newOnly) context.inAppLanguage().getString(R.string.iptv_rec_recording_new_episodes_on, title, channel.name)
            else context.inAppLanguage().getString(R.string.iptv_rec_recording_every_on, title, channel.name)
        scope.launch {
            val saved = mutex.withLock {
                val next = _series.value + rule
                persistChange(rules = next) { _series.value = next }
            }
            if (!saved) return@launch
            LiveTvNotice.show(savedMessage)
            var pickedEp: String? = null
            if (takePicked) {
                val (s, _) = prepare(channel, program, rule.id)
                s?.let { insert(it) }
                pickedEp = episodeKey(program.episode)
                if (s == null) pickedEp?.let { ep ->
                    // Recording now: remember the episode, so its repeats are skipped.
                    mutex.withLock {
                        _series.value = _series.value.map { r -> if (r.id == rule.id) r.copy(seen = r.seen + ep) else r }
                        save()
                    }
                }
            }
            expandSeries()
        }
        return context.inAppLanguage().getString(R.string.iptv_rec_schedule_saving)
    }

    /** Records upcoming guide airings with a title containing [keyword] on this channel. */
    suspend fun addKeyword(channel: LiveChannel, keyword: String): KeywordRecordingResult = withContext(Dispatchers.IO) {
        val title = recordingKeywordPhrase(keyword)
        val rule = SeriesRule("r" + System.nanoTime(), ChannelSnapshot.of(channel), title, matchKeyword = true)
        if (rule.keyword.isEmpty()) return@withContext KeywordRecordingResult.INVALID
        val added = mutex.withLock {
            loadLocked()
            if (_series.value.any { it.matchKeyword && it.channel.key == rule.channel.key && it.keyword == rule.keyword }) {
                false
            } else {
                val rules = _series.value + rule
                writeSchedules(rules)
                _series.value = rules
                true
            }
        }
        if (!added) return@withContext KeywordRecordingResult.ALREADY_EXISTS
        scope.launch { expandSeries() }
        KeywordRecordingResult.ADDED
    }

    /** New episodes only, or every episode, for a series. */
    fun setNewOnly(seriesId: String, newOnly: Boolean) {
        scope.launch {
            mutex.withLock {
                if (_series.value.any { it.id == seriesId && it.matchKeyword }) return@launch
                val rules = _series.value.map { if (it.id == seriesId) it.copy(newOnly = newOnly) else it }
                val now = System.currentTimeMillis()
                val gone = if (newOnly) _schedules.value.filter {
                    it.seriesId == seriesId && it.startMs > now && it.isNew == false
                } else emptyList()
                val schedules = _schedules.value - gone.toSet()
                persistChange(schedules = schedules, rules = rules) {
                    _series.value = rules
                    _schedules.value = schedules
                    gone.forEach { disarm(it) }
                }
            }
            if (!newOnly) expandSeries()
        }
    }

    /**
     * A series' own extra time before / after each episode, in minutes (-1 = the Recordings
     * setting). Episodes it has already set that haven't started yet move to the new times.
     */
    fun setPadding(seriesId: String, preMin: Int, postMin: Int) {
        scope.launch {
            mutex.withLock {
                val rules = _series.value.map { if (it.id == seriesId) it.copy(preMin = preMin, postMin = postMin) else it }
                val pre = preMin.takeIf { it >= 0 }?.let { it * 60_000L } ?: padPreMs
                val post = postMin.takeIf { it >= 0 }?.let { it * 60_000L } ?: padPostMs
                val changed = _schedules.value.filter { it.seriesId == seriesId && (it.preMs != pre || it.postMs != post) }
                val updated = changed.associate { it.id to it.copy(preMs = pre, postMs = post) }
                val schedules = _schedules.value.map { updated[it.id] ?: it }
                persistChange(schedules = schedules, rules = rules) {
                    _series.value = rules
                    _schedules.value = schedules
                    changed.forEach { disarm(it) }
                    updated.values.forEach { arm(it) }
                }
            }
        }
    }

    // ------------------------------------------------------------------ backup channels

    /** Turns a series' backup channels off (or back to automatic). */
    fun setBackupsOff(seriesId: String, off: Boolean) {
        scope.launch {
            mutex.withLock {
                _series.value = _series.value.map { if (it.id == seriesId) it.copy(backupsOff = off) else it }
                save()
            }
        }
    }

    /** Ticks ([use]) or unticks one copy in a series' Backup Channels; ticking one also turns backups on. */
    fun setBackupUsed(seriesId: String, channelKey: String, use: Boolean) {
        scope.launch {
            mutex.withLock {
                _series.value = _series.value.map { r ->
                    if (r.id != seriesId) r
                    else if (use) r.copy(backupsOff = false, backupSkip = r.backupSkip - channelKey)
                    else r.copy(backupSkip = (r.backupSkip + channelKey).distinct())
                }
                save()
            }
        }
    }

    /**
     * The same channel in your other playlists, for a series' Backup Channels: the copies the Backups
     * list finds, from the same country only (locked groups and playlists this profile doesn't show
     * left out), in your Channel Order. Only copies with catch-up can be used.
     */
    suspend fun backupCopies(rule: SeriesRule): List<SeriesBackupCopy> = withContext(Dispatchers.Default) {
        val channels = repository.guideChannels.value
        val main = channels.firstOrNull { it.key == rule.channel.key } ?: rule.channel.toChannel()
        val settings = prefs.currentSettings()
        val user = runCatching { prefs.userState.first() }.getOrNull()
        val locked = user?.lockedGroups.orEmpty()
        val names = prefs.currentPlaylists().associate { it.id to it.name }
        val cache = com.nuvio.tv.livetv.ui.GuideStationCache.fileIn(context.cacheDir)
        val found = com.nuvio.tv.livetv.ui.ChannelFamilies.load(channels, cache)
            .sameCountry(com.nuvio.tv.livetv.model.ChannelPlacement.baseKeyOf(main.key)).asSequence()
            .filter { it.sourceId != main.sourceId && !com.nuvio.tv.livetv.model.BackupOrder.isAddon(it) }
            .filter { user?.hidesPlaylistOf(it) != true }
            .filter { !com.nuvio.tv.livetv.parental.ParentalControls.isLocked(it.groupId, it.group, settings, locked) }
            .distinctBy { com.nuvio.tv.livetv.model.ChannelPlacement.baseKeyOf(it.key) }
            .toList()
        com.nuvio.tv.livetv.model.BackupOrder.organize(found, settings, names) { it }.flatMap { it.channels }.map { c ->
            val days = c.catchup?.days ?: 0
            SeriesBackupCopy(
                channel = c,
                playlistName = names[c.sourceId] ?: c.sourceName,
                catchupDays = days,
                usable = days > 0,
                skipped = com.nuvio.tv.livetv.model.ChannelPlacement.baseKeyOf(c.key) in rule.backupSkip,
            )
        }
    }

    /**
     * A series episode whose catch-up failed on its channel (out of tries, or no catch-up there any
     * more): sets it again on the series' next backup copy, with a fresh set of tries. False when
     * there's none left to try (backups off, none found, none with catch-up that still keeps it).
     */
    private suspend fun tryBackup(s: RecordingSchedule): Boolean {
        if (!s.useCatchup) return false
        val rule = _series.value.firstOrNull { it.id == s.seriesId } ?: return false
        if (rule.matchKeyword || rule.backupsOff) return false
        val now = System.currentTimeMillis()
        val tried = (s.tried + s.channel.key).distinct()
        val copies = runCatching { backupCopies(rule) }.getOrDefault(emptyList())
            .filter { it.usable && !it.skipped && com.nuvio.tv.livetv.model.ChannelPlacement.baseKeyOf(it.channel.key) !in tried }
        for (copy in copies) {
            val ch = copy.channel
            // The provider has to still keep the show.
            if (s.stopMs + copy.catchupDays * 24 * 60 * 60_000L - 60 * 60_000L <= now) continue
            // The same airing in this copy's own guide (its times can be a few minutes off).
            val listing = runCatching { repository.listingsBetween(ch.key, s.startMs - 45 * 60_000L, s.stopMs + 45 * 60_000L) }
                .getOrDefault(emptyList())
                .filter { LiveTvRepository.normalize(cleanTitle(it.title)) == rule.norm }
                .minByOrNull { kotlin.math.abs(it.startMs - s.startMs) }
                ?.takeIf { kotlin.math.abs(it.startMs - s.startMs) <= 30 * 60_000L }
            val stalker = ch.stalkerRef
            if (stalker != null && (listing?.providerProgramId.isNullOrBlank() || listing?.providerSourceIdentity != stalker.sourceIdentity)) continue
            val next = s.copy(
                id = "s" + System.nanoTime(),
                channel = ChannelSnapshot.of(ch),
                startMs = listing?.startMs ?: s.startMs,
                stopMs = listing?.stopMs ?: s.stopMs,
                attempts = 0,
                nextTryMs = now,
                providerProgramId = listing?.providerProgramId,
                providerSourceIdentity = listing?.providerSourceIdentity,
                tried = tried,
            )
            val added = mutex.withLock {
                val rest = _schedules.value.filterNot { it.id == s.id }
                if (rest.any { it.channel.key == next.channel.key && it.startMs == next.startMs }) return@withLock false
                _schedules.value = (rest + next).sortedBy { it.startMs }
                save()
                arm(next)
                true
            }
            if (!added) continue
            val from = prefs.currentPlaylists().firstOrNull { it.id == s.channel.sourceId }?.name ?: s.channel.name
            val message = context.inAppLanguage().getString(com.nuvio.tv.R.string.iptv_series_backup_switching, s.title, from, copy.playlistName)
            LiveTvNotice.show(message)
            com.nuvio.tv.livetv.model.LiveTvLoadReport.add(message)
            return true
        }
        return false
    }

    /** Stops a series rule (and cancels the airings it set that haven't started). */
    fun removeSeries(id: String) {
        scope.launch {
            mutex.withLock {
                val rules = _series.value.filterNot { it.id == id }
                val gone = _schedules.value.filter { it.seriesId == id }
                val schedules = _schedules.value - gone.toSet()
                persistChange(schedules = schedules, rules = rules) {
                    _series.value = rules
                    _schedules.value = schedules
                    gone.forEach { disarm(it) }
                }
            }
        }
    }

    /** "Keep the last N" for a series. */
    fun setKeep(seriesId: String, keepLast: Int) {
        scope.launch {
            mutex.withLock {
                _series.value = _series.value.map { if (it.id == seriesId) it.copy(keepLast = keepLast) else it }
                save()
            }
            keepOnlyNewest(seriesId)
        }
    }

    /** Deletes a series' older recordings past its "keep the last N". */
    private fun keepOnlyNewest(seriesId: String) {
        val keep = _series.value.firstOrNull { it.id == seriesId }?.keepLast ?: return
        if (keep <= 0) return
        recorder.recordings.value
            // Another TV's recordings (on the network folder) are that TV's to keep or drop.
            // Only finished recordings count: a failed one must not push out a good one.
            .filter { it.seriesId == seriesId && it.status == RecordingStatus.DONE && !it.fromOtherTv }
            .sortedByDescending { it.programStartMs.takeIf { s -> s > 0 } ?: it.startedAtMs }
            // By airing: a show cut off and carried on is two recordings of one episode.
            .groupBy { if (it.programStartMs > 0) "${it.channelKey}@${it.programStartMs}" else it.id }
            .values.drop(keep).flatten()
            .filterNot { it.keepForever }
            .forEach { recorder.delete(it.id) }
    }

    /** Another live recording on the same provider at the same time, if any. */
    private fun clashWith(s: RecordingSchedule): RecordingSchedule? {
        if (s.useCatchup) return null
        return _schedules.value.firstOrNull {
            it.id != s.id && !it.useCatchup && it.channel.sourceId == s.channel.sourceId &&
                it.startMs < s.stopMs && s.startMs < it.stopMs
        }
    }

    // ------------------------------------------------------------------ series

    private suspend fun expandSeries() = expandLock.withLock {
        val rules = _series.value
        if (rules.isEmpty()) return@withLock
        // Episodes already recorded are skipped, so the saved recordings must be known first.
        recorder.awaitLibrary()
        val now = System.currentTimeMillis()
        val keywordGuideOffset = if (rules.any(SeriesRule::matchKeyword)) currentGuideOffset() ?: 0L else 0L
        for (rule in rules) {
            val listings = runCatching { repository.upcomingListings(rule.channel.key, days = 7) }.getOrDefault(emptyList())
            val channel = repository.channels.value.firstOrNull { it.key == rule.channel.key } ?: rule.channel.toChannel()
            if (rule.matchKeyword) {
                expandKeyword(rule, channel, listings, now, keywordGuideOffset)
                continue
            }
            val airings = listings.filter { LiveTvRepository.normalize(cleanTitle(it.title)) == rule.norm && it.stopMs > now }
            dropMovedAirings(rule, listings, airings, now)
            // Episodes set in this pass (and the ones set before it, which are in the list now:
            // each one is put in the list before the next airing is looked at).
            val setNow = mutableSetOf<String>()
            airings.forEach { p ->
                // New episodes only: repeats (airings without the guide's NEW mark) are left out.
                if (rule.newOnly && !isNew(p)) return@forEach
                // The episode by its season and episode number from the guide, however the guide
                // writes it ("S02E05", "S2 E5", "1.4."): a repeat of one recorded before (even
                // one deleted since) or already set is skipped. Airings without an episode
                // number are all recorded, as before.
                val ep = episodeKey(p.episode)
                val current = _series.value.firstOrNull { it.id == rule.id } ?: return@forEach
                val already = _schedules.value.any { it.channel.key == rule.channel.key && it.startMs == p.startMs } ||
                    recorder.recordings.value.any { it.channelKey == rule.channel.key && it.programStartMs == p.startMs } ||
                    (ep != null && (ep in current.seen || ep in setNow ||
                        _schedules.value.any { it.seriesId == rule.id && episodeKey(it.episode) == ep } ||
                        recorder.recordings.value.any {
                            (it.seriesId == rule.id || it.channelKey == rule.channel.key) && episodeKey(it.episode) == ep &&
                                LiveTvRepository.normalize(cleanTitle(it.title)) == rule.norm
                        }))
                if (already || p.startMs <= now) return@forEach
                ep?.let { setNow.add(it) }
                // upcomingListings returns the guide's stored times, before the UI offset.
                prepare(channel, p, rule.id).first?.let { insert(it, guideOffsetMs = 0L) }
            }
        }
    }

    /**
     * A series episode still waiting whose time now holds something else in the guide, while the
     * same episode is listed at another time: it has moved, so the old time goes and the pass sets
     * the new one. An old time with no listing at all is left alone (the guide may be incomplete).
     */
    private suspend fun dropMovedAirings(rule: SeriesRule, listings: List<EpgProgram>, airings: List<EpgProgram>, now: Long) =
        mutex.withLock {
            val moved = _schedules.value.filter { s ->
                val ep = episodeKey(s.episode)
                s.seriesId == rule.id && ep != null && s.channel.key == rule.channel.key && s.startMs > now &&
                    s.attempts == 0 && s.nextTryMs == 0L && s.tried.isEmpty() &&
                    airings.none { it.startMs == s.startMs } &&
                    listings.any { it.startMs <= s.startMs && s.startMs < it.stopMs } &&
                    airings.any { it.startMs > now && episodeKey(it.episode) == ep && (!rule.newOnly || isNew(it)) }
            }
            if (moved.isEmpty()) return@withLock
            val schedules = _schedules.value - moved.toSet()
            persistChange(schedules = schedules) {
                _schedules.value = schedules
                moved.forEach { disarm(it) }
            }
        }

    private suspend fun expandKeyword(
        rule: SeriesRule,
        channel: LiveChannel,
        listings: List<EpgProgram>,
        now: Long,
        guideOffset: Long
    ) {
        for (listing in listings) {
            val program = listing.copy(startMs = listing.startMs + guideOffset, stopMs = listing.stopMs + guideOffset)
            if (program.startMs <= now || program.startMs > now + KEYWORD_LOOKAHEAD_MS || program.stopMs <= program.startMs) continue
            if (listing.startMs in rule.skippedStarts || !rule.matchesKeyword(listing.title)) continue
            if (isScheduled(channel.key, program) || recorder.recordings.value.any {
                    it.channelKey == channel.key && it.programStartMs == program.startMs
                }) continue
            // A listing may reach its start time during expansion. Use the queued path so the
            // rule and airing can always be checked (and canceled) before the alarm is armed.
            val schedule = prepare(channel, program, rule.id, startImmediately = false).first ?: continue
            insert(schedule.copy(guideStartMs = listing.startMs), matchKeyword = true)
        }
    }

    /** Sets the next week of airings of each repeating recording. */
    private suspend fun expandRepeats() {
        val rules = _repeats.value
        if (rules.isEmpty()) return
        val now = System.currentTimeMillis()
        for (rule in rules) {
            val channel = repository.channels.value.firstOrNull { it.key == rule.channel.key } ?: rule.channel.toChannel()
            for (dayAhead in 0..7) {
                val cal = java.util.Calendar.getInstance().apply {
                    timeInMillis = now
                    add(java.util.Calendar.DAY_OF_YEAR, dayAhead)
                    set(java.util.Calendar.HOUR_OF_DAY, rule.minuteOfDay / 60)
                    set(java.util.Calendar.MINUTE, rule.minuteOfDay % 60)
                    set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
                }
                if (cal.get(java.util.Calendar.DAY_OF_WEEK) !in rule.days) continue
                val start = cal.timeInMillis
                val stop = start + rule.lengthMin * 60_000L
                // Only airings still to come (one on now is recorded by the alarm already set).
                if (start <= now || start in rule.skipped) continue
                if (_schedules.value.any { it.channel.key == rule.channel.key && it.startMs == start }) continue
                if (recorder.recordings.value.any { it.channelKey == rule.channel.key && it.programStartMs == start }) continue
                val program = EpgProgram(startMs = start, stopMs = stop, title = rule.title)
                prepare(channel, program, rule.id).first?.let { insert(it) }
            }
        }
    }

    /**
     * [running] is an earlier show that holds [next]'s channel. If it only holds it for the extra
     * time after its own end, it ends when [next] needs the channel, and never before its own
     * show is over. A stop time picked by hand is left alone. Returns the new stop time, or null
     * if nothing changed.
     */
    private fun giveWay(running: LiveTvRecording, next: RecordingSchedule): Long? {
        if (running.fromCatchup || running.programStopMs <= 0L || running.programStartMs >= next.startMs) return null
        val extra = running.stopAtMs - running.programStopMs
        if (extra != paddingFor(running.seriesId).second && extra != next.post) return null
        val needed = maxOf(running.programStopMs, next.startMs, System.currentTimeMillis())
        if (needed >= running.stopAtMs) return null
        recorder.extend(running.id, needed)
        return needed
    }

    /** Starts [waiting] the moment the recording [earlierId] ends. Its own retry stays set in case. */
    private fun startWhenEnded(earlierId: String, waiting: RecordingSchedule) {
        scope.launch {
            recorder.recordings.first { list -> list.none { it.id == earlierId && it.isRecording } }
            val due = mutex.withLock {
                // Gone or changed since: started by its retry, edited or cancelled.
                if (waiting !in _schedules.value) return@withLock false
                val ready = waiting.copy(nextTryMs = System.currentTimeMillis())
                _schedules.value = _schedules.value.map { if (it == waiting) ready else it }
                save()
                true
            }
            if (due) fire(waiting.id)
        }
    }

    // ------------------------------------------------------------------ alarms

    private fun fireTime(s: RecordingSchedule): Long =
        if (s.nextTryMs > 0) s.nextTryMs
        else if (s.useCatchup) s.stopMs + CATCHUP_DELAY_MS
        else s.startMs - s.pre

    private fun armAll() {
        val now = System.currentTimeMillis()
        _schedules.value.forEach { s ->
            if (!s.useCatchup && s.stopMs < now) {
                // Missed while the box was off.
                scope.launch { drop(s, context.inAppLanguage().getString(R.string.iptv_rec_missed_off, s.title)) }
            } else arm(s)
        }
    }

    /** When a schedule will start: recording, or saving from catch-up (for the Recordings screen). */
    fun startsAt(s: RecordingSchedule): Long = fireTime(s)

    /**
     * Anything whose time has already passed but is still waiting (its alarm came late or not at
     * all: the box was asleep, the app was force stopped, or Android held the alarm back) starts
     * now. Called when the Recordings screen opens.
     */
    fun fireOverdue() {
        val now = System.currentTimeMillis()
        _schedules.value.filter { fireTime(it) < now - 60_000L }.forEach { fire(it.id) }
    }

    private fun pending(s: RecordingSchedule): PendingIntent {
        val intent = Intent(context, RecordingAlarmReceiver::class.java).setAction(ACTION_FIRE).putExtra(EXTRA_ID, s.id)
        return PendingIntent.getBroadcast(
            context, s.id.hashCode(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun arm(s: RecordingSchedule) {
        val at = fireTime(s)
        if (at <= System.currentTimeMillis()) { scope.launch { fire(s.id) }; return }
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        runCatching {
            val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
            if (exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending(s))
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending(s))
        }.onFailure { Log.w(TAG, "Couldn't set the alarm for ${s.title}", it) }
    }

    private fun disarm(s: RecordingSchedule) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        runCatching { am.cancel(pending(s)) }
    }

    /** An alarm may be the first thing to wake the app after it was closed. */
    fun resumeAndFire(id: String) {
        scope.launch {
            runCatching { resumeInterrupted() }.onFailure { Log.w(TAG, "Couldn't carry on a cut off recording", it) }
            fire(id)
        }
    }

    /** An alarm went off (or a time already passed): start the recording or the download. */
    fun fire(id: String) {
        scope.launch {
            if (!started) { load() }
            val (pending, matchKeyword) = mutex.withLock {
                val schedule = _schedules.value.firstOrNull { it.id == id }
                schedule to _series.value.any { schedule != null && it.id == schedule.seriesId && it.matchKeyword }
            }
            if (pending == null) { recorder.stopServiceIfIdle(); return@launch }
            // Older queued recordings may only have a guide-grid title and time.
            val s = pending.withGuideDetails()
            if (_schedules.value.none { it == pending }) { recorder.stopServiceIfIdle(); return@launch }
            val now = System.currentTimeMillis()
            if (!s.useCatchup) {
                if (now >= s.stopMs) { drop(s, context.inAppLanguage().getString(R.string.iptv_rec_missed, s.title)); return@launch }
                // Too early (the alarm came early): set it again.
                if (now < s.startMs - s.pre - 60_000L || (matchKeyword && now < s.nextTryMs)) {
                    arm(s); recorder.stopServiceIfIdle(); return@launch
                }
                val channel = freshChannel(s.channel)
                recorder.awaitSettings()
                val recording = recorder.start(channel, channel.url, s.title, s.episode, s.description, s.startMs, s.stopMs, s.stopMs + s.post,
                    onFinished = { rec -> s.seriesId?.let { keepOnlyNewest(it) } }, seriesId = s.seriesId)
                if (recording.isRecording && recording.programStartMs != s.startMs) {
                    // The recorder kept the channel's earlier airing, which may still have padding
                    // left. It gives that up for this one; retry when it ends, while this airing
                    // can still be recorded.
                    val shortened = giveWay(recording, s)
                    val at = System.currentTimeMillis()
                    val retryAt = minOf(s.stopMs,
                        if (shortened != null) maxOf(shortened, at) + KEYWORD_LIVE_RETRY_MS
                        else maxOf(recording.stopAtMs, at + KEYWORD_LIVE_RETRY_MS))
                    val retry = s.copy(nextTryMs = retryAt)
                    mutex.withLock {
                        if (pending !in _schedules.value) return@withLock
                        _schedules.value = _schedules.value.map { if (it == pending) retry else it }
                        save()
                        arm(retry)
                        // Don't sit out the retry's margin: start this one as the earlier one ends.
                        if (recorder.recordings.value.any { it.id == recording.id && it.isRecording }) {
                            startWhenEnded(recording.id, retry)
                        }
                    }
                    recorder.stopServiceIfIdle()
                    return@launch
                }
                if (!matchKeyword) markSeen(s)
                remove(s)
                if (recording.status != RecordingStatus.FAILED) {
                    LiveTvNotice.show(context.inAppLanguage().getString(R.string.iptv_rec_recording_on_channel, s.title, channel.name))
                }
                if (_repeats.value.any { it.id == s.seriesId }) expandRepeats()
                return@launch
            }
            // Catch-up: download the whole show.
            val channel = freshChannel(s.channel)
            val catchup = channel.catchup ?: s.channel.catchup
            val stalkerArchive = channel.stalkerRef?.let { ref ->
                if (s.providerSourceIdentity != ref.sourceIdentity) {
                    if (!tryBackup(s)) drop(s, context.inAppLanguage().getString(R.string.iptv_rec_couldnt_save_portal_changed, s.title))
                    return@launch
                }
                val programId = s.providerProgramId?.takeIf { it.isNotBlank() }
                    ?: run {
                        if (!tryBackup(s)) drop(s, context.inAppLanguage().getString(R.string.iptv_rec_couldnt_save_archive_id, s.title))
                        return@launch
                    }
                ref.copy(kind = StalkerContentKind.ARCHIVE, command = "", programId = programId)
            }
            val settings = prefs.currentSettings()
            val playlist = prefs.currentPlaylists().firstOrNull { it.id == channel.sourceId }
            // Not known yet: look it up first (as when watching), so the saved show is the right one.
            val zone = playlist?.catchupZone?.takeIf { it.isNotBlank() }
                ?: if (stalkerArchive == null) kotlinx.coroutines.withTimeoutOrNull(10_000L) { repository.learnServerZone(channel) } else null
            // As when watching catch-up: the guide's shift off, the playlist's catch-up shift on.
            val overrides = runCatching { prefs.userState.first().epgOverrides }.getOrDefault(emptyMap())
            val globalGuideOffset = if (matchKeyword && s.guideStartMs != null) s.startMs - s.guideStartMs
                else settings.epgOffsetMinutes * 60_000L
            val shift = repository.guideShiftMs(channel, overrides) +
                globalGuideOffset - settings.catchupShiftMinutes * 60_000L -
                (playlist?.catchupShiftMinutes ?: 0) * 60_000L
            val url = if (stalkerArchive != null) channel.url else catchup?.let {
                // Same kind of link as watching (the catch-up setting): HLS comes as pieces, which
                // providers send at full speed; one long TS stream is often sent at viewing speed
                // or slower. The TS link stays as the fall-back if the HLS one sends nothing.
                CatchupUrlBuilder.build(channel.url, it, s.startMs - s.pre - shift, s.stopMs + s.post - shift, now,
                    preferHls = when (playlist?.catchupFormat) {
                        "hls" -> true
                        "ts" -> false
                        else -> settings.catchupPreferHls
                    }, serverTimezone = zone)
            }
            if (url == null) {
                // No catch-up link after all: nothing to download.
                if (!tryBackup(s)) drop(s, context.inAppLanguage().getString(R.string.iptv_rec_couldnt_save_no_catchup, s.title))
                return@launch
            }
            recorder.awaitSettings()
            // One catch-up download per provider at a time, oldest show first: most accounts allow
            // one connection, and a second download made the provider close the first part way
            // (back-to-back shows of a series each came out a few minutes short).
            val started = catchupStartLock.withLock {
                val now2 = System.currentTimeMillis()
                // An earlier show of this provider that's due, or waiting its turn (a retry after a
                // failure, half an hour away, doesn't hold the others up).
                val earlierWaiting = _schedules.value.any { o ->
                    o.id != s.id && o.useCatchup && o.channel.sourceId == channel.sourceId &&
                        o.startMs < s.startMs && o.stopMs + CATCHUP_DELAY_MS <= now2 &&
                        fireTime(o) <= now2 + QUEUE_WAIT_MS
                }
                if (recorder.catchupBusy(channel.sourceId) || earlierWaiting) return@withLock null
                if (!remove(s, requirePresent = matchKeyword)) return@withLock null
                if (!matchKeyword) markSeen(s)
                if (_repeats.value.any { it.id == s.seriesId }) scope.launch { expandRepeats() }
                recorder.start(
                channel, url, s.title, s.episode, s.description, s.startMs, s.stopMs,
                stopAtMs = now + (s.stopMs - s.startMs) * 3 + 30 * 60_000L,
                finite = true,
                fallbacks = if (stalkerArchive == null) CatchupUrlBuilder.alternatives(url, zone) else emptyList(),
                seriesId = s.seriesId,
                // Cut off part way: the rest of the show, from a little before where it got to
                // (catch-up links often go by the minute, so a few seconds may repeat).
                resumeFrom = if (stalkerArchive != null) null else { doneMs ->
                    catchup?.let {
                        val from = s.startMs - s.pre - shift + doneMs - 30_000L
                        CatchupUrlBuilder.build(channel.url, it, from, s.stopMs + s.post - shift, System.currentTimeMillis(),
                            preferHls = false, serverTimezone = zone)
                            // Carrying on happens in the TS download: an m3u8 channel's link in its TS form.
                            ?.let { link -> CatchupUrlBuilder.tsFallback(link) ?: link }
                    }
                },
                onFinished = { rec ->
                    if (rec.status != RecordingStatus.FAILED) s.seriesId?.let { keepOnlyNewest(it) }
                    // No connection (the box asleep in standby, Wi-Fi off overnight): that's not the
                    // show's fault, so it doesn't use up a try. It's tried again while the provider
                    // still keeps the show, and straight away once the connection is back.
                    val offline = rec.status == RecordingStatus.FAILED && (!online() || looksOffline(rec))
                    val keptUntil = s.stopMs + (catchup?.days ?: 1).coerceAtLeast(1) * 24 * 60 * 60_000L - 60 * 60_000L
                    // A full or missing drive is still full or missing in half an hour: the failed
                    // recording stays in the list with its reason instead of quietly going round again.
                    val hopeless = rec.status == RecordingStatus.FAILED && !offline && storageProblem(rec)
                    if (hopeless) com.nuvio.tv.livetv.model.LiveTvLoadReport.add("\"${s.title}\": not tried again (${rec.problem})")
                    val retryable = !hopeless && (offline || s.attempts < MAX_TRIES)
                    if (rec.status == RecordingStatus.FAILED && retryable && System.currentTimeMillis() < keptUntil) {
                        // Not ready at the provider yet (or a hiccup): try again in a while.
                        recorder.delete(rec.id)
                        if (offline) com.nuvio.tv.livetv.model.LiveTvLoadReport.add("\"${s.title}\": no connection, so it's saved once the connection is back")
                        val retry = s.copy(attempts = if (offline) s.attempts else s.attempts + 1, nextTryMs = System.currentTimeMillis() + RETRY_MS)
                        scope.launch {
                            mutex.withLock {
                                if (matchKeyword) {
                                    val rule = _series.value.firstOrNull { it.id == retry.seriesId } ?: return@withLock
                                    if ((retry.guideStartMs ?: retry.startMs) in rule.skippedStarts || _schedules.value.any {
                                            it.channel.key == retry.channel.key && it.startMs == retry.startMs
                                        }) return@withLock
                                }
                                _schedules.value = (_schedules.value + retry).sortedBy { it.startMs }
                                save()
                                arm(retry)
                            }
                        }
                    } else if (rec.status == RecordingStatus.FAILED && !hopeless && !matchKeyword) {
                        // Out of tries here (or the provider no longer keeps it): the series' backup
                        // channels in other playlists, if it has any. The failed try goes once one takes over.
                        scope.launch { if (tryBackup(s)) recorder.delete(rec.id) }
                    }
                },
                expectedSec = if (stalkerArchive != null) (s.stopMs - s.startMs) / 1000.0 else (s.stopMs + s.post - (s.startMs - s.pre)) / 1000.0,
                stalkerStream = stalkerArchive,
            )
            }
            started?.let { recorder.noteSchedule(it.id, s.toJson().toString()) }
            if (started == null) {
                // Another download from this provider first: check again in a minute (not a try used up).
                val wait = s.copy(nextTryMs = System.currentTimeMillis() + QUEUE_WAIT_MS)
                mutex.withLock {
                    if (matchKeyword && _schedules.value.none { it.id == s.id }) return@withLock
                    _schedules.value = _schedules.value.map { if (it.id == s.id) wait else it }
                    save()
                    arm(wait)
                }
                recorder.stopServiceIfIdle()
            }
        }
    }

    /** Checking for and starting a catch-up download happen together (two alarms at once). */
    private val catchupStartLock = kotlinx.coroutines.sync.Mutex()

    // ------------------------------------------------------------------ connection

    private val connectivity get() = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager

    /** Whether the app can reach the internet right now (false while Android has it cut off). */
    private fun online(): Boolean = runCatching {
        val cm = connectivity ?: return@runCatching true
        val n = cm.activeNetwork ?: return@runCatching false
        cm.getNetworkCapabilities(n)?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    }.getOrDefault(true)

    /** Failures a later try can't fix by itself: the drive is full, gone, or can't be written to. */
    private fun storageProblem(rec: LiveTvRecording): Boolean =
        rec.problemCode == RecordingProblemCode.STORAGE || RecordingProblemCode.matchesStorage(rec.problem)

    /** Failures that mean "no connection at all", not "the provider said no". */
    private fun looksOffline(rec: LiveTvRecording): Boolean =
        rec.problemCode == RecordingProblemCode.OFFLINE || RecordingProblemCode.matchesOffline(rec.problem)

    @Volatile private var watchingNetwork = false

    /**
     * When the connection comes back (the box woke up), catch-up saves that are waiting for
     * their next try go now instead of at their set time.
     */
    private fun watchNetwork() {
        if (watchingNetwork) return
        watchingNetwork = true
        runCatching {
            connectivity?.registerDefaultNetworkCallback(object : android.net.ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: android.net.Network) = retryWaitingSoon()
                override fun onBlockedStatusChanged(network: android.net.Network, blocked: Boolean) {
                    if (!blocked) retryWaitingSoon()
                }
            })
        }.onFailure { Log.w(TAG, "Couldn't watch the connection", it) }
    }

    private var retryJob: kotlinx.coroutines.Job? = null

    private fun retryWaitingSoon() {
        // Several "connection back" signals in a row start it once.
        retryJob?.cancel()
        retryJob = scope.launch {
            kotlinx.coroutines.delay(20_000) // let the connection settle
            val now = System.currentTimeMillis()
            val waiting = _schedules.value.filter { it.useCatchup && it.nextTryMs > now }
            if (waiting.isEmpty()) return@launch
            mutex.withLock {
                _schedules.value = _schedules.value.map { s -> if (s in waiting) s.copy(nextTryMs = now) else s }
                save()
            }
            waiting.forEach { fire(it.id) }
        }
    }

    /** The channel as it is now (its link may have changed), or as saved. */
    private fun freshChannel(saved: ChannelSnapshot): LiveChannel =
        repository.channels.value.firstOrNull { it.key == saved.key &&
            (saved.stalkerRef == null || it.stalkerRef?.sourceIdentity == saved.stalkerRef.sourceIdentity)
        } ?: saved.toChannel()

    /**
     * A series episode you cancelled by hand: remember it, so the next guide refresh doesn't set
     * it again. Call with the lock held.
     */
    private fun markSeen(
        s: RecordingSchedule, rules: List<SeriesRule>, repeats: List<RepeatRule>
    ): Pair<List<SeriesRule>, List<RepeatRule>> {
        val id = s.seriesId ?: return rules to repeats
        if (repeats.any { it.id == id }) {
            return rules to repeats.map { r ->
                if (r.id == id && s.startMs !in r.skipped) r.copy(skipped = (r.skipped + s.startMs).takeLast(60)) else r
            }
        }
        if (rules.any { it.id == id && it.matchKeyword }) {
            val keepSince = System.currentTimeMillis() - KEYWORD_LOOKAHEAD_MS
            val start = s.guideStartMs ?: s.startMs
            return rules.map { r ->
                if (r.matchKeyword && r.channel.key == s.channel.key && start !in r.skippedStarts)
                    r.copy(skippedStarts = r.skippedStarts.filter { it >= keepSince } + start) else r
            } to repeats
        }
        val ep = episodeKey(s.episode) ?: return rules to repeats
        return rules.map { r ->
            if (r.id == id && ep !in r.seen) r.copy(seen = (r.seen + ep).takeLast(500)) else r
        } to repeats
    }

    /** A series episode is being recorded: remember it, so its repeats are skipped from now on. */
    private suspend fun markSeen(s: RecordingSchedule) {
        val id = s.seriesId ?: return
        val ep = episodeKey(s.episode) ?: return
        mutex.withLock {
            _series.value = _series.value.map { r ->
                if (r.id == id && ep !in r.seen) r.copy(seen = (r.seen + ep).takeLast(500)) else r
            }
            save()
        }
    }

    private suspend fun remove(s: RecordingSchedule, requirePresent: Boolean = false): Boolean = mutex.withLock {
        if (requirePresent && _schedules.value.none { it.id == s.id }) return@withLock false
        _schedules.value = _schedules.value.filterNot { it.id == s.id }
        save()
        true
    }

    private suspend fun drop(s: RecordingSchedule, message: String) {
        remove(s)
        recorder.stopServiceIfIdle()
        LiveTvNotice.show(message)
        com.nuvio.tv.livetv.model.LiveTvLoadReport.add(message)
    }

    // ------------------------------------------------------------------ saving

    private fun save() {
        try {
            writeSchedules(_series.value)
        } catch (error: Exception) {
            reportSaveFailure(error)
        }
    }

    private fun reportSaveFailure(error: Exception) {
        Log.e(TAG, "Couldn't save recording schedules", error)
        LiveTvNotice.show(context.inAppLanguage().getString(R.string.iptv_rec_schedule_save_failed))
    }

    private fun persistChange(
        schedules: List<RecordingSchedule> = _schedules.value,
        rules: List<SeriesRule> = _series.value,
        repeats: List<RepeatRule> = _repeats.value,
        publish: () -> Unit
    ): Boolean = try {
        persistRecordingChange({ writeSchedules(rules, schedules, repeats) }, publish)
        true
    } catch (error: Exception) {
        reportSaveFailure(error)
        false
    }

    private fun writeSchedules(
        rules: List<SeriesRule>,
        schedules: List<RecordingSchedule> = _schedules.value,
        repeats: List<RepeatRule> = _repeats.value
    ) {
        file.parentFile?.mkdirs()
        val o = JSONObject()
        o.put("schedules", JSONArray().apply { schedules.forEach { put(it.toJson()) } })
        o.put("series", JSONArray().apply { rules.forEach { put(it.toJson()) } })
        o.put("repeats", JSONArray().apply { repeats.forEach { put(it.toJson()) } })
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(o.toString())
        if (!tmp.renameTo(file)) { tmp.copyTo(file, overwrite = true); tmp.delete() }
    }

    private suspend fun load() = mutex.withLock { loadLocked() }

    private fun loadLocked() {
        if (loaded) return
        loaded = true
        val o = runCatching { JSONObject(file.readText()) }.getOrNull() ?: return
        val s = o.optJSONArray("schedules")
        val r = o.optJSONArray("series")
        _schedules.value = (0 until (s?.length() ?: 0)).mapNotNull { i -> runCatching { RecordingSchedule.fromJson(s!!.getJSONObject(i)) }.getOrNull() }
            .sortedBy { it.startMs }
        _series.value = (0 until (r?.length() ?: 0)).mapNotNull { i -> runCatching { SeriesRule.fromJson(r!!.getJSONObject(i)) }.getOrNull() }
        val m = o.optJSONArray("repeats")
        _repeats.value = (0 until (m?.length() ?: 0)).mapNotNull { i -> runCatching { RepeatRule.fromJson(m!!.getJSONObject(i)) }.getOrNull() }
    }

    private fun cleanTitle(raw: String): String = com.nuvio.tv.livetv.ui.titleMarks(raw).title.trim()

    /** The guide marks this airing as new. */
    private fun isNew(p: EpgProgram): Boolean = com.nuvio.tv.livetv.ui.titleMarks(p.title).isNew

    private fun timeLabel(ms: Long): String {
        val sameDay = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US).let { it.format(java.util.Date(ms)) == it.format(java.util.Date()) }
        val fmt = if (sameDay) "h:mm a" else "EEE h:mm a"
        return java.text.SimpleDateFormat(fmt, java.util.Locale.getDefault()).format(java.util.Date(ms))
    }

    companion object {
        private const val TAG = "LiveTvRecScheduler"
        const val ACTION_FIRE = "com.nuvio.tv.livetv.RECORD"
        const val EXTRA_ID = "id"
        /** Live recordings start this early and run this late. */
        const val PRE_MS = 2 * 60_000L
        const val POST_MS = 5 * 60_000L
        /** Catch-up downloads start this long after the show ends (providers need a moment). */
        const val CATCHUP_DELAY_MS = 10 * 60_000L
        const val RETRY_MS = 30 * 60_000L
        /** A catch-up download waiting for another from the same provider checks again this often. */
        const val QUEUE_WAIT_MS = 60_000L
        const val MAX_TRIES = 3
        private const val KEYWORD_LOOKAHEAD_MS = 7 * 24 * 60 * 60_000L
        private const val KEYWORD_LIVE_RETRY_MS = 5_000L
        /** Less than this left of a cut off recording isn't worth carrying on. */
        private const val MIN_RESUME_MS = 60_000L

        private val SE = Regex("""(?i)\bS(?:eason)?\s*0*(\d{1,3})\s*[\-.:,x]?\s*E(?:p(?:isode)?)?\s*0*(\d{1,4})\b""")
        private val SXE = Regex("""\b0*(\d{1,2})\s*x\s*0*(\d{1,4})\b""")
        private val XMLTV_NS = Regex("""^\s*(\d{1,3})\s*(?:/\s*\d+)?\s*\.\s*(\d{1,4})""")
        private val EP_ONLY = Regex("""(?i)^\s*(?:e|ep|episode)\.?\s*0*(\d{1,4})\s*$""")

        /**
         * One key per episode, whatever way the guide writes its number: "S02E05", "S2 E5",
         * "Season 2 Episode 5", "2x05" and XMLTV's "1.4." (counted from 0) all give "s2e5".
         * Other episode codes (a guide's own ids) are kept as they are. Null: no episode number.
         */
        fun episodeKey(episode: String?): String? {
            val e = episode?.trim().orEmpty()
            if (e.isEmpty()) return null
            SE.find(e)?.let { return "s${it.groupValues[1].toInt()}e${it.groupValues[2].toInt()}" }
            XMLTV_NS.find(e)?.let { return "s${it.groupValues[1].toInt() + 1}e${it.groupValues[2].toInt() + 1}" }
            SXE.find(e)?.let { return "s${it.groupValues[1].toInt()}e${it.groupValues[2].toInt()}" }
            EP_ONLY.find(e)?.let { return "e${it.groupValues[1].toInt()}" }
            return "x:" + e.lowercase().filter { it.isLetterOrDigit() }.ifEmpty { return null }
        }
    }
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface RecordingSchedulerEntryPoint {
    fun scheduler(): LiveTvRecordingScheduler
}

/** Wakes the app for a scheduled recording, and sets the alarms again after the box restarts. */
class RecordingAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val scheduler = runCatching {
            EntryPointAccessors.fromApplication(context.applicationContext, RecordingSchedulerEntryPoint::class.java).scheduler()
        }.getOrNull() ?: return
        when (intent.action) {
            LiveTvRecordingScheduler.ACTION_FIRE -> {
                val id = intent.getStringExtra(LiveTvRecordingScheduler.EXTRA_ID) ?: return
                // Keep the app awake long enough for the recording service to take over.
                val pending = goAsync()
                LiveTvRecordingService.start(context.applicationContext)
                scheduler.resumeAndFire(id)
                android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ runCatching { pending.finish() } }, 8_000)
            }
            else -> {
                // boot: set the alarms again, and give a cut off recording time to carry on.
                val pending = goAsync()
                scheduler.start()
                android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ runCatching { pending.finish() } }, 8_000)
            }
        }
    }
}

/** Publish only after the new schedule has reached storage. */
internal fun persistRecordingChange(persist: () -> Unit, publish: () -> Unit) {
    persist()
    publish()
}
