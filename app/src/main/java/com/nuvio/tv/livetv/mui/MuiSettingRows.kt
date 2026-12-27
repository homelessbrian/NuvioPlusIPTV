package com.nuvio.tv.livetv.mui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/*
 * Settings rows in the Modern look, for the drawers of Music and NuTube. Same shapes as the Live TV display panel:
 * a raised rounded row, the focus fill and accent, a small switch, and "value ›" for a choice.
 */

/** A group of rows under a small heading (and an optional note). */
@Composable
internal fun MuiSettingsGroup(
    modifier: Modifier = Modifier,
    title: String? = null,
    subtitle: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (title != null) {
            Row(Modifier.padding(start = 2.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                MuiText(title.uppercase(), size = 12, weight = FontWeight.Bold, color = Mui.Dim)
            }
        }
        if (subtitle != null) MuiText(subtitle, size = 12, color = Mui.Dim, maxLines = 3, modifier = Modifier.padding(start = 2.dp))
        content()
    }
}

@Composable
private fun RowShell(
    modifier: Modifier,
    enabled: Boolean,
    onClick: () -> Unit,
    onKey: ((Key) -> Boolean)?,
    requester: FocusRequester?,
    content: @Composable (Modifier) -> Unit,
) {
    val keys = if (onKey == null) Modifier else Modifier.onPreviewKeyEvent { e ->
        e.type == KeyEventType.KeyDown && onKey(e.key)
    }
    MuiFocusBox(modifier.then(keys), shape = RoundedCornerShape(12.dp), scale = 1f, requester = requester, fill = Mui.Focus, onClick = { if (enabled) onClick() }) { _ ->
        content(Modifier.fillMaxWidth().heightIn(min = 58.dp).clip(RoundedCornerShape(12.dp)).background(Mui.Raised.copy(alpha = 0.7f)).alpha(if (enabled) 1f else 0.45f))
    }
}

@Composable
private fun Titles(title: String, subtitle: String?, modifier: Modifier) {
    Column(modifier) {
        MuiText(title, size = 14, weight = FontWeight.SemiBold, maxLines = 2)
        if (!subtitle.isNullOrBlank()) MuiText(subtitle, size = 12, color = Mui.Dim, maxLines = 3)
    }
}

/** One switch: its name, a note under it, and a small switch in the accent colour when on. */
@Composable
internal fun MuiSwitchRow(
    title: String,
    subtitle: String?,
    checked: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    requester: FocusRequester? = null,
) {
    RowShell(modifier, enabled, onToggle, null, requester) { shell ->
        Row(shell.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Titles(title, subtitle, Modifier.weight(1f))
            Spacer(Modifier.width(8.dp))
            Box(Modifier.width(40.dp).size(width = 40.dp, height = 22.dp).clip(RoundedCornerShape(50)).background(if (checked) Mui.accent else Mui.Track)) {
                Box(
                    Modifier.padding(3.dp).size(16.dp).clip(CircleShape).background(if (checked) Mui.onAccent else Mui.Text)
                        .align(if (checked) Alignment.CenterEnd else Alignment.CenterStart)
                )
            }
        }
    }
}

/** A row that shows a value ("Gapless ›") or nothing; OK runs [onClick] (steps to the next choice, opens, signs in…). */
@Composable
internal fun MuiActionRow(
    title: String,
    subtitle: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    value: String? = null,
    enabled: Boolean = true,
    leadingIcon: ImageVector? = null,
    requester: FocusRequester? = null,
) {
    RowShell(modifier, enabled, onClick, null, requester) { shell ->
        Row(shell.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (leadingIcon != null) {
                Icon(leadingIcon, null, tint = Mui.accent, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(12.dp))
            }
            Titles(title, subtitle, Modifier.weight(1f))
            if (value != null) MuiText("$value ›", size = 13, weight = FontWeight.Bold, color = Mui.Text.copy(alpha = 0.85f), modifier = Modifier.padding(start = 8.dp))
        }
    }
}

/** A choice from a short list: Left/Right (or OK) step through it and wrap round. Shows "‹ value ›". */
@Composable
internal fun MuiChoiceRow(
    title: String,
    detail: String?,
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    requester: FocusRequester? = null,
) {
    val safe = selectedIndex.coerceIn(0, (options.size - 1).coerceAtLeast(0))
    val step: (Int) -> Unit = { d -> if (options.isNotEmpty()) onSelect((safe + d + options.size) % options.size) }
    // Arabic and Hebrew mirror the row, so the keys swap with its arrows.
    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    val back = if (rtl) Key.DirectionRight else Key.DirectionLeft
    val forward = if (rtl) Key.DirectionLeft else Key.DirectionRight
    RowShell(
        modifier, true, { step(1) },
        { key ->
            when (key) {
                back -> { step(-1); true }
                forward -> { step(1); true }
                else -> false
            }
        },
        requester,
    ) { shell ->
        Row(shell.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Titles(title, detail, Modifier.weight(1f))
            MuiText("‹  ${options.getOrElse(safe) { "" }}  ›", size = 13, weight = FontWeight.Bold, color = Mui.Text.copy(alpha = 0.85f), modifier = Modifier.padding(start = 8.dp))
        }
    }
}
