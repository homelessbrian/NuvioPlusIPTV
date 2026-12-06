package com.nuvio.tv.livetv.sports

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicLong

/**
 * The live channel to start again in the Sports page's window when the page comes back (after
 * Multiview, or after leaving for Settings or another page). Kept for the app's run, so a page
 * opened afresh still finds it; never retains a player or an expired stream URL.
 */
internal class SportsPreviewReturn {
    /**
     * [leftPage]: saved when the page closed (not by Multiview); [lastWatched] is the last watched
     * channel at that moment, so playing anything else in the meantime cancels the return.
     */
    data class Request(
        val id: Long,
        val profileId: Int,
        val channelKey: String,
        val eventId: String?,
        val leftPage: Boolean = false,
        val lastWatched: String? = null,
        val appOpen: Int = com.nuvio.tv.livetv.ui.LiveTvAppOpens.count,
    )

    val pending = shared.asStateFlow()

    fun prepare(profileId: Int, channelKey: String?, eventId: String?) {
        shared.value = channelKey?.let { Request(nextId.incrementAndGet(), profileId, it, eventId) }
    }

    /** The page is closing: remember its window's channel, unless Multiview already saved one. */
    fun prepareOnLeave(profileId: Int, channelKey: String?, eventId: String?, lastWatched: String?) {
        if (shared.value?.leftPage == false) return
        shared.value = channelKey?.let {
            Request(nextId.incrementAndGet(), profileId, it, eventId, leftPage = true, lastWatched = lastWatched)
        }
    }

    /** A canceled or superseded return must not consume a later channel selection. */
    fun finish(request: Request, currentProfile: Int): Boolean {
        if (shared.value != request) return false
        shared.value = null
        return request.profileId == currentProfile
    }

    fun cancel() { shared.value = null }

    private companion object {
        val nextId = AtomicLong()
        val shared = MutableStateFlow<Request?>(null)
    }
}
