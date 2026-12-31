package com.nuvio.tv.livetv.mui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nuvio.tv.R

internal val CardStyle.labelRes: Int
    get() = when (this) {
        CardStyle.GRADIENT -> R.string.mui_sports_card_gradient
        CardStyle.STACKED -> R.string.mui_sports_card_stacked
        CardStyle.TILES -> R.string.mui_sports_card_tiles
        else -> R.string.mui_sports_card_split
    }

/** Made-up teams for the pictures: real ones would look like a pick for somebody. */
private val SAMPLE = listOf(FaceName("Foxes", "FOX"), FaceName("Tridents", "TRI"))
private val SAMPLE_LOGOS = listOf(R.drawable.sports_sample_foxes, R.drawable.sports_sample_tridents)
private val SAMPLE_LEFT = Color(0xFFE8641C)
private val SAMPLE_RIGHT = Color(0xFF17A3AC)

private fun sampleFacts(hideScores: Boolean) = FaceFacts(SAMPLE, if (hideScores) null else "17" to "20")

/**
 * The four card designs, each as a real card, with the My Sports banner of the highlighted one under them. OK takes a
 * design. Closing it keeps the one in use (Split, unless another was picked before).
 */
@Composable
internal fun MuiStylePicker(hideScores: Boolean, onHideScores: (Boolean) -> Unit, onPick: (CardStyle) -> Unit, onClose: () -> Unit) {
    val first = remember { FocusRequester() }
    val start = remember { CardStyles.current }
    var shown by remember { mutableStateOf(start) }
    LaunchedEffect(Unit) { muiTakeFocus(first) }
    MuiDialogFrame(stringResource(R.string.mui_style_pick_title), onClose, subtitle = stringResource(R.string.mui_style_pick_hint), width = 1040.dp) {
        val facts = sampleFacts(hideScores)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            CardStyle.offered.forEach { style ->
                MuiFocusBox(
                    Modifier.width(232.dp), shape = RoundedCornerShape(20.dp), scale = 1.02f, requester = if (style == start) first else null,
                    onFocusChange = { if (it) shown = style }, onClick = { onPick(style) },
                ) { focused ->
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(if (focused) Mui.Focus else Mui.Raised).padding(11.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(Modifier.fillMaxWidth().height(115.dp).clip(RoundedCornerShape(15.dp))) {
                            MuiCardFace(style, facts, SAMPLE_LEFT, SAMPLE_RIGHT, null, Modifier.fillMaxSize(), crest = SampleCrest)
                            MuiLiveTag(Modifier.padding(8.dp), pill = true)
                        }
                        MuiText(stringResource(style.labelRes), size = 19, strong = true)
                    }
                }
            }
        }
        Row(Modifier.padding(top = 20.dp).fillMaxWidth().height(SPOTLIGHT_H), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            MatchBanner(shown, facts, SAMPLE_LEFT, SAMPLE_RIGHT, null, Modifier.weight(1f).fillMaxHeight(), mark = SampleCrest) { room ->
                Column(room, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    MuiLiveTag()
                    MuiText("Foxes at Tridents", size = 22, strong = true)
                }
            }
            MuiFocusBox(Modifier.width(190.dp).fillMaxHeight(), shape = RoundedCornerShape(20.dp), scale = 1.02f, onClick = { onHideScores(!hideScores) }) { focused ->
                Column(
                    Modifier.fillMaxSize().clip(RoundedCornerShape(20.dp)).background(if (focused) Mui.Focus else Mui.Raised).padding(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
                ) {
                    MuiText(stringResource(R.string.sports_hub_show_scores), size = 17, strong = true, maxLines = 2, align = androidx.compose.ui.text.style.TextAlign.Center)
                    MuiSwitch(!hideScores)
                }
            }
        }
    }
}

private val SampleCrest: @Composable (Int, Dp) -> Unit = { i, size -> Image(painterResource(SAMPLE_LOGOS[i]), null, Modifier.size(size)) }
