package com.nuvio.tv.livetv.ondemand

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import com.nuvio.tv.livetv.mui.MuiConfirmDialog
import kotlinx.coroutines.launch

/** For a "Remove download?" question: whether to say that the drive isn't connected, so the file stays on it. */
internal class MissingDrive(private val downloads: VodDownloads, private val profile: Int?, private val ids: List<String>) {
    var warn by mutableStateOf(false)
        private set

    /** Looks at the drives; true when the warning has only now come up, so the user should read it first. */
    suspend fun justFound(): Boolean {
        if (warn || profile == null || ids.isEmpty()) return false
        if (!downloads.anyUnreachable(profile, ids) || warn) return false
        warn = true
        return true
    }
}

@Composable
internal fun rememberMissingDrive(profile: Int?, ids: List<String>): MissingDrive {
    val app = LocalContext.current.applicationContext
    val missing = remember(app, profile, ids) { MissingDrive(vodDownloads(app), profile, ids) }
    LaunchedEffect(missing) { missing.justFound() }
    return missing
}

/** Asks before removing downloads, and says so when their drive isn't connected. */
@Composable
internal fun MuiRemoveDownloadDialog(profile: Int?, ids: List<String>, message: String, onConfirm: () -> Unit, onClose: () -> Unit) {
    val missing = rememberMissingDrive(profile, ids)
    val scope = rememberCoroutineScope()
    MuiConfirmDialog(
        title = stringResource(R.string.iptv_od_remove_download),
        message = if (missing.warn) message + "\n" + stringResource(R.string.iptv_od_remove_not_connected) else message,
        confirmLabel = stringResource(R.string.iptv_od_remove_download),
        onConfirm = { scope.launch { if (!missing.justFound()) onConfirm() } },
        onClose = onClose,
    )
}
