@file:OptIn(ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.ui.screens.setup

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.core.qr.QrCodeGenerator
import com.nuvio.tv.ui.components.LoadingIndicator

/**
 * First-time setup has its own colours, taken from the app's logo: whoever sees it hasn't picked a theme yet. Everything
 * after it follows the theme as usual.
 */
internal object SetupLook {
    val Background = Color(0xFF0D0D0D)
    val Card = Color(0xDB1E1D26)
    val CardFocused = Color(0xFF25232F)
    val CardPicked = Color(0xFF303038)
    val Line = Color(0xFF35333F)
    val Button = Color(0xFF262626)
    val Text = Color.White
    val TextSoft = Color(0xFFB8B8B8)
    val Error = Color(0xFFFF8A80)
    private val colors = listOf(Color(0xFF4DE8F4), Color(0xFF7C8CF5), Color(0xFFB44DF2))
    val Logo: Brush = Brush.linearGradient(colors)
    val LogoAcross: Brush = Brush.horizontalGradient(colors)

    val Iptv = icon("iptv", "M3 7h18v12H3zM8 3l4 4 4-4")
    val Addons = icon("addons", "M4 4h7v7H4zM13 13h7v7h-7zM4 13h7v7H4zM16.5 4v7M13 7.5h7")
    val Debrid = icon("debrid", "M7 18a4.5 4.5 0 0 1-.5-9A6 6 0 0 1 18 8.5a4.8 4.8 0 0 1-.5 9.5zM12 11v5M9.8 14l2.2 2.2 2.2-2.2")
    val Server = icon("server", "M3 4.5h18v12H3zM8 20.5h8M12 16.5v4M10 8l4.5 2.5L10 13z")
    val NuTube = icon("nutube", "M3 6.5h18v11H3zM10 9.5l5 2.5-5 2.5z")
    val Music = icon("music", "M9 18V5l11-2v13M9 18a3 3 0 1 1-6 0 3 3 0 0 1 6 0zM20 16a3 3 0 1 1-6 0 3 3 0 0 1 6 0z")
    val Tracking = icon("tracking", "M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18zM8 12l3 3 5-6")
    val Usenet = icon("usenet", "M4 4h16v6H4zM4 14h16v6H4zM8 7h.01M8 17h.01")

    private fun icon(name: String, path: String): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).addPath(
            pathData = addPathNodes(path),
            stroke = Brush.linearGradient(colors, start = Offset(3f, 3f), end = Offset(21f, 21f)),
            strokeLineWidth = 1.8f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ).build()
}

/** The screen's own scale, for parts borrowed from Settings: those are drawn for it, not for the 1280-wide setup page. */
private val LocalScreenDensity = staticCompositionLocalOf<Density?> { null }

@Composable
internal fun AtScreenSize(content: @Composable () -> Unit) {
    val own = LocalScreenDensity.current
    if (own == null) content() else CompositionLocalProvider(LocalDensity provides own, content = content)
}

/** A setup page: laid out 1280 wide on every TV, with the logo's play mark faint in the background. */
@Composable
internal fun SetupPage(content: @Composable BoxScope.() -> Unit) {
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxSize().background(SetupLook.Background).clipToBounds()) {
        val k = minOf(constraints.maxWidth / density.density / 1280f, constraints.maxHeight / density.density / 720f)
            .coerceAtLeast(0.3f)
        CompositionLocalProvider(
            LocalScreenDensity provides density,
            LocalDensity provides Density(density.density * k, density.fontScale.coerceAtMost(1.1f)),
            LocalContentColor provides SetupLook.Text
        ) {
            Image(
                painter = painterResource(R.drawable.setup_mark),
                contentDescription = null,
                contentScale = ContentScale.FillBounds,
                alpha = 0.3f,
                // Taller than the page on purpose, so it's laid out without the page's limits.
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .wrapContentSize(Alignment.TopEnd, unbounded = true)
                    .offset(x = 150.dp, y = (-90).dp)
                    .size(827.dp, 900.dp)
            )
            Box(Modifier.fillMaxSize(), content = content)
        }
    }
}

@Composable
internal fun SetupText(
    text: String,
    size: Int,
    modifier: Modifier = Modifier,
    color: Color = SetupLook.TextSoft,
    bold: Boolean = false,
    maxLines: Int = Int.MAX_VALUE,
    align: TextAlign? = null
) {
    Text(
        text = text,
        modifier = modifier,
        color = color,
        fontSize = size.sp,
        lineHeight = (size * 1.4f).sp,
        fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        textAlign = align
    )
}

