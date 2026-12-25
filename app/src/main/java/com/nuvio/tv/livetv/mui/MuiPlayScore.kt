package com.nuvio.tv.livetv.mui

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import com.nuvio.tv.ui.theme.MuiStrongFamily

/**
 * The score beside a play, such as "10–7". It is never cut: in a right-to-left language the text can
 * come out a hair wider than the width measured for it, and [MuiText] would then show "…10".
 */
@Composable
internal fun MuiPlayScore(score: String, size: Int, modifier: Modifier = Modifier) {
    Text(
        text = score,
        modifier = modifier,
        color = Mui.Text,
        fontSize = size.sp,
        fontFamily = MuiStrongFamily,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Visible,
    )
}
