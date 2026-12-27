package com.nuvio.tv.ui.screens.settings

import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.nuvio.tv.R
import com.nuvio.tv.core.qr.QrCodeGenerator
import com.nuvio.tv.core.server.DeviceIpAddress
import com.nuvio.tv.livetv.thumbs.SeekrKeyServer
import com.nuvio.tv.livetv.thumbs.SeekrSettings
import com.nuvio.tv.livetv.thumbs.seekrKey
import com.nuvio.tv.livetv.ui.LiveDialog
import com.nuvio.tv.livetv.ui.LiveFocusRow
import com.nuvio.tv.livetv.ui.LiveText
import com.nuvio.tv.livetv.ui.LiveTextField
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import tv.seekr.previews.android.Seekr

/** Settings > Playback > Seek Thumbnails: the Seekr rows. */
@Composable
internal fun SeekrSettingsRows(thumbnailsOn: Boolean) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { SeekrSettings.load(context) }
    val s by SeekrSettings.values.collectAsState()
    var editing by remember { mutableStateOf(false) }
    var keyUnconfirmed by remember { mutableStateOf(false) }
    LaunchedEffect(s.apiKey, s.enabled) {
        keyUnconfirmed = false
        if (s.ready) keyUnconfirmed = withContext(Dispatchers.IO) {
            !runCatching { Seekr.create(apiKey = s.apiKey).validateKey() }.getOrDefault(false)
        }
    }

    SettingsToggleRow(
        title = stringResource(R.string.iptv_seekr_title),
        subtitle = stringResource(R.string.iptv_seekr_subtitle),
        checked = s.enabled,
        enabled = thumbnailsOn,
        onToggle = {
            val on = !s.enabled
            SeekrSettings.save(context) { it.copy(enabled = on) }
            if (on && s.apiKey.isEmpty()) editing = true
        }
    )
    SettingsActionRow(
        title = stringResource(R.string.iptv_seekr_key),
        subtitle = stringResource(R.string.iptv_seekr_key_desc),
        value = stringResource(if (s.apiKey.isEmpty()) R.string.iptv_seekr_key_none else R.string.iptv_seekr_key_set),
        enabled = thumbnailsOn,
        leadingIcon = Icons.Default.VpnKey,
        onClick = { editing = true }
    )
    if (keyUnconfirmed) SettingsNote(stringResource(R.string.iptv_seekr_key_bad), tone = SettingsNoteTone.Warning)
    if (editing) SeekrKeyDialog(hasKey = s.apiKey.isNotEmpty(), onDone = { editing = false })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SeekrKeyDialog(hasKey: Boolean, onDone: () -> Unit) {
    val context = LocalContext.current
    var input by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<Int?>(null) }
    var server by remember { mutableStateOf<SeekrKeyServer?>(null) }
    var address by remember { mutableStateOf<String?>(null) }
    DisposableEffect(Unit) { onDispose { server?.stop() } }
    val field = remember { FocusRequester() }
    val save = remember { FocusRequester() }

    fun store(key: String) {
        SeekrSettings.save(context) { it.copy(apiKey = key) }
        onDone()
    }
    fun submit() {
        val key = seekrKey(input)
        if (key == null) message = R.string.iptv_seekr_page_invalid else store(key)
    }
    fun showPhone() {
        val ip = DeviceIpAddress.get(context)
        if (ip == null) { message = R.string.error_network_required; return }
        val main = Handler(Looper.getMainLooper())
        // A moment before the dialog (and with it the page) closes, so the phone gets its answer.
        val running = server ?: SeekrKeyServer.start(context) { key -> main.postDelayed({ store(key) }, 1_000L) }
        if (running == null) { message = R.string.error_server_ports_unavailable; return }
        server = running
        address = "http://$ip:${running.listeningPort}${running.path}"
        message = null
    }

    LiveDialog(onDismiss = onDone) {
        LiveText(stringResource(R.string.iptv_seekr_key))
        Spacer(Modifier.height(12.dp))
        // The text editor consumes Down for cursor movement, even on a single line.
        Box(Modifier.onPreviewKeyEvent { event ->
            if (event.key != Key.DirectionDown) false else {
                if (event.type == KeyEventType.KeyDown) save.requestFocus()
                true
            }
        }) {
            LiveTextField(input, { input = it }, stringResource(R.string.iptv_seekr_key_hint),
                focusRequester = field, password = true, onDone = ::submit)
        }
        message?.let { LiveText(stringResource(it), maxLines = 3) }
        address?.let { url ->
            val qr = remember(url) { runCatching { QrCodeGenerator.generate(url, 420, margin = 1) }.getOrNull() }
            Spacer(Modifier.height(12.dp))
            LiveText(stringResource(R.string.iptv_seekr_phone_scan), maxLines = 3)
            if (qr != null) Image(qr.asImageBitmap(), contentDescription = null, modifier = Modifier.size(160.dp))
            LiveText(url, maxLines = 2)
        }
        Spacer(Modifier.height(16.dp))
        // Wraps: four buttons don't fit on one line in every language.
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            LiveFocusRow(modifier = Modifier.focusRequester(save), onClick = ::submit) { LiveText(stringResource(R.string.action_save)) }
            LiveFocusRow(onClick = ::showPhone) { LiveText(stringResource(R.string.iptv_seekr_phone)) }
            if (hasKey) LiveFocusRow(onClick = { store("") }) { LiveText(stringResource(R.string.action_clear)) }
            LiveFocusRow(onClick = onDone) { LiveText(stringResource(R.string.action_cancel)) }
        }
    }
    LaunchedEffect(Unit) {
        delay(80)
        runCatching { field.requestFocus() }
    }
}
