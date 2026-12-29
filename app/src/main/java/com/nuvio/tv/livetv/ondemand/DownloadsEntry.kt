package com.nuvio.tv.livetv.ondemand

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** True once this profile has anything downloaded or downloading (the side menu's Downloads entry). */
@Composable
fun rememberHasDownloads(): Boolean {
    val context = LocalContext.current
    androidx.compose.runtime.LaunchedEffect(context) {
        com.nuvio.tv.ui.screens.settings.DownloadsPrefs.ensureLoaded(context)
    }
    val downloadsEnabled by com.nuvio.tv.ui.screens.settings.DownloadsPrefs.enabled.collectAsStateWithLifecycle()
    if (!downloadsEnabled) return false
    val profile = activeDownloadProfile() ?: return false
    val downloads = remember(context) { vodDownloads(context) }
    val list by remember(downloads, profile) { downloads.entries(profile) }.collectAsStateWithLifecycle()
    // Songs count too: they have their own Music tab on the Downloads page.
    return list.isNotEmpty()
}

/**
 * Where the Downloads page opens when a Home row card sends you there: a show's folder, or a
 * download's options. Taken once by the page.
 */
object DownloadsLaunch {
    data class Request(val showKey: String? = null, val downloadId: String? = null)

    @Volatile private var request: Request? = null

    fun open(showKey: String? = null, downloadId: String? = null) { request = Request(showKey, downloadId) }

    fun take(): Request? = request.also { request = null }
}
