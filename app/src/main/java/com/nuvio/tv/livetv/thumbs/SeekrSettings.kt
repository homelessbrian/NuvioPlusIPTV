package com.nuvio.tv.livetv.thumbs

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Seekr (seekr.tv) as a second source of seek thumbnails: off by default, with the user's own API
 * key. Both stay on this TV: they're not put in backups or Setup Sync.
 */
object SeekrSettings {
    data class Values(val enabled: Boolean = false, val apiKey: String = "") {
        /** Whether anything may be sent to Seekr. */
        val ready: Boolean get() = enabled && apiKey.isNotEmpty()
    }

    private const val FILE = "seekr"
    private const val ENABLED = "enabled"
    private const val API_KEY = "api_key"

    private val _values = MutableStateFlow(Values())
    val values: StateFlow<Values> = _values.asStateFlow()
    @Volatile private var loaded = false
    /** Goes up with every save, also one that changes nothing: the user wants Seekr tried again. */
    @Volatile var saves = 0
        private set

    @Synchronized
    fun load(context: Context): Values {
        if (!loaded) {
            val p = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            _values.value = Values(p.getBoolean(ENABLED, false), p.getString(API_KEY, null).orEmpty())
            loaded = true
        }
        return _values.value
    }

    @Synchronized
    fun save(context: Context, change: (Values) -> Values) {
        val next = change(load(context)).let { it.copy(apiKey = it.apiKey.trim()) }
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putBoolean(ENABLED, next.enabled).putString(API_KEY, next.apiKey).apply()
        _values.value = next
        saves++
    }
}
