package com.nuvio.tv.livetv.mui

import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import com.nuvio.tv.ui.theme.MuiStrongFamily

/**
 * The score beside a play, such as "10–7". As right-to-left text its numbers and dash are drawn one by one, which is wider
 * than the width measured for the whole ("–7" sits closer together), so the last number was lost. It is always drawn left
 * to right instead, turned round first where the page is right to left, so each side's number stays where it was.
 */
@Composable
internal fun MuiPlayScore(score: String, size: Int, modifier: Modifier = Modifier) {
    Text(
        text = playScoreText(score, rightToLeft = LocalLayoutDirection.current == LayoutDirection.Rtl),
        modifier = modifier,
        color = Mui.Text,
        fontSize = size.sp,
        fontFamily = MuiStrongFamily,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Visible,
        style = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr),
    )
}

/** "10–7" as it reads from the left: "7–10" on a right-to-left page, where the first side is on the right. */
internal fun playScoreText(score: String, rightToLeft: Boolean): String =
    if (rightToLeft) score.split('–').asReversed().joinToString("–") else score
