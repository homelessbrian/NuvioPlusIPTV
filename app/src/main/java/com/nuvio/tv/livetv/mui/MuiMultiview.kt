@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.nuvio.tv.livetv.mui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/*
 * The Modern Interface's look for Multiview's channel / game picker and its top bar (boards
 * "Multiview" and "Multiview — Sports tab"). Only the looks live here: the lists keep their own
 * cursor and remote handling in MultiviewPicker, and the panes are drawn as before.
 */

/** Runs [content] in the Modern look's theme at the design's width (so the 440 dp panel matches the board). */
@Composable
internal fun MuiPickerHost(content: @Composable () -> Unit) {
    MuiTheme { MuiScale(1280f, content = content) }
}

/** The floating card the picker and the top bar sit in. */
internal fun Modifier.muiPickerPanel(radius: Dp = 20.dp): Modifier {
    val shape = RoundedCornerShape(radius)
    return this.clip(shape).background(Mui.Panel.copy(alpha = 0.94f), shape).then(
        if (Mui.deepMode) Modifier.border(1.dp, Mui.Line, shape) else Modifier,
    )
}

/** The remote's highlight, drawn by hand: the lists keep their own cursor, so nothing here takes system focus. */
private fun Modifier.pickerCursor(on: Boolean, tint: Boolean): Modifier {
    val shape = RoundedCornerShape(12.dp)
    return this.clip(shape)
        .background(if (on) Mui.Focus else if (tint) Mui.Raised else Color.Transparent)
        .then(if (on) Modifier.border(2.5.dp, Mui.accent, shape) else Modifier)
}

/**
 * A pill button of the picker and the top bar: the theme colour when [selected] (a soft tint of it when
 * [subtle], for the Live now / Later today chips), a faint white fill otherwise, the accent ring when focused.
 */
@Composable
internal fun MuiMiniPill(
    text: String,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    subtle: Boolean = false,
    center: Boolean = false,
    onClick: () -> Unit,
) {
    MuiFocusBox(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        scale = 1f,
        ringGap = if (selected && !subtle) 2.dp else 0.dp,
        onClick = if (enabled) onClick else null,
    ) { _ ->
        val bg = when {
            selected && subtle -> lerp(Mui.Raised, Mui.accent, 0.28f)
            selected -> Mui.accent
            else -> Color.White.copy(alpha = 0.08f)
        }
        val fg = when {
            selected && !subtle -> Mui.onAccent
            !enabled -> Mui.Dim
            else -> Mui.Text
        }
        Row(
            Modifier.then(if (center) Modifier.fillMaxWidth() else Modifier)
                .height(34.dp).clip(RoundedCornerShape(50)).background(bg).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = if (center) Arrangement.Center else Arrangement.Start,
        ) {
            if (icon != null) {
                Icon(icon, null, tint = fg, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(7.dp))
            }
            MuiText(text, size = 14, strong = selected, color = fg)
        }
    }
}

