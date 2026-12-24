package com.nuvio.tv.livetv.mui

import com.nuvio.tv.livetv.calendar.keepFocusIn
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.nuvio.tv.livetv.sports.League
import com.nuvio.tv.livetv.sports.SportsHighlights
import com.nuvio.tv.livetv.sports.SportsImages
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The "Highlights & Recaps" row of a sport or league page: real 16:9 thumbnails (decoded at 440 x 248), the length and one of
 * HIGHLIGHTS, RECAP, PROMO, PRESSER on each card. OK plays the clip in the Nuvio player ([onPlay]); nothing here opens a browser
 * or another app. The row is not there at all while it has nothing to show.
 * With [hideScores] a clip shows what it is and its day; its title and picture would tell the result.
 */
@Composable
internal fun HighlightsRow(league: League?, hideScores: Boolean, onPlay: (SportsHighlights.Clip) -> Unit) {
    if (league == null) return
    val clips by produceState<List<SportsHighlights.Clip>>(emptyList(), league.id) {
        value = runCatching { SportsHighlights.forLeague(league) }.getOrDefault(emptyList())
    }
    if (clips.isEmpty()) return
    val ctx = LocalContext.current
    Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
        MuiText(stringResource(R.string.mui_highlights_recaps), size = 24, strong = true, modifier = Modifier.padding(start = 4.dp, bottom = 6.dp))
        MuiRowScroll(6.dp) {
        LazyRow(Modifier.keepFocusIn(right = true), horizontalArrangement = Arrangement.spacedBy(18.dp), contentPadding = PaddingValues(start = 6.dp, end = 48.dp, top = 6.dp, bottom = 6.dp)) {
            items(clips, key = { it.id }) { c ->
                val hidden = SportsHighlights.nameHidden(c.kind, hideScores)
                Column(Modifier.width(218.dp)) {
                    MuiFocusBox(Modifier.fillMaxWidth().aspectRatio(16f / 9f), shape = RoundedCornerShape(16.dp), scale = 1f, glow = true, onClick = { onPlay(c) }) { _ ->
                        Box(Modifier.fillMaxSize().clip(RoundedCornerShape(16.dp)).background(Mui.Raised)) {
                            c.thumb?.takeUnless { hidden }?.let { t ->
                                val req = androidx.compose.runtime.remember(t) { coil3.request.ImageRequest.Builder(ctx).data(SportsImages.secure(t)).size(440, 248).build() }
                                AsyncImage(model = req, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                            }
                            Box(Modifier.align(Alignment.TopStart).padding(8.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xB3000000)).padding(horizontal = 8.dp, vertical = 2.dp)) {
                                MuiText(c.kind.label, size = 11, weight = androidx.compose.ui.text.font.FontWeight.Black)
                            }
                            // A YouTube Short: a small vertical-video mark in the free top corner (an icon, no words over the picture).
                            if (c.short) {
                                Box(Modifier.align(Alignment.TopEnd).padding(8.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xB3000000)).padding(horizontal = 5.dp, vertical = 3.dp)) {
                                    Icon(ShortsGlyph, contentDescription = "YouTube Short", tint = Color.White, modifier = Modifier.size(14.dp))
                                }
                            }
                            c.seconds?.let { s ->
                                Box(Modifier.align(Alignment.BottomEnd).padding(8.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xB3000000)).padding(horizontal = 6.dp, vertical = 2.dp)) {
                                    MuiText("%d:%02d".format(s / 60, s % 60), size = 12)
                                }
                            }
                            Box(Modifier.align(Alignment.Center).size(42.dp).clip(CircleShape).background(Color(0x990D0D0D)), contentAlignment = Alignment.Center) {
                                Icon(Icons.Filled.PlayArrow, null, tint = Color.White, modifier = Modifier.size(24.dp))
                            }
                        }
                    }
                    val title = if (!hidden) c.title else listOfNotNull(
                        when (c.kind) {
                            SportsHighlights.ClipKind.RECAP -> stringResource(R.string.msp_recap)
                            SportsHighlights.ClipKind.HIGHLIGHTS -> stringResource(R.string.msp_highlights)
                            else -> null
                        },
                        c.publishedMs.takeIf { it > 0 }?.let { SimpleDateFormat("EEE d MMM", Locale.getDefault()).format(Date(it)) },
                    ).joinToString(" · ")
                    MuiText(title, size = 14, maxLines = 2, modifier = Modifier.padding(top = 6.dp, start = 2.dp, end = 2.dp))
                    MuiText(c.from, size = 12, color = Mui.Dim, maxLines = 1, modifier = Modifier.padding(start = 2.dp))
                }
            }
        }
        }
    }
}

/** A phone-shaped frame with a play mark: "a vertical video" (YouTube Shorts), drawn here rather than shipped as an asset. */
private val ShortsGlyph: androidx.compose.ui.graphics.vector.ImageVector by lazy {
    androidx.compose.ui.graphics.vector.ImageVector.Builder("Short", 24.dp, 24.dp, 24f, 24f).apply {
        addPath(
            androidx.compose.ui.graphics.vector.addPathNodes("M8,2h8a3,3 0 0,1 3,3v14a3,3 0 0,1 -3,3h-8a3,3 0 0,1 -3,-3v-14a3,3 0 0,1 3,-3z"),
            fill = null, stroke = androidx.compose.ui.graphics.SolidColor(Color.White), strokeLineWidth = 2f,
        )
        addPath(
            androidx.compose.ui.graphics.vector.addPathNodes("M10,8.5v7l5.5,-3.5z"),
            fill = androidx.compose.ui.graphics.SolidColor(Color.White),
        )
    }.build()
}
