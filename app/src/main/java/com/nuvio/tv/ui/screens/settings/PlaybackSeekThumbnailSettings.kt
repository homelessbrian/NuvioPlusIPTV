package com.nuvio.tv.ui.screens.settings

import android.content.Context
import android.text.format.DateFormat
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.SdStorage
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Button
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.livetv.thumbs.SeekThumbSettings
import com.nuvio.tv.livetv.thumbs.SeekThumbs
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.screens.player.seekpreview.SeekrKeyPrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Date

/** Settings > Playback > Seek Thumbnails. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun PlaybackSeekThumbnailSection() {
    SeekThumbnailRows()
    val thumbs by SeekThumbSettings.values.collectAsState()
    SeekrSettingsRows(thumbnailsOn = thumbs.enabled)
}

@Composable
private fun SeekThumbnailRows() {
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        SeekThumbSettings.load(context)
        SeekrKeyPrefs.load(context)
    }
    val s by SeekThumbSettings.values.collectAsState()
    val seekrKey by SeekrKeyPrefs.apiKey.collectAsState()
    val scope = rememberCoroutineScope()
    val lowMemoryBox = remember { SeekThumbSettings.isLowMemoryDevice(context) }
    var savedBytes by remember { mutableStateOf<Long?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    var showSeekrDialog by remember { mutableStateOf(false) }
    LaunchedEffect(refresh, s.enabled) {
        savedBytes = withContext(Dispatchers.IO) { runCatching { SeekThumbs.savedBytes(context) }.getOrNull() }
    }
    fun update(change: (SeekThumbSettings.Values) -> SeekThumbSettings.Values) = SeekThumbSettings.update(context, change)

    SettingChoices {
        ChoiceRow(context.getString(R.string.iptv_thumbs_title), "shared:seek_thumbnails/enabled") {
            SettingsToggleRow(
                title = context.getString(R.string.iptv_thumbs_title),
                subtitle = context.getString(R.string.iptv_thumbs_subtitle),
                checked = s.enabled,
                onToggle = { update { it.copy(enabled = !it.enabled) } }
            )
        }
        SettingsActionRow(
            title = "Seekr API Key",
            subtitle = "Instant filmstrip previews from Seekr.tv; falls back to on-device generation while scrubbing when unavailable",
            value = if (seekrKey.isBlank()) "Not set" else "Configured",
            enabled = s.enabled,
            leadingIcon = Icons.Default.Key,
            onClick = { showSeekrDialog = true }
        )
        if (showSeekrDialog) {
            SeekrApiKeyDialog(
                currentKey = seekrKey,
                onDismiss = { showSeekrDialog = false },
                onSave = { newKey ->
                    SeekrKeyPrefs.save(context, newKey)
                    showSeekrDialog = false
                }
            )
        }
        SettingsNote(context.getString(R.string.iptv_thumbs_works_on))
        if (lowMemoryBox) {
            SettingsNote(
                context.getString(R.string.iptv_thumbs_low_memory_note),
                tone = SettingsNoteTone.Warning
            )
        }
        ChoiceRow(context.getString(R.string.iptv_thumbs_include_4k), "shared:seek_thumbnails/include_4k", enabled = s.enabled) {
            SettingsToggleRow(
                title = context.getString(R.string.iptv_thumbs_include_4k),
                subtitle = context.getString(R.string.iptv_thumbs_include_4k_desc),
                checked = s.include4k,
                enabled = s.enabled,
                onToggle = { update { it.copy(include4k = !it.include4k) } }
            )
        }
        ChoiceRow(context.getString(R.string.iptv_thumbs_when_to_make), "shared:seek_thumbnails/when", enabled = s.enabled) {
            SettingsActionRow(
                title = context.getString(R.string.iptv_thumbs_when_to_make),
                subtitle = context.getString(whenDetailRes(s.whenToMake)),
                value = context.getString(whenLabelRes(s.whenToMake)),
                enabled = s.enabled,
                leadingIcon = Icons.Default.Schedule,
                onClick = {
                    val all = SeekThumbSettings.When.entries
                    update { it.copy(whenToMake = all[(all.indexOf(it.whenToMake) + 1) % all.size]) }
                }
            )
        }
        ChoiceRow(context.getString(R.string.iptv_thumbs_storage_limit), "shared:seek_thumbnails/storage_mb", enabled = s.enabled) {
            SettingsActionRow(
                title = context.getString(R.string.iptv_thumbs_storage_limit),
                subtitle = context.getString(R.string.iptv_thumbs_storage_limit_desc),
                value = context.getString(R.string.iptv_thumbs_size_mb, s.storageMb.toString()),
                enabled = s.enabled,
                leadingIcon = Icons.Default.SdStorage,
                onClick = {
                    val all = SeekThumbSettings.STORAGE_CHOICES
                    update { it.copy(storageMb = all[(all.indexOf(it.storageMb) + 1) % all.size]) }
                }
            )
        }
        SettingsActionRow(
            title = context.getString(R.string.iptv_thumbs_clear),
            subtitle = context.getString(R.string.iptv_thumbs_clear_desc),
            value = savedBytes?.let { formatSize(context, it) },
            leadingIcon = Icons.Default.DeleteSweep,
            onClick = {
                scope.launch {
                    withContext(Dispatchers.IO) { runCatching { SeekThumbs.clearAll(context) } }
                    refresh++
                }
            }
        )
        if (s.lastLowMemoryAt > 0L) {
            val date = Date(s.lastLowMemoryAt)
            SettingsNote(
                context.getString(
                    R.string.iptv_thumbs_last_paused,
                    DateFormat.getMediumDateFormat(context).format(date),
                    DateFormat.getTimeFormat(context).format(date)
                )
            )
        }
    }
}

private fun formatSize(context: Context, bytes: Long): String = when {
    bytes < 1024L * 1024L -> context.getString(R.string.iptv_thumbs_size_kb, (bytes / 1024L).toString())
    else -> context.getString(R.string.iptv_thumbs_size_mb, "%.1f".format(bytes / (1024.0 * 1024.0)))
}

private fun whenLabelRes(w: SeekThumbSettings.When): Int = when (w) {
    SeekThumbSettings.When.SEEKING -> R.string.iptv_thumbs_when_seeking
    SeekThumbSettings.When.WATCHING -> R.string.iptv_thumbs_when_watching
    SeekThumbSettings.When.RIGHT_AWAY -> R.string.iptv_thumbs_when_right_away
}

private fun whenDetailRes(w: SeekThumbSettings.When): Int = when (w) {
    SeekThumbSettings.When.SEEKING -> R.string.iptv_thumbs_when_seeking_desc
    SeekThumbSettings.When.WATCHING -> R.string.iptv_thumbs_when_watching_desc
    SeekThumbSettings.When.RIGHT_AWAY -> R.string.iptv_thumbs_when_right_away_desc
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun SeekrApiKeyDialog(
    currentKey: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var draft by remember(currentKey) { mutableStateOf(currentKey) }
    var status by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf(false) }
    var phoneUrl by remember { mutableStateOf<String?>(null) }
    var serverError by remember { mutableStateOf<String?>(null) }
    var serverHandle by remember { mutableStateOf<com.nuvio.tv.livetv.crash.PhoneInputServer.Handle?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        val handle = withContext(Dispatchers.IO) {
            com.nuvio.tv.livetv.crash.PhoneInputServer.start(
                title = "Seekr API Key",
                prompt = "Paste your Seekr.tv API key below to send it straight to your TV:",
                placeholder = "sk_live_...",
                sendLabel = "Send to TV",
                sentMessage = "Key sent to your TV! Checking validity…",
                nothingMessage = "Please paste a valid Seekr API key first.",
                onValue = { received ->
                    scope.launch(Dispatchers.Main) {
                        val trimmed = received.trim()
                        draft = trimmed
                        checking = true
                        status = "Received from phone — checking key…"
                        val valid = SeekrKeyPrefs.validate(trimmed)
                        checking = false
                        if (valid) {
                            status = "Valid Seekr API key — saved!"
                            onSave(trimmed)
                        } else {
                            status = "Key received, but Seekr rejected it (or unreachable). Tap Save to keep anyway."
                        }
                    }
                }
            )
        }
        serverHandle = handle
        phoneUrl = handle?.url
        if (handle == null) {
            serverError = "No local Wi-Fi/LAN\naddress found"
        }
    }

    DisposableEffect(Unit) {
        onDispose { serverHandle?.stop() }
    }

    val qrBitmap = remember(phoneUrl) {
        phoneUrl?.let { url ->
            runCatching { com.nuvio.tv.core.qr.QrCodeGenerator.generate(url, 512, margin = 3) }.getOrNull()
        }
    }

    NuvioDialog(
        onDismiss = onDismiss,
        title = "Seekr API Key",
        subtitle = "Scan the QR code with your phone to paste your key, or type it below. Leave empty for on-device only.",
        width = 640.dp
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Left: Phone QR pairing card
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (qrBitmap != null) {
                    Image(
                        bitmap = qrBitmap.asImageBitmap(),
                        contentDescription = "Scan with phone to enter Seekr API key",
                        modifier = Modifier
                            .size(160.dp)
                            .background(Color.White, RoundedCornerShape(10.dp))
                            .padding(8.dp)
                    )
                    Text(
                        text = phoneUrl.orEmpty().removePrefix("http://"),
                        color = Color.White.copy(alpha = 0.85f),
                        fontSize = 11.sp
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(160.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0x22FFFFFF)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = serverError ?: "Starting QR\nserver…",
                            color = Color.White.copy(alpha = 0.7f),
                            fontSize = 12.sp
                        )
                    }
                }
            }

            // Right: Manual input + status + actions
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Or enter manually:",
                    color = Color.White.copy(alpha = 0.7f),
                    fontSize = 12.sp
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0x22FFFFFF), RoundedCornerShape(8.dp))
                        .border(1.dp, Color(0x44FFFFFF), RoundedCornerShape(8.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    BasicTextField(
                        value = draft,
                        onValueChange = { draft = it; status = null },
                        singleLine = true,
                        textStyle = TextStyle(color = Color.White, fontSize = 14.sp),
                        cursorBrush = SolidColor(Color.White),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (draft.isEmpty()) {
                        Text(text = "sk_live_...", color = Color.White.copy(alpha = 0.4f), fontSize = 14.sp)
                    }
                }
                status?.let { msg ->
                    Text(text = msg, color = Color.White.copy(alpha = 0.9f), fontSize = 12.sp)
                }
                Spacer(modifier = Modifier.height(2.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(onClick = onDismiss) { Text("Cancel") }
                    Button(
                        enabled = !checking && draft.isNotBlank(),
                        onClick = {
                            checking = true
                            status = "Checking key…"
                            scope.launch {
                                val valid = SeekrKeyPrefs.validate(draft)
                                status = if (valid) "Valid Seekr API key." else "Key rejected or Seekr unreachable."
                                checking = false
                            }
                        }
                    ) { Text(if (checking) "Checking…" else "Test") }
                    Button(onClick = { onSave(draft) }) { Text("Save") }
                }
            }
        }
    }
}
