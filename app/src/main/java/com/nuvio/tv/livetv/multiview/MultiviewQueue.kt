package com.nuvio.tv.livetv.multiview

import com.nuvio.tv.livetv.inAppLanguage
import android.content.Context
import com.nuvio.tv.R
import com.nuvio.tv.livetv.model.ChannelPlacement
import com.nuvio.tv.livetv.record.LiveTvNotice

/**
 * Channels set aside with "Add to Multiview" (guide menu, full-screen menu). Multiview takes
 * them when it opens and starts with them in its panes. Held in memory only, as channel keys:
 * no stream links, and each one is re-checked against what the active profile may watch.
 */
object MultiviewQueue {
    const val MAX = 4
    private val keys = ArrayList<String>()
    private var primary: Pair<Int, String>? = null

    /** Snapshot the playing channel before navigation can release the single player. */
    @Synchronized
    internal fun preparePrimary(profileId: Int, channelKey: String?) {
        primary = channelKey?.let { profileId to it }
    }

    @Synchronized
    internal fun takePrimary(profileId: Int): String? =
        primary.also { primary = null }?.takeIf { it.first == profileId }?.second

    /** Returns how many are set aside now, or -1 when Multiview is already full. */
    @Synchronized
    fun add(key: String): Int {
        val original = ChannelPlacement.baseKeyOf(key)
        if (original in keys) return keys.size
        if (keys.size >= MAX) return -1
        keys.add(original)
        return keys.size
    }

    /** Hands over the set-aside channels and empties the list. */
    @Synchronized
    fun take(): List<String> = keys.toList().also { keys.clear() }

    fun addAndAnnounce(context: Context, key: String) {
        val original = ChannelPlacement.baseKeyOf(key)
        val (before, count) = synchronized(this) { (original in keys) to add(original) }
        LiveTvNotice.show(when {
            count < 0 -> context.inAppLanguage().getString(R.string.iptv_multiview_queue_full, MAX)
            before -> context.inAppLanguage().getString(R.string.iptv_multiview_queue_already, count, MAX)
            else -> context.inAppLanguage().getString(R.string.iptv_multiview_queue_added, count, MAX)
        })
    }
}
