@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.nuvio.tv.livetv.mui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.nativeKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R

/**
 * The shared card of the redesign's dialogs (PIN, new group, delete group, record, fix match...): a dim
 * scrim, a rounded card centred on it, a title, a body, and a row of buttons. It holds the focus until it is
 * closed (Back closes it), and the buttons are reached with Left / Right.
 */
@Composable
internal fun MuiDialogFrame(
    title: String,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    width: Dp = 520.dp,
    body: @Composable ColumnScope.() -> Unit,
) {
    BackHandler(onBack = onClose)
    MuiReturnFocusOnClose()
    MuiScale {
        Box(Modifier.fillMaxSize().background(Mui.Scrim).muiOwnsRemote(onClose), contentAlignment = Alignment.Center) {
            Column(
                modifier.width(width).clip(RoundedCornerShape(22.dp)).background(Mui.Panel)
                    // At the bigger interface sizes a long dialog is taller than the screen.
                    .verticalScroll(rememberScrollState()).padding(28.dp)
                    .focusProperties { exit = { FocusRequester.Cancel } }
                    .focusGroup()
            ) {
                MuiText(title, size = 24, weight = FontWeight.Bold, maxLines = 2)
                if (subtitle != null) MuiText(subtitle, size = 15, color = Mui.Dim, modifier = Modifier.padding(top = 6.dp), maxLines = 3)
                Spacer(Modifier.height(18.dp))
                body()
            }
        }
    }
}

/** The buttons row at the foot of a dialog. */
@Composable
internal fun MuiDialogButtons(content: @Composable () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) { content() }
}

/** A message with a confirm button (red for a destructive one) and Cancel; the focus starts on Cancel, so a stray OK never deletes. */
@Composable
internal fun MuiConfirmDialog(
    title: String,
    message: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onClose: () -> Unit,
    danger: Boolean = true,
) {
    val cancel = remember { FocusRequester() }
    LaunchedEffect(Unit) { muiTakeFocus(cancel) }
    MuiDialogFrame(title = title, onClose = onClose, subtitle = message) {
        MuiDialogButtons {
            if (danger) MuiPill(confirmLabel, selected = false, off = Color(0xFF7A1F25), onClick = onConfirm)
            else MuiPill(confirmLabel, selected = true, onClick = onConfirm)
            MuiPill(stringResource(R.string.action_cancel), selected = false, requester = cancel, onClick = onClose)
        }
    }
}

/**
 * Asked before another channel ends paused (or behind live) TV. The highlight starts on Keep
 * watching. OK only counts once it's pressed in here: the press that picked the channel, or a
 * held button, must not answer the question.
 */
@Composable
internal fun MuiLeavePausedDialog(onKeep: () -> Unit, onLeave: () -> Unit) {
    val keep = remember { FocusRequester() }
    val pressed = remember { booleanArrayOf(false) }
    LaunchedEffect(Unit) { muiTakeFocus(keep) }
    MuiDialogFrame(
        title = stringResource(R.string.leave_paused_title), subtitle = stringResource(R.string.leave_paused_text), onClose = onKeep,
        modifier = Modifier.onPreviewKeyEvent { e ->
            if (e.key != Key.DirectionCenter && e.key != Key.Enter && e.key != Key.NumPadEnter) return@onPreviewKeyEvent false
            if (e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0) pressed[0] = true
            !pressed[0]
        },
    ) {
        MuiDialogButtons {
            MuiPill(stringResource(R.string.leave_paused_keep), selected = false, requester = keep, onClick = onKeep)
            MuiPill(stringResource(R.string.leave_paused_change), selected = false, onClick = onLeave)
        }
    }
}

/**
 * A one-line text box dialog (new group, rename): the field has an accent outline, OK / the keyboard's Done
 * confirms with [confirmLabel], Cancel or Back closes.
 */
@Composable
internal fun MuiNameDialog(
    title: String,
    initial: String,
    confirmLabel: String,
    onDone: (String) -> Unit,
    onClose: () -> Unit,
    hint: String? = null,
    placeholder: String = "",
) {
    var text by remember { mutableStateOf(initial) }
    val field = remember { FocusRequester() }
    LaunchedEffect(Unit) { muiTakeFocus(field) }
    MuiDialogFrame(title = title, onClose = onClose, subtitle = hint) {
        Box(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Mui.Card)
                .border(2.dp, Mui.accent, RoundedCornerShape(14.dp)).padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            if (text.isEmpty() && placeholder.isNotEmpty()) MuiText(placeholder, size = 20, color = Mui.Dim)
            BasicTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                textStyle = TextStyle(color = Color.White, fontSize = 20.sp),
                cursorBrush = SolidColor(Color.White),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { onDone(text) }),
                modifier = Modifier.fillMaxWidth().focusRequester(field),
            )
        }
        Spacer(Modifier.height(20.dp))
        MuiDialogButtons {
            MuiPill(confirmLabel, selected = true, onClick = { onDone(text) })
            MuiPill(stringResource(R.string.action_cancel), selected = false, onClick = onClose)
        }
    }
}

/**
 * The PIN dialog: the digits show as dots in an accent-outlined field. [wrongCount] goes up by one for every wrong
 * try; "Wrong PIN, try again" shows until the next key is typed.
 */
@Composable
internal fun MuiPinDialog(
    title: String,
    confirmLabel: String,
    wrongCount: Int,
    onDone: (String) -> Unit,
    onClose: () -> Unit,
    subtitle: String? = null,
) {
    var pin by remember { mutableStateOf("") }
    var clearedAt by remember { mutableStateOf(0) }
    val field = remember { FocusRequester() }
    LaunchedEffect(Unit) { muiTakeFocus(field) }
    val wrong = wrongCount > 0 && clearedAt < wrongCount
    MuiDialogFrame(title = title, onClose = onClose, subtitle = subtitle) {
        Box(
            Modifier.fillMaxWidth().height(60.dp).clip(RoundedCornerShape(14.dp)).background(Mui.Card)
                .border(2.dp, if (wrong) Mui.Live else Mui.accent, RoundedCornerShape(14.dp)).padding(horizontal = 18.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            BasicTextField(
                value = pin,
                onValueChange = { v -> pin = v.filter { it.isDigit() }.take(8); clearedAt = wrongCount },
                singleLine = true,
                // The digits are never drawn: the dots below stand for them.
                textStyle = TextStyle(color = Color.Transparent, fontSize = 1.sp),
                cursorBrush = SolidColor(Color.Transparent),
                // Marks the field as a password, so screen readers don't speak the digits either.
                visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { onDone(pin) }),
                modifier = Modifier.fillMaxWidth().focusRequester(field),
                decorationBox = {
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        val slots = maxOf(4, pin.length)
                        for (i in 0 until slots) {
                            val on = i < pin.length
                            Box(
                                Modifier.size(14.dp).clip(CircleShape)
                                    .background(if (on) Mui.Text else Color.Transparent)
                                    .border(2.dp, if (on) Mui.Text else Mui.Dim, CircleShape)
                            )
                        }
                    }
                },
            )
        }
        if (wrong) MuiText(stringResource(R.string.servers_pin_wrong), size = 15, color = Mui.Live, modifier = Modifier.padding(top = 10.dp))
        Spacer(Modifier.height(20.dp))
        MuiDialogButtons {
            MuiPill(confirmLabel, selected = true, onClick = { onDone(pin) })
            MuiPill(stringResource(R.string.action_cancel), selected = false, onClick = onClose)
        }
    }
}