/** Something to press: a card with the logo's colours around it while the remote is on it. [picked]: the one shown beside it. */
@Composable
internal fun SetupCardButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    picked: Boolean = false,
    corner: Int = 16,
    content: @Composable BoxScope.() -> Unit
) {
    val shape = RoundedCornerShape(corner.dp)
    Surface(
        onClick = onClick,
        modifier = modifier,
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (picked) SetupLook.CardPicked else SetupLook.Card,
            contentColor = SetupLook.Text,
            focusedContainerColor = SetupLook.CardFocused,
            focusedContentColor = SetupLook.Text,
            pressedContainerColor = SetupLook.CardFocused,
            pressedContentColor = SetupLook.Text
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(BorderStroke(1.dp, if (picked) Color(0xFF6A6A72) else SetupLook.Line), shape = shape),
            focusedBorder = Border(BorderStroke(3.dp, SetupLook.Logo), shape = shape),
            pressedBorder = Border(BorderStroke(3.dp, SetupLook.Logo), shape = shape)
        ),
        shape = ClickableSurfaceDefaults.shape(shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f, pressedScale = 1f),
        content = content
    )
}

@Composable
internal fun SetupButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    wide: Boolean = false
) {
    val shape = RoundedCornerShape(50)
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.height(50.dp).then(if (wide) Modifier.fillMaxWidth() else Modifier),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = SetupLook.Button,
            contentColor = SetupLook.Text,
            focusedContainerColor = Color.White,
            focusedContentColor = SetupLook.Background,
            pressedContainerColor = Color.White,
            pressedContentColor = SetupLook.Background,
            disabledContainerColor = SetupLook.Button.copy(alpha = 0.6f),
            disabledContentColor = SetupLook.TextSoft
        ),
        shape = ClickableSurfaceDefaults.shape(shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f, pressedScale = 1f)
    ) {
        Box(
            Modifier.height(50.dp).padding(horizontal = 28.dp).align(if (wide) Alignment.CenterStart else Alignment.Center),
            contentAlignment = Alignment.Center
        ) {
            Text(text = text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** "Connected" and what it is connected as, in place of a code or a form. */
@Composable
internal fun SetupConnected(title: String, detail: String?, modifier: Modifier = Modifier) {
    SetupPanel(title, modifier) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            SetupTag(stringResource(R.string.iptv_settings_connected), done = true)
            if (!detail.isNullOrBlank()) SetupText(detail, 17, maxLines = 1)
        }
    }
}

/** A panel with a heading. */
@Composable
internal fun SetupPanel(title: String?, modifier: Modifier = Modifier, gap: Int = 18, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(SetupLook.Card)
            .padding(26.dp),
        verticalArrangement = Arrangement.spacedBy(gap.dp)
    ) {
        if (title != null) SetupText(title, 20, color = SetupLook.Text, bold = true, maxLines = 1)
        content()
    }
}

/** A labelled text box. OK opens the keyboard, as everywhere in the app. */
@Composable
internal fun SetupField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    hint: String = "",
    keyboard: KeyboardType = KeyboardType.Text,
    secret: Boolean = false,
    onDone: () -> Unit = {}
) {
    val input = remember { FocusRequester() }
    val keys = LocalSoftwareKeyboardController.current
    var editing by remember { mutableStateOf(false) }
    LaunchedEffect(editing) {
        if (editing) {
            input.requestFocus()
            keys?.show()
        }
    }
    val shape = RoundedCornerShape(12.dp)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SetupText(label, 14, maxLines = 1)
        Surface(
            onClick = { editing = true },
            modifier = Modifier.fillMaxWidth(),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = SetupLook.Button,
                contentColor = SetupLook.Text,
                focusedContainerColor = SetupLook.CardFocused,
                focusedContentColor = SetupLook.Text,
                pressedContainerColor = SetupLook.CardFocused,
                pressedContentColor = SetupLook.Text
            ),
            border = ClickableSurfaceDefaults.border(
                border = Border(BorderStroke(1.dp, if (editing) SetupLook.TextSoft else Color(0xFF3A3A3A)), shape = shape),
                focusedBorder = Border(BorderStroke(3.dp, SetupLook.Logo), shape = shape)
            ),
            shape = ClickableSurfaceDefaults.shape(shape),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1f, pressedScale = 1f)
        ) {
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .focusRequester(input)
                    .onFocusChanged {
                        if (!it.isFocused && editing) {
                            editing = false
                            keys?.hide()
                        }
                    },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = keyboard, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = {
                    editing = false
                    keys?.hide()
                    onDone()
                }),
                textStyle = TextStyle(
                    color = SetupLook.Text,
                    fontSize = 17.sp,
                    fontFamily = MaterialTheme.typography.bodyMedium.fontFamily,
                    textDirection = TextDirection.Content
                ),
                cursorBrush = SolidColor(if (editing) Color.White else Color.Transparent),
                visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
                decorationBox = { inner ->
                    if (value.isEmpty()) SetupText(hint, 17, color = Color(0xFF8E8E96), maxLines = 1)
                    inner()
                }
            )
        }
    }
}

