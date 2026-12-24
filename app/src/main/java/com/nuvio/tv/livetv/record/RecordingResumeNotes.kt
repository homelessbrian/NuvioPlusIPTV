package com.nuvio.tv.livetv.record

import org.json.JSONObject
import java.io.File

/** A recording that was still running when the app last closed. */
data class InterruptedRecording(
    val recording: LiveTvRecording,
    val channel: ChannelSnapshot,
    /** The schedule a catch-up save came from (as saved JSON), to set it again. */
    val schedule: String? = null,
)

/**
 * What is needed to carry on each running recording after the app or the TV restarts. A note is
 * written when a recording starts and removed when it ends, so one found later was cut off.
 * Kept in the app's own storage, never beside the recording: a channel link can hold a login.
 */
internal class RecordingResumeNotes(private val folder: File) {
    private fun file(id: String) = File(folder, "$id.json")

    fun write(recording: LiveTvRecording, channel: ChannelSnapshot, schedule: String? = null) {
        runCatching {
            folder.mkdirs()
            val o = JSONObject().put("recording", recording.toJson()).put("channel", channel.toJson())
            schedule?.let { o.put("schedule", it) }
            val tmp = File(folder, "${recording.id}.tmp")
            tmp.writeText(o.toString())
            if (!tmp.renameTo(file(recording.id))) { tmp.copyTo(file(recording.id), overwrite = true); tmp.delete() }
        }
    }

    fun read(id: String): InterruptedRecording? = runCatching {
        val o = JSONObject(file(id).readText())
        InterruptedRecording(
            LiveTvRecording.fromJson(o.getJSONObject("recording"), "")!!,
            ChannelSnapshot.fromJson(o.getJSONObject("channel")),
            o.optString("schedule").ifBlank { null },
        )
    }.getOrNull()

    fun remove(id: String) {
        runCatching { file(id).delete() }
    }

    fun ids(): List<String> = folder.listFiles()?.filter { it.name.endsWith(".json") }?.map { it.name.removeSuffix(".json") }.orEmpty()
}