/** The top bar's layout button: a picture of the layout, its name and an arrow. */
@Composable
internal fun MuiLayoutPill(label: String, modifier: Modifier = Modifier, icon: @Composable () -> Unit, onClick: () -> Unit) {
    MuiFocusBox(modifier = modifier, shape = RoundedCornerShape(50), scale = 1f, onClick = onClick) { _ ->
        Row(
            Modifier.height(34.dp).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.08f)).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            icon()
            Spacer(Modifier.width(8.dp))
            MuiText(label, size = 14)
            Spacer(Modifier.width(4.dp))
            Icon(Icons.Default.KeyboardArrowDown, null, tint = Mui.Dim, modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
private fun PickerRow(on: Boolean, tint: Boolean, height: Dp, indent: Dp, onClick: () -> Unit, onLongClick: (() -> Unit)?, content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = indent, top = 2.dp, bottom = 2.dp)
            .height(height).pickerCursor(on, tint)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

/** A playlist's heading in the channel tree. */
@Composable
internal fun MuiPickerHead(name: String, count: Int, collapsed: Boolean, on: Boolean, onClick: () -> Unit) {
    PickerRow(on, false, 38.dp, 0.dp, onClick, null) {
        Icon(
            if (collapsed) Icons.AutoMirrored.Filled.KeyboardArrowRight else Icons.Default.KeyboardArrowDown,
            null, tint = Mui.Dim, modifier = Modifier.size(18.dp),
        )
        MuiText(name.uppercase(), size = 12, strong = true, color = Mui.Dim, modifier = Modifier.weight(1f))
        MuiText("$count", size = 12, color = Mui.Dim)
    }
}

/** A group under a playlist ("Group" in the board). */
@Composable
internal fun MuiPickerGroup(title: String, count: Int, open: Boolean, on: Boolean, onClick: () -> Unit) {
    PickerRow(on, open, 44.dp, 0.dp, onClick, null) {
        Icon(
            if (open) Icons.Default.KeyboardArrowDown else Icons.AutoMirrored.Filled.KeyboardArrowRight,
            null, tint = Mui.Text, modifier = Modifier.size(18.dp),
        )
        MuiText(title, size = 15, strong = open || on, modifier = Modifier.weight(1f))
        MuiText("$count", size = 12, color = Mui.Dim)
    }
}

/**
 * A channel: number, logo, name and a line under it (what's on, or "Playing in pane N" in the theme colour).
 * A row for a channel that plays in some pane is tinted.
 */
@Composable
internal fun MuiPickerChannel(
    number: String,
    logo: String?,
    title: String,
    line: String,
    lineAccent: Boolean,
    progress: Float?,
    playingHere: Boolean,
    tint: Boolean,
    on: Boolean,
    indent: Dp,
    onClick: () -> Unit,
) {
    PickerRow(on, tint, 58.dp, indent, onClick, null) {
        MuiText(number, size = 14, color = Mui.Dim, align = androidx.compose.ui.text.style.TextAlign.End, modifier = Modifier.width(30.dp))
        MuiLogo(logo, 36.dp, name = title)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            MuiText(title, size = 15, strong = on || playingHere)
            MuiText(line, size = 12, color = if (lineAccent) Mui.accent else Mui.Dim)
            if (progress != null) MuiProgress(progress, Modifier.padding(top = 2.dp), height = 3.dp)
        }
        if (playingHere) Icon(Icons.Default.PlayArrow, null, tint = Mui.accent, modifier = Modifier.size(20.dp))
    }
}

/** One stream of a game (its channel, the quality and source), with a tag when it is playing or the best one. */
@Composable
internal fun MuiPickerStream(logo: String?, name: String, sub: String, tag: String?, tagAccent: Boolean, on: Boolean, onClick: () -> Unit) {
    PickerRow(on, tagAccent, 58.dp, 0.dp, onClick, null) {
        MuiLogo(logo, 36.dp, name = name)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            MuiText(name, size = 15, strong = on)
            if (sub.isNotBlank()) MuiText(sub, size = 12, color = Mui.Dim)
        }
        if (tag != null) {
            MuiText(
                tag, size = 10, strong = true, color = if (tagAccent) Mui.onAccent else Mui.Text,
                modifier = Modifier.clip(RoundedCornerShape(5.dp))
                    .background(if (tagAccent) Mui.accent else Color.White.copy(alpha = 0.14f))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
    }
}

/** One choice in a game's hold-OK menu. */
@Composable
internal fun MuiPickerOption(title: String, sub: String, on: Boolean, onClick: () -> Unit) {
    PickerRow(on, false, 60.dp, 0.dp, onClick, null) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            MuiText(title, size = 15, strong = on)
            MuiText(sub, size = 12, color = Mui.Dim)
        }
    }
}

/** A game in the Sports tab: its title, the status with the stream line, and the score on the right. */
@Composable
internal fun MuiPickerGame(title: String, line: String, score: String?, tint: Boolean, on: Boolean, onClick: () -> Unit, onLongClick: () -> Unit) {
    PickerRow(on, tint, 64.dp, 0.dp, onClick, onLongClick) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            MuiText(title, size = 15, strong = on || tint)
            MuiText(line, size = 12, color = Mui.Dim)
        }
        if (score != null) MuiText(score, size = 15, strong = true)
    }
}

/** A short heading over a run of games ("Live now", a league). */
@Composable
internal fun MuiPickerSection(text: String) {
    MuiText(text.uppercase(), size = 12, strong = true, color = Mui.Dim, modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 3.dp))
}
