package com.nuvio.tv.livetv.mui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Sports settings > Plain game rows: the rows draw [MuiPlainCard] in place of the artwork cards. */
internal val LocalPlainGameRows = compositionLocalOf { false }

/** One team (or, for a game without two sides, the event's title with no colour or score). */
internal data class PlainSide(val name: String, val score: String, val color: Color?)

private val PLAIN_SHAPE = RoundedCornerShape(12.dp)
private val PLAIN_DIM = Color(0xFFB7BFCE)

/**
 * A game as text on a flat card, drawn by one node: no crests, pictures or gradients to load or
 * composite. Focus, OK and hold OK are [MuiFocusBox]'s, the same as the artwork card.
 */
@Composable
internal fun MuiPlainCard(
    header: String,
    status: String,
    live: Boolean,
    sides: List<PlainSide>,
    footer: String,
    modifier: Modifier = Modifier,
    requester: FocusRequester? = null,
    onLong: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val measurer = rememberTextMeasurer()
    val fill = Mui.Raised
    val accent = if (live) Mui.Live else Mui.accent
    MuiFocusBox(modifier.fillMaxWidth().height(CARD_H), shape = PLAIN_SHAPE, scale = 1f, requester = requester, onLong = onLong, onClick = onClick) {
        Spacer(Modifier.fillMaxSize().drawWithCache {
            val pad = 10.dp.toPx()
            val inner = size.width - pad * 2
            fun measure(text: String, sizeSp: Int, color: Color, width: Float): TextLayoutResult =
                measurer.line(text, TextStyle(color = color, fontSize = sizeSp.sp), width)
            val state = measure(status, 12, accent, inner * 0.55f)
            val top = measure(header, 12, PLAIN_DIM, inner - state.size.width - 6.dp.toPx())
            val lines = sides.map { side ->
                val score = measure(side.score, 17, Color.White, inner * 0.3f)
                val name = measure(side.name, 15, Color.White, inner - score.size.width - 14.dp.toPx())
                Triple(side, name, score)
            }
            val bottom = measure(footer, 12, PLAIN_DIM, inner)
            val bar = Size(4.dp.toPx(), 18.dp.toPx())
            val radius = CornerRadius(12.dp.toPx())
            onDrawBehind {
                drawRoundRect(fill, cornerRadius = radius)
                drawText(top, topLeft = Offset(pad, 8.dp.toPx()))
                drawText(state, topLeft = Offset(size.width - pad - state.size.width, 8.dp.toPx()))
                var y = 32.dp.toPx()
                lines.forEach { (side, name, score) ->
                    side.color?.let { drawRect(it, Offset(pad, y + 2.dp.toPx()), bar) }
                    drawText(name, topLeft = Offset(if (side.color == null) pad else pad + 10.dp.toPx(), y))
                    drawText(score, topLeft = Offset(size.width - pad - score.size.width, y - 1.dp.toPx()))
                    y += 26.dp.toPx()
                }
                drawText(bottom, topLeft = Offset(pad, size.height - bottom.size.height - 6.dp.toPx()))
            }
        })
    }
}

private fun TextMeasurer.line(text: String, style: TextStyle, width: Float): TextLayoutResult =
    measure(
        text = text, style = style, overflow = TextOverflow.Ellipsis, softWrap = false, maxLines = 1,
        constraints = Constraints(maxWidth = width.toInt().coerceAtLeast(0)),
    )
