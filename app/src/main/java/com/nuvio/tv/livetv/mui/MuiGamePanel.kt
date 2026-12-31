package com.nuvio.tv.livetv.mui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.nuvio.tv.R
import com.nuvio.tv.livetv.sports.GameState
import com.nuvio.tv.livetv.sports.Sport
import com.nuvio.tv.livetv.sports.SportsEvent
import com.nuvio.tv.livetv.sports.TeamLogo
import com.nuvio.tv.livetv.sports.displayStatus

/**
 * The live game panel over the video in the Modern look (board 8): a card on the right edge with
 * the two crests, LIVE · minute and the score on a band in the teams' colours, the tab pills, the
 * tab's contents ([body], newest first for events), "Open full game page", and a line at the
 * bottom left saying the video keeps playing. [keys] is the caller's focus and remote handling.
 * [zone]: 0 the tabs, 1 the contents, 2 the button.
 */
@Composable
internal fun BoxScope.MuiGamePanelCard(
    game: SportsEvent,
    sport: Sport?,
    hideScores: Boolean,
    tabLabels: List<String>,
    tabIndex: Int,
    zone: Int,
    keys: Modifier,
    channelName: String,
    spread: SpreadText?,
    body: @Composable () -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val sides = if (sport != null) game.ordered(sport) else game.sides
    val c1 = sides.getOrNull(0)?.team?.let { rememberTeamPaint(it) } ?: Mui.Card
    val c2 = sides.getOrNull(1)?.team?.let { rememberTeamPaint(it) } ?: Mui.Card
    Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0.45f to Color.Transparent, 1f to Mui.Scrim)))
    Column(
        Modifier.align(Alignment.CenterEnd).padding(24.dp).width(470.dp).fillMaxHeight()
            .clip(RoundedCornerShape(20.dp)).background(Mui.Panel.copy(alpha = 0.94f))
            .then(keys).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // The band: crests, LIVE · minute and the score, in the two teams' colours.
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                .background(Brush.horizontalGradient(listOf(deepen(c1), Mui.Card, deepen(c2))))
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            sides.getOrNull(0)?.let { s ->
                TeamLogo(s.team, 38.dp)
                Spacer(Modifier.width(10.dp))
                MuiText(s.team.name, size = 15, strong = true, modifier = Modifier.widthIn(max = 100.dp))
            }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                if (game.state == GameState.LIVE) {
                    MuiText(
                        listOfNotNull(stringResource(R.string.home_hero_live), displayStatus(context, game)?.takeIf { !hideScores }).joinToString(" · ").uppercase(),
                        size = 12, strong = true, color = Color(0xFFFFB3B5),
                    )
                }
                MuiText(
                    if (!hideScores && game.hasScore && sides.size > 1) "${sides[0].score} – ${sides[1].score}" else stringResource(R.string.iptv_panel_versus),
                    size = 26, strong = true,
                )
                if (spread != null) MuiText(spread.short, size = 12, strong = true, color = spread.color, maxLines = 1)
            }
            sides.getOrNull(1)?.let { s ->
                MuiText(s.team.name, size = 15, strong = true, modifier = Modifier.widthIn(max = 100.dp))
                Spacer(Modifier.width(10.dp))
                TeamLogo(s.team, 38.dp)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            tabLabels.forEachIndexed { i, label ->
                val selected = i == tabIndex
                val focused = selected && zone == 0
                val shape = RoundedCornerShape(50)
                Box(
                    Modifier.height(34.dp).clip(shape)
                        .background(if (selected) Mui.accent else Mui.Card)
                        .then(if (focused) Modifier.border(2.5.dp, Mui.Text, shape) else Modifier)
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.Center,
                ) { MuiText(label, size = 14, strong = selected, color = if (selected) Mui.onAccent else Mui.Text) }
            }
        }
        val shape = RoundedCornerShape(12.dp)
        Box(
            Modifier.weight(1f).fillMaxWidth().clip(shape)
                .border(if (zone == 1) androidx.compose.foundation.BorderStroke(2.5.dp, Mui.accent) else androidx.compose.foundation.BorderStroke(1.dp, Color.Transparent), shape)
        ) { body() }
        Row(verticalAlignment = Alignment.CenterVertically) {
            val pill = RoundedCornerShape(50)
            val on = zone == 2
            Box(
                Modifier.height(40.dp).clip(pill)
                    .background(if (on) Mui.accent else Mui.Card)
                    .then(if (on) Modifier.border(2.5.dp, Mui.Text, pill) else Modifier)
                    .padding(horizontal = 18.dp),
                contentAlignment = Alignment.Center,
            ) { MuiText(stringResource(R.string.iptv_sports_open_full_game_page), size = 14, strong = true, color = if (on) Mui.onAccent else Mui.Text) }
            Spacer(Modifier.weight(1f))
            MuiText(stringResource(R.string.iptv_sports_panel_hint), size = 12, color = Mui.Dim)
        }
    }
    if (channelName.isNotBlank()) {
        MuiText(
            stringResource(R.string.mgl_video_keeps_playing, channelName), size = 14, color = Mui.Text.copy(alpha = 0.85f),
            modifier = Modifier.align(Alignment.BottomStart).padding(24.dp)
                .clip(RoundedCornerShape(14.dp)).background(Mui.Panel.copy(alpha = 0.88f)).padding(horizontal = 16.dp, vertical = 10.dp),
        )
    }
}
