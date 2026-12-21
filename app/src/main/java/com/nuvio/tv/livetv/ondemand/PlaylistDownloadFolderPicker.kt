package com.nuvio.tv.livetv.ondemand

import com.nuvio.tv.R
import androidx.compose.ui.res.stringResource
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.nuvio.tv.livetv.record.DriveFolders
import com.nuvio.tv.livetv.record.RecordingStorage
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.screens.settings.DriveFolderDialog
import com.nuvio.tv.ui.screens.settings.SettingsActionRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/** Android folder picker where available; Fire TV can instead use the existing TV drive browser. */
@Composable
internal fun PlaylistDownloadFolderPicker(
    profile: Int,
    onChosen: () -> Unit,
    onDismiss: () -> Unit,
    /** Set to only pick a folder (to move downloads into), leaving where new downloads go as it is. */
    onPicked: ((VodDownloadFolder) -> Unit)? = null,
    /** The pop-up's title when [onPicked] picks a folder for something other than moving downloads. */
    @androidx.annotation.StringRes title: Int? = null,
    /** The line under [title]. */
    @androidx.annotation.StringRes hint: Int? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var browse by rememberSaveable { mutableStateOf(false) }
    var waitingForAccess by rememberSaveable { mutableStateOf(false) }
    var problem by rememberSaveable { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }

    fun save(id: String, label: String) {
        if (saving) return
        saving = true
        scope.launch {
            val saved = if (onPicked != null) vodDownloads(context).checkFolder(id)
                else vodDownloads(context).chooseFolder(profile, id, label)
            saving = false
            if (saved && onPicked != null) onPicked(VodDownloadFolder(id, label))
            else if (saved) onChosen() else {
                browse = false
                problem = context.getString(R.string.iptv_od_folder_write_failed)
            }
        }
    }

    val tree = rememberLauncherForActivityResult(remember {
        object : ActivityResultContracts.OpenDocumentTree() {
            override fun createIntent(context: Context, input: Uri?): Intent =
                super.createIntent(context, input).putExtra(Intent.EXTRA_LOCAL_ONLY, true)
        }
    }) { uri ->
        if (uri != null) {
            try {
                val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                context.contentResolver.takePersistableUriPermission(uri, flags)
                val label = DocumentsContract.getTreeDocumentId(uri).substringAfter(':').ifBlank { context.getString(R.string.iptv_od_selected_folder) }
                save(uri.toString(), label)
            } catch (_: RuntimeException) {
                problem = context.getString(R.string.iptv_od_no_access)
            }
        }
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val listener = LifecycleEventObserver { _, event ->
            if (waitingForAccess && event == Lifecycle.Event.ON_RESUME) {
                waitingForAccess = false
                if (DriveFolders.hasAccess(context)) browse = true
                else problem = context.getString(R.string.iptv_od_allow_files)
            }
        }
        lifecycle.addObserver(listener)
        onDispose { lifecycle.removeObserver(listener) }
    }

    // The app's own folder on this device and each drive (the places recordings offer): no
    // permission and no picker, so downloads can always be given somewhere to go.
    val appChoices by produceState(emptyList<RecordingStorage.Choice>()) {
        value = withContext(Dispatchers.IO) {
            RecordingStorage.choices(context).filter { !it.isFolder && !it.isNetwork }
        }
    }

    val network by produceState<VodDownloadFolder?>(null) {
        value = withContext(Dispatchers.IO) { VodNetworkStorage.choice(context) }
    }

    if (browse) {
        DriveFolderDialog(locale = Locale.getDefault(), forDownloads = true, onDismiss = { browse = false }, onChosen = { id ->
            val folder = DriveFolders.parse(id)
            if (folder != null) {
                // Moving: name the drive as it's shown (not its id), as the Move To list does.
                val drive = if (onPicked != null) DriveFolders.drives(context).firstOrNull { it.id == folder.drive } else null
                val name = drive?.let { if (it.primary) context.getString(R.string.iptv_od_move_this_device) else it.label }
                save(id, if (name != null) (if (folder.path.isEmpty()) name else "$name › ${folder.path}") else folder.drive + "/" + folder.path)
            }
        })
    } else {
        com.nuvio.tv.livetv.ui.ModernGuideTheme { NuvioDialog(onDismiss = onDismiss, title = stringResource(title ?: if (onPicked != null) R.string.iptv_od_move_title else R.string.iptv_od_dl_folder),
            subtitle = problem ?: stringResource(hint ?: if (title != null) R.string.nutube_dl_save_videos_hint else R.string.iptv_od_dl_folder_hint)) {
            SettingsActionRow(stringResource(R.string.iptv_od_choose_folder), subtitle = null, enabled = !saving, onClick = {
                try {
                    tree.launch(null)
                } catch (_: ActivityNotFoundException) {
                    problem = context.getString(if (DriveFolders.supported()) R.string.iptv_od_use_browse else R.string.iptv_od_no_picker)
                }
            })
            if (DriveFolders.supported()) {
                SettingsActionRow(stringResource(R.string.iptv_od_browse_drives), subtitle = stringResource(R.string.iptv_od_browse_drives_hint), enabled = !saving, onClick = {
                    if (DriveFolders.hasAccess(context)) browse = true
                    else if (DriveFolders.openAccessSettings(context)) waitingForAccess = true
                    else problem = context.getString(R.string.iptv_od_no_file_settings)
                })
            }
            network?.let { choice ->
                SettingsActionRow(
                    title = choice.label,
                    subtitle = stringResource(R.string.iptv_od_network_folder_hint),
                    enabled = !saving,
                    onClick = { save(choice.id, choice.label) },
                )
            }
            appChoices.forEach { choice ->
                SettingsActionRow(
                    title = stringResource(
                        R.string.iptv_drive_folder_drive_row, choice.label,
                        RecordingStorage.sizeLabel(context, choice.freeBytes)
                    ),
                    subtitle = stringResource(R.string.iptv_place_app_folder_note),
                    enabled = !saving,
                    onClick = { save(VodDownloadFiles.appId(choice), choice.label) }
                )
            }
        } }
    }
}
