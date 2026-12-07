package com.nuvio.tv.livetv.multiview

import android.content.Context
import com.nuvio.tv.R
import com.nuvio.tv.livetv.record.LiveTvNotice

/**
 * Channels set aside with "Add to Multiview" (guide menu, full-screen menu). Multiview takes
 * them when it opens and starts with them in its panes. Held in memory only, as channel keys:
 * no stream links, and each one is re-checked against what the active profile may watch.
 */
object MultiviewQueue {
    const val MAX = 4
    private val keys = ArrayList<String>()

    /** Returns how many are set aside now, or -1 when Multiview is already full. */
    @Synchronized
    fun add(key: String): Int {
        if (key in keys) return keys.size
        if (keys.size >= MAX) return -1
        keys.add(key)
        return keys.size
    }

    /** Hands over the set-aside channels and empties the list. */
    @Synchronized
    fun take(): List<String> = keys.toList().also { keys.clear() }

    fun addAndAnnounce(context: Context, key: String) {
        val before = synchronized(this) { key in keys }
        val count = add(key)
        LiveTvNotice.show(when {
            count < 0 -> context.getString(R.string.iptv_multiview_queue_full, MAX)
            before -> context.getString(R.string.iptv_multiview_queue_already, count, MAX)
            else -> context.getString(R.string.iptv_multiview_queue_added, count, MAX)
        })
    }
}