/** What's going on, in one or two lines; read out when it changes. */
@Composable
internal fun SetupStatus(text: String, modifier: Modifier = Modifier, error: Boolean = false, busy: Boolean = false) {
    Row(
        modifier = modifier.semantics { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (busy) LoadingIndicator(modifier = Modifier.size(20.dp))
        SetupText(text, 16, color = if (error) SetupLook.Error else SetupLook.TextSoft, maxLines = 3)
    }
}

@Composable
internal fun SetupQr(link: String?, size: Int = 300) {
    val code = remember(link) {
        link?.let { runCatching { QrCodeGenerator.generate(it, 480, margin = 2).asImageBitmap() }.getOrNull() }
    }
    Box(
        Modifier.size(size.dp).clip(RoundedCornerShape(12.dp)).background(if (code != null) Color.White else SetupLook.Button),
        contentAlignment = Alignment.Center
    ) {
        if (code != null) {
            Image(code, contentDescription = stringResource(R.string.cd_qr_code), modifier = Modifier.fillMaxSize())
        } else {
            LoadingIndicator(modifier = Modifier.size(40.dp))
        }
    }
}

/** A sign-in on another device, as far as it has got. */
internal class SignInCode(
    /** What the QR code opens; null until there is a code. */
    val link: String?,
    val code: String?,
    /** The page to type the code on, for someone who can't scan. */
    val page: String?,
    val error: String? = null,
    /** Offered next to an error. */
    val onNewCode: (() -> Unit)? = null
)

/** "Connect Torbox": the QR code, the code itself and what happens next. */
@Composable
internal fun SignInCodePanel(
    title: String,
    state: SignInCode,
    modifier: Modifier = Modifier,
    note: String = stringResource(R.string.setup_code_moves_on),
    /** Another way in, under the code. */
    extra: @Composable () -> Unit = {}
) {
    SetupPanel(title, modifier) {
        if (state.error != null && state.code == null) {
            SetupStatus(state.error, error = true)
            state.onNewCode?.let { SetupButton(stringResource(R.string.action_retry), it) }
            extra()
            return@SetupPanel
        }
        Row(horizontalArrangement = Arrangement.spacedBy(28.dp), verticalAlignment = Alignment.CenterVertically) {
            SetupQr(state.link)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (state.code == null) {
                    SetupStatus(stringResource(R.string.servers_code_starting))
                } else {
                    SetupText(stringResource(R.string.setup_code_scan), 17)
                    Text(
                        text = state.code,
                        fontSize = (if (state.code.length > 9) 34 else 44).sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 2.sp,
                        maxLines = 1,
                        color = SetupLook.Text
                    )
                    state.page?.let { SetupText(it.removePrefix("https://").removePrefix("http://"), 15, maxLines = 1) }
                    if (state.error != null) {
                        SetupStatus(state.error, error = true)
                        state.onNewCode?.let { SetupButton(stringResource(R.string.servers_new_code), it) }
                    } else {
                        SetupText(note, 16)
                    }
                }
                extra()
            }
        }
    }
}

/** A small label on a tile: white once something is set up, grey while it's still busy. */
@Composable
internal fun SetupTag(text: String, done: Boolean) {
    val shape = RoundedCornerShape(50)
    Box(
        Modifier
            .clip(shape)
            .background(if (done) Color.White else Color(0xFF3A3A3A))
            .then(if (done) Modifier else Modifier.border(1.dp, Color(0xFF55555E), shape))
            .padding(horizontal = 12.dp, vertical = 3.dp)
    ) {
        Text(
            text = text,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (done) SetupLook.Background else SetupLook.Text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
