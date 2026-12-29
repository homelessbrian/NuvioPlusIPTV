package com.nuvio.tv.core.streams.smart

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

internal enum class SmartSortMode(val label: String) {
    SOURCE_ORDER("Source order"),
    BEST_MATCH("Best match"),
    HIGHEST_QUALITY("Highest quality"),
    SMALLEST_FILE("Smallest file"),
    LARGEST_FILE("Largest file"),
}

internal enum class SmartHdrFilter(val label: String) {
    DOLBY_VISION("Dolby Vision"),
    HDR10("HDR10 / HDR10+"),
    SDR("SDR"),
}

internal data class SmartStreamFilters(
    val searchQuery: String = "",
    val resolutions: Set<SmartResolution> = emptySet(),
    val hdr: Set<SmartHdrFilter> = emptySet(),
    val codecs: Set<SmartCodec> = emptySet(),
    val audio: Set<SmartAudio> = emptySet(),
    val sources: Set<SmartSource> = emptySet(),
    val maxSizeGb: Int? = null,
    val instantOnly: Boolean = false,
    val hideLowQuality: Boolean = true,
) {
    /** Count of user-modified filter criteria (hideLowQuality defaults to true). */
    val activeCount: Int
        get() = resolutions.size + hdr.size + codecs.size + audio.size + sources.size +
            (if (searchQuery.isNotBlank()) 1 else 0) +
            (if (maxSizeGb != null) 1 else 0) +
            (if (instantOnly) 1 else 0) +
            (if (!hideLowQuality) 1 else 0)

    val hasRestrictions: Boolean
        get() = searchQuery.isNotBlank() || resolutions.isNotEmpty() || hdr.isNotEmpty() ||
            codecs.isNotEmpty() || audio.isNotEmpty() || sources.isNotEmpty() ||
            maxSizeGb != null || instantOnly || hideLowQuality
}

internal data class SmartStreamSettings(
    val sortMode: SmartSortMode = SmartSortMode.SOURCE_ORDER,
    val rememberChoices: Boolean = true,
    val filters: SmartStreamFilters = SmartStreamFilters(),
) {
    val badgeCount: Int
        get() = filters.activeCount + (if (sortMode != SmartSortMode.SOURCE_ORDER) 1 else 0)
}

internal object SmartStreamSettingsRepository {
    private const val PREFS_NAME = "nuvio_tv_smart_streams"
    private const val KEY_STATE = "settings_v1"

    @Volatile private var prefs: SharedPreferences? = null
    private val _state = MutableStateFlow(SmartStreamSettings())
    val state: StateFlow<SmartStreamSettings> = _state.asStateFlow()

    fun ensureLoaded(context: Context) {
        if (prefs != null) return
        synchronized(this) {
            if (prefs != null) return
            val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            _state.value = decode(sp.getString(KEY_STATE, null))
            prefs = sp
        }
    }

    fun update(context: Context, transform: (SmartStreamSettings) -> SmartStreamSettings) {
        ensureLoaded(context)
        val next = transform(_state.value)
        if (next == _state.value) return
        _state.value = next
        prefs?.edit()?.putString(KEY_STATE, encode(next))?.apply()
    }

    fun resetFilters(context: Context) {
        update(context) { it.copy(sortMode = SmartSortMode.SOURCE_ORDER, filters = SmartStreamFilters()) }
    }

    internal fun encode(settings: SmartStreamSettings): String {
        val keep = settings.rememberChoices
        val sort = if (keep) settings.sortMode else SmartSortMode.SOURCE_ORDER
        val f = if (keep) settings.filters else SmartStreamFilters()
        return listOf(
            "sort=${sort.name}",
            "remember=${if (settings.rememberChoices) 1 else 0}",
            "res=${f.resolutions.joinToString(",") { it.name }}",
            "hdr=${f.hdr.joinToString(",") { it.name }}",
            "codec=${f.codecs.joinToString(",") { it.name }}",
            "audio=${f.audio.joinToString(",") { it.name }}",
            "source=${f.sources.joinToString(",") { it.name }}",
            "maxgb=${f.maxSizeGb ?: ""}",
            "instant=${if (f.instantOnly) 1 else 0}",
            "lowq=${if (f.hideLowQuality) 1 else 0}",
        ).joinToString(";")
    }

    internal fun decode(value: String?): SmartStreamSettings {
        if (value.isNullOrBlank()) return SmartStreamSettings()
        val map = value.split(';').mapNotNull { part ->
            val index = part.indexOf('=')
            if (index <= 0) null else part.substring(0, index) to part.substring(index + 1)
        }.toMap()
        return SmartStreamSettings(
            sortMode = enumOr(map["sort"], SmartSortMode.SOURCE_ORDER),
            rememberChoices = map["remember"] != "0",
            filters = SmartStreamFilters(
                resolutions = enumSet<SmartResolution>(map["res"]),
                hdr = enumSet<SmartHdrFilter>(map["hdr"]),
                codecs = enumSet<SmartCodec>(map["codec"]),
                audio = enumSet<SmartAudio>(map["audio"]),
                sources = enumSet<SmartSource>(map["source"]),
                maxSizeGb = map["maxgb"]?.toIntOrNull(),
                instantOnly = map["instant"] == "1",
                hideLowQuality = map["lowq"] != "0",
            ),
        )
    }

    private inline fun <reified T : Enum<T>> enumOr(value: String?, fallback: T): T =
        enumValues<T>().firstOrNull { it.name == value } ?: fallback

    private inline fun <reified T : Enum<T>> enumSet(value: String?): Set<T> {
        if (value.isNullOrBlank()) return emptySet()
        val names = value.split(',').toSet()
        return enumValues<T>().filter { it.name in names }.toSet()
    }
}
