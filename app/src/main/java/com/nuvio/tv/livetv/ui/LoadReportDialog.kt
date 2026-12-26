package com.nuvio.tv.livetv.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.tv.livetv.model.LiveTvLoadReport
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.R

/**
 * Developer tool: what Live TV did while loading this time (saved copies used or not and why,
 * with timings), plus a QR code so a user can send it from their phone.
 */
@Composable
fun LoadReportDialog(onDismiss: () -> Unit) {
    val capturing = frameCaptureActive()
    val reportHeight = (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp - 230)
        .coerceIn(160, 380).dp
    val reportTitle = stringResource(R.string.iptv_settings_support_report_title)
    val lines by LiveTvLoadReport.lines.collectAsStateWithLifecycle()
    val text = lines.joinToString("\n")
    // The whole report as a web page on the home network, opened from a phone (a QR code can
    // only hold the last few lines). Runs only while this screen is open.
    var handle by remember { mutableStateOf<com.nuvio.tv.livetv.crash.ReportServer.Handle?>(null) }
    var noNetwork by remember { mutableStateOf(false) }
    val reportContext = androidx.compose.ui.platform.LocalContext.current
    androidx.compose.runtime.DisposableEffect(reportTitle) {
        val h = com.nuvio.tv.livetv.crash.ReportServer.start(
            reportTitle, short = { LiveTvLoadReport.shortText() },
            text = { LiveTvLoadReport.fullText() }, context = reportContext
        )
        handle = h
        noNetwork = h == null
        onDispose { h?.stop() }
    }
    val qr = remember(handle?.url) {
        handle?.url?.let { runCatching { com.nuvio.tv.core.qr.QrCodeGenerator.generate(it, 360) }.getOrNull() }
    }
    LiveDialog(onDismiss = onDismiss, width = 860.dp) {
        LiveText(reportTitle, size = 20.sp, weight = FontWeight.Bold)
        LiveText(
            stringResource(R.string.iptv_settings_support_report_subtitle),
            color = NuvioTheme.colors.TextSecondary, size = 13.sp
        )
        LiveText(LiveTvLoadReport.buildLine, color = NuvioTheme.colors.TextSecondary, size = 13.sp)
        val settingsLines by androidx.compose.runtime.produceState(emptyList<String>()) {
            value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { LiveTvLoadReport.settingsLines() }
        }
        settingsLines.forEach { LiveText(it, color = NuvioTheme.colors.TextSecondary, size = 13.sp) }
        val thumbnailLines by LiveTvLoadReport.thumbnails.collectAsStateWithLifecycle()
        thumbnailLines.values.forEach { LiveText(it, color = NuvioTheme.colors.TextSecondary, size = 13.sp) }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            // Scrolls with the remote (it couldn't be scrolled at all): opens at the newest lines,
            // ▲ goes back; ▼ at the end moves on to Close.
            val listState = rememberLazyListState()
            val scope = rememberCoroutineScope()
            val listFocus = remember { FocusRequester() }
            var listFocused by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) {
                if (lines.isNotEmpty()) listState.scrollToItem(lines.lastIndex)
                delay(60); runCatching { listFocus.requestFocus() }
            }
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(max = reportHeight)
                    .border(
                        if (listFocused) 2.dp else 1.dp,
                        if (listFocused) NuvioTheme.colors.FocusRing else Color.Transparent,
                        RoundedCornerShape(8.dp)
                    )
                    .padding(6.dp)
                    .focusRequester(listFocus)
                    .onFocusChanged { listFocused = it.isFocused }
                    .onPreviewKeyEvent { e ->
                        if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        when (e.key) {
                            Key.DirectionUp -> {
                                if (!listState.canScrollBackward) return@onPreviewKeyEvent false
                                scope.launch { listState.scrollBy(-240f) }; true
                            }
                            Key.DirectionDown -> {
                                if (!listState.canScrollForward) return@onPreviewKeyEvent false
                                scope.launch { listState.scrollBy(240f) }; true
                            }
                            else -> false
                        }
                    }
                    .focusable()
            ) {
                if (lines.isEmpty()) item { LiveText(stringResource(R.string.iptv_settings_support_report_empty), size = 13.sp) }
                items(lines) { line ->
                    androidx.tv.material3.Text(
                        text = line, fontSize = 12.sp, fontFamily = FontFamily.Monospace,
                        color = NuvioTheme.colors.TextPrimary
                    )
                }
            }
            Column(Modifier.width(210.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                LiveText(stringResource(R.string.iptv_settings_support_report_send), size = 13.sp, weight = FontWeight.Bold)
                if (noNetwork) {
                    LiveText(stringResource(R.string.iptv_settings_support_report_no_network), size = 11.sp, color = NuvioTheme.colors.TextSecondary)
                } else {
                    LiveText(
                        stringResource(R.string.iptv_settings_support_report_phone_instructions),
                        size = 11.sp, color = NuvioTheme.colors.TextSecondary
                    )
                }
                qr?.let {
                    Image(
                        bitmap = it.asImageBitmap(),
                        contentDescription = null,
                        modifier = Modifier.size(150.dp).background(Color.White).padding(6.dp)
                    )
                }
                handle?.url?.let { LiveText(it.removePrefix("http://"), size = 11.sp, color = NuvioTheme.colors.TextPrimary) }
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            MenuItem(
                stringResource(if (capturing) R.string.iptv_settings_support_capture_stop else R.string.iptv_settings_support_capture_start),
                modifier = Modifier.weight(3f),
                onClick = { if (capturing) FrameCapture.stop() else FrameCapture.start() }
            )
            MenuItem(stringResource(R.string.action_close), modifier = Modifier.weight(1f), onClick = onDismiss)
        }
        LiveText(
            stringResource(R.string.iptv_settings_support_capture_hint),
            color = NuvioTheme.colors.TextSecondary, size = 12.sp, maxLines = 2
        )
    }
}
