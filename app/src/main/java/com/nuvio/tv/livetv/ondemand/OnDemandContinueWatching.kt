package com.nuvio.tv.livetv.ondemand

import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavHostController
import com.nuvio.tv.R
import com.nuvio.tv.ui.navigation.Screen
import com.nuvio.tv.ui.screens.home.ContinueWatchingItem
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * Nuvio's Continue Watching, for titles watched from your provider: they play straight from it.
 * Nuvio's own handling asks add-ons for them, which have nothing under an On Demand id.
 * Each function wraps Nuvio's handler, which still gets every other card.
 */
class OnDemandContinueWatching(private val play: (card: Card, startFromBeginning: Boolean) -> Unit) {
    /** A card saved under an On Demand id: what to play, and how it was saved. */
    data class Card(
        val uid: String,
        val contentId: String,
        val videoId: String,
        val contentType: String,
        val name: String,
        val poster: String?,
        val backdrop: String?,
        val logo: String?,
        val season: Int?,
        val episode: Int?,
        val episodeTitle: String?
    )

    fun click(others: (ContinueWatchingItem) -> Unit): (ContinueWatchingItem) -> Unit =
        { item -> card(item)?.let { play(it, false) } ?: others(item) }

    fun startOver(others: (ContinueWatchingItem) -> Unit): (ContinueWatchingItem) -> Unit =
        { item -> card(item)?.let { play(it, true) } ?: others(item) }

    /** "Play manually" keeps Nuvio's source list while your provider's copies are offered there. */
    fun manual(others: (ContinueWatchingItem) -> Unit): (ContinueWatchingItem) -> Unit =
        { item -> card(item)?.takeUnless { OnDemandStreams.offeredInStreams }?.let { play(it, false) } ?: others(item) }

    companion object {
        /** Null for any card that isn't from your provider. */
        fun card(item: ContinueWatchingItem): Card? = when (item) {
            is ContinueWatchingItem.InProgress -> with(item.progress) {
                VodHomeIds.uidOf(contentId)?.let {
                    Card(it, contentId, videoId.ifBlank { videoIdFor(contentId, season, episode) }, contentType, name, poster, backdrop, logo, season, episode, episodeTitle)
                }
            }
            is ContinueWatchingItem.NextUp -> with(item.info) {
                VodHomeIds.uidOf(contentId)?.let {
                    Card(it, contentId, videoId.ifBlank { videoIdFor(contentId, season, episode) }, contentType, name, poster, backdrop, logo, season, episode, episodeTitle)
                }
            }
        }

        private fun videoIdFor(contentId: String, season: Int?, episode: Int?) =
            if (season != null && episode != null) "$contentId:$season:$episode" else contentId
    }
}

@Composable
fun rememberOnDemandContinueWatching(navController: NavHostController): OnDemandContinueWatching {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    return remember(navController, context, scope) {
        val opening = AtomicBoolean()
        OnDemandContinueWatching { card, startFromBeginning ->
            if (!opening.compareAndSet(false, true)) return@OnDemandContinueWatching
            scope.launch {
                try {
                    val link = try {
                        OnDemandPlay.resume(context, card.uid, card.season, card.episode)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        null
                    }
                    if (link == null) {
                        Toast.makeText(context, R.string.playback_unavailable_message, Toast.LENGTH_SHORT).show()
                    } else navController.navigate(
                        Screen.Player.createRoute(
                            streamUrl = link.url,
                            title = link.title,
                            contentId = card.contentId,
                            contentType = card.contentType,
                            contentName = card.name,
                            poster = card.poster ?: link.poster,
                            backdrop = card.backdrop,
                            logo = card.logo,
                            videoId = card.videoId,
                            season = card.season,
                            episode = card.episode,
                            episodeTitle = card.episodeTitle,
                            startFromBeginning = startFromBeginning,
                            addonName = OnDemandStreams.GROUP_NAME,
                            bingeGroup = OnDemandStreams.BINGE_GROUP
                        )
                    )
                } finally { opening.set(false) }
            }
        }
    }
}
