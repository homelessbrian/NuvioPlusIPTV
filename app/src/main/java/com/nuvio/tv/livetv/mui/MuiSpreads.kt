package com.nuvio.tv.livetv.mui

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.tv.R
import com.nuvio.tv.livetv.sports.GameState
import com.nuvio.tv.livetv.sports.SportsEvent
import com.nuvio.tv.livetv.sports.SportsSettings
import com.nuvio.tv.livetv.sports.SportsSpreads
import com.nuvio.tv.livetv.sports.SportsSpreads.Cover

/** Sports settings > Point Spread: the lines by event id. Null while it is off. */
internal val LocalSpreads = compositionLocalOf<Map<String, SportsSpreads.Line>?> { null }

/** A game's spread ("KC -3.5") and, once there is a score to go by, whether the favourite is covering it. */
internal data class SpreadText(val line: String, val cover: Cover?) {
    /** For a card. */
    val short: String get() = when (cover) {
        Cover.YES -> "$line ✓"
        Cover.NO -> "$line ✗"
        Cover.PUSH -> "$line ="
        null -> line
    }
    val color: Color get() = when (cover) {
        Cover.YES -> Color(0xFF7BE3A0)
        Cover.NO -> Color(0xFFFF9C9E)
        else -> Color.White
    }

    /** In words: "KC -3.5 covering", and "KC -3.5 covered" once it is [over]. */
    fun words(context: Context, over: Boolean): String {
        @StringRes val text = when (cover) {
            Cover.YES -> if (over) R.string.msp_spread_covered else R.string.msp_spread_covering
            Cover.NO -> if (over) R.string.msp_spread_not_covered else R.string.msp_spread_not_covering
            Cover.PUSH -> R.string.msp_spread_push
            null -> return line
        }
        return context.getString(text, line)
    }
}

/** [game]'s spread; just the line with [hideScores], since the rest gives the score away. */
internal fun Map<String, SportsSpreads.Line>.of(game: SportsEvent, hideScores: Boolean): SpreadText? {
    val line = this[game.id] ?: return null
    val label = SportsSpreads.label(game, line) ?: return null
    return SpreadText(label, if (hideScores) null else SportsSpreads.cover(game, line))
}

/** [game]'s spread for where it is shown, asking for it when it isn't known yet. */
@Composable
internal fun rememberSpread(game: SportsEvent, hideScores: Boolean, lines: Map<String, SportsSpreads.Line>? = LocalSpreads.current): SpreadText? {
    if (lines == null) return null
    LaunchedEffect(game) { SportsSpreads.want(game) }
    return lines.of(game, hideScores)
}

/** The same outside the Sports page's rows: the game page, and Live TV while a game is on. */
@Composable
internal fun rememberSpread(game: SportsEvent, settings: SportsSettings): SpreadText? =
    rememberSpread(game, settings.hideScores, if (settings.showSpread) SportsSpreads.lines.collectAsStateWithLifecycle().value else null)

/** The rows of a game page: the spread, what it opened at and who is covering it ("Broncos covering by 2.5"). */
internal fun spreadRows(context: Context, game: SportsEvent, line: SportsSpreads.Line, hideScores: Boolean): List<Pair<String, String>> = buildList {
    add(context.getString(R.string.msp_spread) to (SportsSpreads.label(game, line) ?: return@buildList))
    SportsSpreads.openLabel(game, line)?.let { add(context.getString(R.string.msp_spread_opened) to it) }
    val margin = (if (hideScores) null else SportsSpreads.margin(game, line)) ?: return@buildList
    val over = game.state == GameState.POST
    val ahead = (if (margin > 0) game.home else game.away)?.team?.name.orEmpty()
    add(context.getString(R.string.msp_spread_result) to when {
        margin == 0.0 -> context.getString(if (over) R.string.msp_spread_push_final else R.string.msp_spread_push_now)
        else -> context.getString(if (over) R.string.msp_spread_covered_by else R.string.msp_spread_covering_by, ahead, SportsSpreads.number(margin))
    })
}
