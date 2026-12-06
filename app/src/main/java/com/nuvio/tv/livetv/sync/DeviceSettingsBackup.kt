package com.nuvio.tv.livetv.sync

import com.nuvio.tv.livetv.record.NetworkFolderConfig
import com.nuvio.tv.livetv.record.NetworkFolderStore
import org.json.JSONObject

/** Explicit backups carry these choices; automatic setup sync never applies them. */
internal object DeviceSettingsBackup {
    const val KEY = "device_settings_v1"
    const val NETWORK_FOLDER = "network_folder_own"
    private val booleanKeys = setOf("audio_passthrough", "adaptive_live_buffer", "match_frame_rate")
    private val stringKeys = setOf("buffer_size", "frame_rate_mode", "aspect_mode", "remote_buttons_v1", "recording_optimization")
    private val profileSuffix = Regex("""_p\d+$""")

    private const val LIVE_PREFIX = "tv_setting_v1_live_"
    /** Encoder and storage capabilities belong to this device, even in old portable payloads. */
    fun isRecordingOptimization(name: String): Boolean =
        name.removePrefix(LIVE_PREFIX).removePrefix("mobile_setting_v1_layout_").replace(profileSuffix, "") == "recording_optimization"

    fun withoutRecordingOptimization(data: JSONObject, stripDeviceSnapshot: Boolean = false): JSONObject = JSONObject().apply {
        data.keys().forEach { name -> if (!isRecordingOptimization(name)) put(name, data.get(name)) }
        if (stripDeviceSnapshot) {
            // A forced first sign-in upload is still automatic. Preserve every prior device
            // setting while leaving this newly added encoder choice out of its snapshot.
            val entry = optJSONObject(KEY)
            val snapshot = entry?.optString("v")?.let { runCatching { JSONObject(it) }.getOrNull() }
            snapshot?.optJSONObject("liveTv")?.let { live ->
                snapshot.put("liveTv", withoutRecordingOptimization(live))
                put(KEY, JSONObject(entry.toString()).put("v", snapshot.toString()))
            }
        }
    }

    /** The first recording-compression backups carried this choice at the top level. */
    fun legacyRecordingOptimization(data: JSONObject): JSONObject = JSONObject().apply {
        data.keys().forEach { name ->
            if (name.replace(profileSuffix, "") == "recording_optimization") {
                val entry = data.getJSONObject(name)
                validateRecordingOptimization(entry)
                put(name, entry)
            }
        }
    }

    private fun validateRecordingOptimization(entry: JSONObject) {
        require(entry.getString("t") == "str" && entry.get("v") is String &&
            entry.getString("v") in setOf("OFF", "HEVC")) { "Invalid recording optimization backup" }
    }
    /**
     * These choices depend on each TV's screen, sound system, memory and remote, so automatic
     * Setup Sync never carries them (an explicit backup still does). Kept for older copies that
     * used the portable names: they are read as unknown and left alone.
     */
    @Suppress("UNUSED_PARAMETER")
    fun wireName(name: String): String? = null

    fun localName(wire: String): String? = wire.removePrefix(LIVE_PREFIX)
        .takeIf { wire.startsWith(LIVE_PREFIX) && wireName(it) == wire }

    fun validateLiveChoices(data: JSONObject) {
        data.keys().forEach { wire ->
            val name = localName(wire) ?: return@forEach
            val entry = data.getJSONObject(wire)
            val boolean = name.replace(profileSuffix, "") in booleanKeys || name == "developer_tools"
            require(entry.getString("t") == if (boolean) "b" else "str")
            require(if (boolean) entry.get("v") is Boolean else entry.get("v") is String)
        }
    }

    fun includes(name: String): Boolean = name.replace(profileSuffix, "") in booleanKeys + stringKeys

    fun encode(liveTv: JSONObject, playback: JSONObject): JSONObject = JSONObject()
        .put("t", "str")
        .put("v", JSONObject().put("version", 1).put("liveTv", liveTv).put("playback", playback).toString())

    /** Missing in older backups: leave all device choices as they are. Validate before restoring. */
    fun decode(data: JSONObject): JSONObject? {
        if (!data.has(KEY)) return null
        val entry = data.getJSONObject(KEY)
        require(entry.getString("t") == "str") { "Invalid device settings backup" }
        val value = JSONObject(entry.getString("v"))
        require(value.getInt("version") == 1) { "Unsupported device settings backup" }
        val liveTv = value.getJSONObject("liveTv")
        value.getJSONObject("playback")
        liveTv.keys().forEach { name ->
            val base = name.replace(profileSuffix, "")
            // Unknown future choices are preserved by backup clients but never applied blindly.
            if (includes(name)) {
                val setting = liveTv.getJSONObject(name)
                require(setting.getString("t") == if (base in booleanKeys) "b" else "str")
                require(if (base in booleanKeys) setting.get("v") is Boolean else setting.get("v") is String)
                if (base == "remote_buttons_v1") {
                    com.nuvio.tv.remote.RemoteControlCodec.validate(setting.getString("v"))
                }
                if (base == "recording_optimization") validateRecordingOptimization(setting)
            }
        }
        return value
    }

    /** An older backup or an unreadable optional folder leaves the current folder intact. */
    fun networkFolder(snapshot: JSONObject?): NetworkFolderConfig? {
        val entry = snapshot?.optJSONObject("liveTv")?.optJSONObject(NETWORK_FOLDER) ?: return null
        if (entry.optString("t") != "str") return null
        return (entry.opt("v") as? String)?.let(NetworkFolderStore::fromJson)
    }

    /** An automatic Drive save preserves the last explicit device backup without applying it. */
    fun keepSaved(local: JSONObject, saved: JSONObject) {
        if (saved.has(KEY)) local.put(KEY, saved.get(KEY)) else local.remove(KEY)
    }
}
