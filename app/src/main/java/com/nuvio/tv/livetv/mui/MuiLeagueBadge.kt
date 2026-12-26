/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.livetv.mui

import android.content.Context
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.SingletonImageLoader
import coil3.compose.asPainter
import coil3.request.SuccessResult
import coil3.size.Precision
import com.nuvio.tv.livetv.sports.League
import com.nuvio.tv.livetv.sports.SportsFeeds
import com.nuvio.tv.livetv.sports.SportsImages
import com.nuvio.tv.livetv.sports.SportsLogoResolver
import com.nuvio.tv.livetv.ui.LiveMemo
import kotlin.math.roundToInt
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

// Keep only small league marks for the visible rows and the approaching row.
// The column owns the cache. No application-wide bitmaps or independent jobs.
internal class LeagueBadgeWindow<T : Any> {
    private val entries = LiveMemo<Pair<String, Int>, Slot<T>>(24)
    fun slot(url: String, px: Int): Slot<T> = entries.get(url to px) { Slot() }

    class Slot<T : Any> {
        private val mutex = Mutex()
        var image by mutableStateOf<T?>(null)
            private set
        var failed by mutableStateOf(false)
            private set
        private var failedAt = 0L

        // A cancelled prefetch releases the lock so a visible card can take over.
        suspend fun load(now: () -> Long = System::nanoTime, fetch: suspend () -> T?) {
            if (image != null) return
            mutex.withLock {
                if (image != null || (failed && now() - failedAt < 30_000_000_000L)) return
                val loaded = fetch()
                if (loaded == null) failedAt = now()
                image = loaded
                failed = loaded == null
            }
        }
    }
}

internal const val LEAGUE_MARK_FRACTION = 0.19f

/** The least room between the tag at the top left of a card (score, time, LIVE) and the league mark. */
internal val LEAGUE_MARK_GAP = 6.dp

/** How wide the tag can be, so that the league mark still fits between it and [right]. */
internal fun cardTagRoom(right: Float, inset: Float, mark: Float, gap: Float): Float =
    (right - inset - if (mark > 0f) mark + gap else 0f).coerceAtLeast(1f)

/** Where the league mark starts: in the middle of the card, or just after a tag that reaches that far. */
internal fun leagueMarkLeft(width: Float, right: Float, mark: Float, tagEnd: Float, gap: Float): Float =
    maxOf((width - mark) / 2f, tagEnd + gap).coerceAtMost(maxOf((width - mark) / 2f, right - mark))

/** The top of a game card: [tag] (with its own [inset] all around) at the left, and the league [mark] beside it. */
@Composable
internal fun CardTopLine(inset: Dp, bell: Dp, modifier: Modifier = Modifier, tag: @Composable BoxScope.() -> Unit, mark: @Composable BoxScope.() -> Unit) {
    Layout(content = { Box(content = tag); Box(content = mark) }, modifier = modifier) { parts, constraints ->
        val free = constraints.copy(minWidth = 0, minHeight = 0)
        val edge = inset.toPx()
        val gap = LEAGUE_MARK_GAP.toPx()
        val width = constraints.maxWidth
        val right = width - edge - if (bell > 0.dp) bell.toPx() + gap else 0f
        val markPart = parts[1].measure(free)
        val room = cardTagRoom(right, edge, markPart.width.toFloat(), gap) + 2 * edge
        val tagPart = parts[0].measure(free.copy(maxWidth = room.toInt().coerceIn(0, width)))
        val left = leagueMarkLeft(width.toFloat(), right, markPart.width.toFloat(), tagPart.width - edge, gap)
        layout(width, maxOf(tagPart.height, markPart.height)) {
            tagPart.placeRelative(0, 0)
            markPart.placeRelative(left.roundToInt(), 0)
        }
    }
}

internal fun knownLeagueBadge(id: String): String? =
    (SportsLogoResolver.peekLeague(id) ?: SportsFeeds.leagueLogos[id])?.takeIf { it.isNotBlank() }

internal suspend fun LeagueBadgeWindow.Slot<coil3.Image>.loadBadge(ctx: Context, url: String, px: Int) {
    load {
        val loader = SingletonImageLoader.get(ctx)
        suspend fun request(data: String): coil3.Image? {
            val model = SportsImages.request(ctx, data, px).newBuilder().precision(Precision.EXACT).build()
            return (loader.execute(model) as? SuccessResult)?.image
        }
        val small = SportsImages.sized(url, px)
        if (small == null) request(SportsImages.secure(url))
        else request(small) ?: request(SportsImages.secure(url))
    }
}

@Composable
internal fun BoxScope.GameLeagueBadge(
    league: League,
    badges: LeagueBadgeWindow<coil3.Image>,
    height: Dp,
    settled: Boolean,
) {
    // Moving cards only consult known addresses. Keep the full resolver for
    // leagues that need provider discovery once the user stops.
    val url = if (settled) rememberLeagueLogo(league) else knownLeagueBadge(league.id)
    if (!url.isNullOrBlank()) {
        val ctx = LocalContext.current.applicationContext
        val px = with(LocalDensity.current) { (CARD_H * LEAGUE_MARK_FRACTION).roundToPx().coerceAtLeast(1) }
        val slot = remember(badges, url, px) { badges.slot(url, px) }
        val image = slot.image
        if (image != null) {
            val size = height * LEAGUE_MARK_FRACTION
            Image(remember(image, ctx) { image.asPainter(ctx) }, null,
                Modifier.align(Alignment.TopCenter).offset(y = height * 0.17f - size / 2f).size(size))
            return
        }
        LaunchedEffect(slot) { slot.loadBadge(ctx, url, px) }
        // No temporary text node, font measurement or text-to-image flash.
        if (!slot.failed) return
    }
    MuiText(league.short, size = 13, weight = FontWeight.Black,
        modifier = Modifier.align(Alignment.TopCenter).offset(y = height * 0.17f - 9.dp))
}
