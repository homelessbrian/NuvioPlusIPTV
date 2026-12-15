package com.nuvio.tv.livetv.mui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The top of a details card on the Modern Recordings and Downloads pages (boards 47–50): the title's backdrop,
 * fading into the card, with its logo (or name), a line of facts, the description and, for films, director and cast.
 * Without a backdrop the same text sits on the plain card.
 */
@Composable
internal fun MuiTitleHero(
    backdrop: String?,
    logo: String?,
    title: String,
    facts: List<String>,
    description: String?,
    height: Dp,
    modifier: Modifier = Modifier,
    people: List<String> = emptyList(),
    descriptionLines: Int = 3,
    /** Films and one-offs have no episode list under the card, so it takes all the height there is ([height] is the least). */
    fill: Boolean = false,
    /** Something under the text, inside the hero (a series page: the highlighted episode). */
    footer: (@Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit)? = null,
) {
    Box(modifier.fillMaxWidth().then(if (fill) Modifier.heightIn(min = height) else Modifier.height(height))) {
        if (backdrop != null) {
            coil3.compose.AsyncImage(
                model = backdrop, contentDescription = null,
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter,
                modifier = Modifier.fillMaxSize(),
            )
            // Darker at the bottom and on the left, where the text sits.
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(0f to Mui.Card.copy(alpha = 0.1f), 0.5f to Mui.Card.copy(alpha = 0.6f), 1f to Mui.Card)
                )
            )
            Box(
                Modifier.fillMaxSize().background(
                    Brush.horizontalGradient(0f to Mui.Card.copy(alpha = 0.85f), 0.6f to Mui.Card.copy(alpha = 0.25f), 1f to Mui.Card.copy(alpha = 0f))
                )
            )
        }
        Column(
            Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = 26.dp).padding(bottom = 4.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (logo != null) {
                coil3.compose.AsyncImage(
                    model = logo, contentDescription = title,
                    contentScale = ContentScale.Fit,
                    alignment = Alignment.CenterStart,
                    modifier = Modifier.height(64.dp).widthIn(max = 360.dp),
                )
            } else MuiText(title, size = 30, strong = true, maxLines = 2)
            if (facts.isNotEmpty()) MuiText(facts.joinToString("  ·  "), size = 14, color = Mui.Text.copy(alpha = 0.88f))
            if (!description.isNullOrBlank()) {
                MuiText(description, size = 14, color = Mui.Text.copy(alpha = 0.75f), maxLines = descriptionLines, modifier = Modifier.widthIn(max = 640.dp))
            }
            people.forEach { MuiText(it, size = 13, color = Mui.Dim) }
            footer?.invoke(this)
        }
    }
}
