package com.nuvio.tv.livetv.record

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Short messages shown anywhere in Nuvio (bottom-right, for a few seconds): a recording set or
 * started, a clash, a recording that failed. Shown by the Live TV loading host.
 */
object LiveTvNotice {
    data class Notice(val text: String, val retry: Boolean = false, val id: Long = System.nanoTime())

    private val _current = MutableStateFlow<Notice?>(null)
    val current: StateFlow<Notice?> = _current.asStateFlow()

    /** [retry]: an update failure; the new look adds a Retry button that updates again. */
    fun show(text: String, retry: Boolean = false) { _current.value = Notice(text, retry) }

    private val shownOnce = mutableSetOf<String>()

    /** Like [show], but only the first time for a given [key] this session (e.g. once per recording). */
    fun showOnce(key: String, text: String) {
        if (shownOnce.add(key)) _current.value = Notice(text)
    }

    fun clear(notice: Notice) { if (_current.value == notice) _current.value = null }
}
