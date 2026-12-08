package com.nuvio.tv.ui.screens.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.nuvio.vpn.android.DocumentPicker
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * A VPN profile file opened with the app from a file manager ("Open with"). The app opens
 * Settings › VPN, which imports it the same way as a picked file.
 */
object VpnOpenedFile {
    data class Request(val uri: Uri, val openVpn: Boolean)

    val pending = MutableStateFlow<Request?>(null)

    /** True when [intent] was a VPN profile file and is now waiting to be imported. */
    fun offer(context: Context, intent: Intent?): Boolean {
        val openVpn = runCatching { DocumentPicker.openedFileIsOpenVpn(context, intent) }.getOrNull() ?: return false
        val uri = intent?.data ?: return false
        pending.value = Request(uri, openVpn)
        return true
    }
}
