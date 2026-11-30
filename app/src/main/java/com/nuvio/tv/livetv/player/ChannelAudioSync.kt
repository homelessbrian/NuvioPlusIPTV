package com.nuvio.tv.livetv.player

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Audio sync per channel: some channels' sound runs a little ahead of or behind the picture.
 * Remembered per channel on this TV (channel key -> milliseconds; + = sound later), not synced:
 * it depends on this TV's sound system (a soundbar or receiver adds its own delay) as much as on
 * the provider. Applied to the stream as it plays, so a change is heard at once.
 */
object ChannelAudioSync {
    const val MIN_MS = -5_000
    const val MAX_MS = 5_000
    const val STEP_MS = 50

    private const val PREFS = "livetv_audio_sync"
    private var prefs: android.content.SharedPreferences? = null
    private val _values = MutableStateFlow<Map<String, Int>>(emptyMap())
    val values: StateFlow<Map<String, Int>> = _values.asStateFlow()

    fun init(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs = p
        _values.value = runCatching {
            p.all.mapNotNull { (k, v) -> (v as? Int)?.takeIf { it != 0 }?.let { k to it.coerceIn(MIN_MS, MAX_MS) } }.toMap()
        }.getOrDefault(emptyMap())
    }

    fun ms(channelKey: String?): Int = channelKey?.let { _values.value[it] } ?: 0

    fun set(channelKey: String, ms: Int) {
        val v = (ms / STEP_MS * STEP_MS).coerceIn(MIN_MS, MAX_MS)
        _values.value = if (v == 0) _values.value - channelKey else _values.value + (channelKey to v)
        runCatching { prefs?.edit()?.apply { if (v == 0) remove(channelKey) else putInt(channelKey, v) }?.apply() }
    }

    fun clearAll() {
        _values.value = emptyMap()
        runCatching { prefs?.edit()?.clear()?.apply() }
    }
}
