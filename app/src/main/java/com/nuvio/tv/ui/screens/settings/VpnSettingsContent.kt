@file:OptIn(androidx.tv.material3.ExperimentalTvMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.nuvio.tv.ui.screens.settings

import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.layout.Box
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Tune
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.nuvio.tv.R
import com.nuvio.tv.core.vpn.TrailerVpnRoute
import com.nuvio.tv.livetv.data.AroundVpn
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.screens.account.InputField
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.vpn.android.DocumentPicker
import com.nuvio.vpn.android.VpnSettingsController
import kotlinx.coroutines.delay
import com.nuvio.vpn.android.R as VpnR
import com.nuvio.tv.ui.util.tryRequestFocus

private sealed interface VpnDialog {
    data object ConnectionDetails : VpnDialog
    data object Mode : VpnDialog
    data object Apply : VpnDialog
    data object NoPicker : VpnDialog
    data class ProfileMenu(val id: String) : VpnDialog
    data class Remove(val id: String) : VpnDialog
    data class Credentials(val id: String) : VpnDialog
}

private tailrec fun Context.vpnActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.vpnActivity()
    else -> null
}

/** VPN profiles and automatic protection, shown inside Settings like every other section. */
@Composable
fun VpnSettingsContent(initialFocusRequester: FocusRequester? = null) {
    val context = LocalContext.current
    var state by remember { mutableStateOf<VpnSettingsController.State?>(null) }
    val controller = remember { VpnSettingsController(context) { state = it } }
    // Read once up front so the connection card is there from the first frame and nothing below it shifts.
    var connection by remember { mutableStateOf<VpnSettingsController.Connection?>(runCatching { controller.connection() }.getOrNull()) }
    var dialog by remember { mutableStateOf<VpnDialog?>(null) }
    var pickingOpenVpn by remember { mutableStateOf(false) }
    var trailersOutside by remember { mutableStateOf(TrailerVpnRoute.chosen()) }
    var aroundWhenItFails by remember { mutableStateOf(AroundVpn.whenItFails()) }
    // The top row (the connection card) takes the focus when the pane opens, and is where focus lands
    // if the row a dialog came from is gone.
    val ownTopRequester = remember { FocusRequester() }
    val topRequester = initialFocusRequester.unlessHeadings() ?: ownTopRequester
    val modeRequester = remember { FocusRequester() }
    val applyRequester = remember { FocusRequester() }
    val wireGuardRequester = remember { FocusRequester() }
    val openVpnRequester = remember { FocusRequester() }
    val pickerVisit = remember { PickerVisit() }
    val profileRequesters = remember { mutableMapOf<String, FocusRequester>() }
    // The row that opened the dialog now showing; focus goes back to it when the dialog closes.
    var returnFocus by remember { mutableStateOf<FocusRequester?>(null) }
    // Android's picker first, then any file manager; never the TV's "no app" placeholder.
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val neverOpened = pickerVisit.end(SystemClock.elapsedRealtime())
        val uri = result.data?.data
        val picked = uri.takeIf { result.resultCode == Activity.RESULT_OK }
        if (picked != null) controller.importProfile(picked, pickingOpenVpn)
        // Closed at once with nothing: no file list was ever on screen, so say why.
        else if (neverOpened) {
            returnFocus = if (pickingOpenVpn) openVpnRequester else wireGuardRequester
            dialog = VpnDialog.NoPicker
        }
    }
    // A file opened with the app from a file manager ("Open with") lands here to be imported.
    val opened by VpnOpenedFile.pending.collectAsState()
    LaunchedEffect(opened, state?.loaded, state?.busy) {
        val request = opened ?: return@LaunchedEffect
        val ready = state ?: return@LaunchedEffect
        if (!ready.loaded || ready.busy) return@LaunchedEffect
        VpnOpenedFile.pending.value = null
        pickingOpenVpn = request.openVpn
        controller.importProfile(request.uri, request.openVpn)
    }

    DisposableEffect(controller) {
        controller.refresh()
        onDispose { controller.close() }
    }
    // Saved profiles are private: keep this page out of screenshots and recent-app previews.
    DisposableEffect(context) {
        val window = context.vpnActivity()?.window
        val added = window != null && (window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE) == 0
        if (added) window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { if (added) window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
    LaunchedEffect(controller) {
        while (true) {
            connection = controller.connection()
            delay(500)
        }
    }
    LaunchedEffect(dialog) {
        if (dialog == null) {
            val target = returnFocus ?: return@LaunchedEffect
            returnFocus = null
            // Give the dialog a moment to leave, then go back to the row it came from.
            delay(60)
            if (!target.tryRequestFocus()) runCatching { topRequester.requestFocus() }
        }
    }
    val askCredentialsFor = state?.askCredentialsFor
    LaunchedEffect(askCredentialsFor) {
        if (askCredentialsFor != null) dialog = VpnDialog.Credentials(askCredentialsFor)
    }

    fun choose(openVpn: Boolean) {
        if (state?.busy == true) return
        pickingOpenVpn = openVpn
        returnFocus = if (openVpn) openVpnRequester else wireGuardRequester
        val intent = DocumentPicker.intent(context)
        if (intent == null) {
            dialog = VpnDialog.NoPicker
            return
        }
        // Two quick OKs would otherwise open the picker twice, one on top of the other.
        if (!pickerVisit.start(SystemClock.elapsedRealtime())) return
        try {
            picker.launch(intent)
        } catch (_: ActivityNotFoundException) {
            pickerVisit.end(SystemClock.elapsedRealtime())
            dialog = VpnDialog.NoPicker
        } catch (_: SecurityException) {
            pickerVisit.end(SystemClock.elapsedRealtime())
            dialog = VpnDialog.NoPicker
        }
    }

    val current = state
    val busy = current?.busy == true
    val mode = current?.mode ?: VpnSettingsController.MODE_OFF

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)
    ) {
        SettingsDetailHeader(
            title = stringResource(VpnR.string.vpn_profiles_title),
            subtitle = if (busy) stringResource(R.string.iptv_backup_saving) else stringResource(VpnR.string.vpn_profiles_description)
        )
        LazyColumn(
            state = rememberSettingsSearchListState(),
            modifier = Modifier.fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(bottom = 56.dp),
            verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)
        ) {
            connection?.let { live ->
                item(key = "status") {
                    SettingsGroupCard {
                        SettingsActionRow(
                            title = live.title,
                            subtitle = live.summary(),
                            leadingIcon = Icons.Default.Shield,
                            // Details are read-only; protection is changed only through
                            // the explicit Automatic protection setting.
                            onClick = {
                                returnFocus = topRequester
                                dialog = VpnDialog.ConnectionDetails
                            },
                            modifier = Modifier.focusRequester(topRequester)
                        )
                    }
                }
            }
            item(key = "choices") { SettingChoices { ChoicePageLine(listOf("live/vpn_profiles_v1")) } }

            item(key = "import") {
                SettingsGroupCard(title = stringResource(VpnR.string.vpn_import_title)) {
                    SettingsActionRow(
                        title = stringResource(VpnR.string.vpn_wireguard_title),
                        subtitle = stringResource(VpnR.string.vpn_wireguard_detail),
                        leadingIcon = Icons.Default.Add,
                        onClick = { choose(openVpn = false) },
                        modifier = Modifier.focusRequester(wireGuardRequester)
                    )
                    SettingsActionRow(
                        title = stringResource(VpnR.string.vpn_openvpn_title),
                        subtitle = stringResource(VpnR.string.vpn_openvpn_detail),
                        leadingIcon = Icons.Default.Add,
                        onClick = { choose(openVpn = true) },
                        modifier = Modifier.focusRequester(openVpnRequester)
                    )
                    // Import results and errors show right under the buttons that caused them.
                    val notice = current?.notice
                    if (notice != null) {
                        // The headings push this card down, so scroll the result into view.
                        val noticeView = remember { BringIntoViewRequester() }
                        LaunchedEffect(notice) {
                            delay(150)
                            noticeView.bringIntoView()
                        }
                        Box(Modifier.bringIntoViewRequester(noticeView)) {
                            SettingsNote(
                                text = notice,
                                tone = if (current?.noticeIsError == true) SettingsNoteTone.Danger else SettingsNoteTone.Info
                            )
                        }
                    }
                    SettingsNote(text = stringResource(VpnR.string.vpn_connection_limits))
                }
            }
            item(key = "protection") {
                SettingsGroupCard(title = stringResource(VpnR.string.vpn_scope_title)) {
                    SettingsActionRow(
                        title = stringResource(VpnR.string.vpn_scope_title),
                        subtitle = stringResource(modeDetail(mode)),
                        value = stringResource(modeTitle(mode)),
                        leadingIcon = Icons.Default.Tune,
                        onClick = { if (!busy) { returnFocus = modeRequester; dialog = VpnDialog.Mode } },
                        modifier = Modifier.focusRequester(modeRequester)
                    )
                    SettingsActionRow(
                        title = stringResource(VpnR.string.vpn_apply_title),
                        subtitle = stringResource(
                            if (current?.shared != false) VpnR.string.vpn_apply_all_detail else VpnR.string.vpn_apply_one_detail
                        ),
                        value = stringResource(
                            if (current?.shared != false) VpnR.string.vpn_apply_all else VpnR.string.vpn_apply_one
                        ),
                        onClick = { if (!busy) { returnFocus = applyRequester; dialog = VpnDialog.Apply } },
                        modifier = Modifier.focusRequester(applyRequester)
                    )
                    SettingsToggleRow(
                        title = stringResource(VpnR.string.vpn_allow_lan),
                        subtitle = stringResource(VpnR.string.vpn_allow_lan_detail),
                        checked = current?.allowLan == true,
                        onToggle = { if (!busy) controller.setAllowLan(current?.allowLan != true) },
                        enabled = current?.loaded == true
                    )
                    SettingsActionRow(
                        title = stringResource(R.string.iptv_vpn_around),
                        subtitle = stringResource(R.string.iptv_vpn_around_detail),
                        value = stringResource(
                            if (aroundWhenItFails) R.string.iptv_vpn_around_fails else R.string.iptv_vpn_around_off
                        ),
                        onClick = {
                            if (current?.loaded == true) {
                                AroundVpn.setWhenItFails(!aroundWhenItFails)
                                aroundWhenItFails = AroundVpn.whenItFails()
                            }
                        }
                    )
                    SettingsToggleRow(
                        title = stringResource(R.string.iptv_vpn_trailers_outside),
                        subtitle = stringResource(R.string.iptv_vpn_trailers_outside_detail),
                        checked = trailersOutside,
                        onToggle = {
                            TrailerVpnRoute.setOutsideVpn(!trailersOutside)
                            trailersOutside = TrailerVpnRoute.chosen()
                        },
                        enabled = current?.loaded == true
                    )
                }
            }
            item(key = "profiles") {
                SettingsGroupCard(title = stringResource(VpnR.string.vpn_saved_profiles_title)) {
                    val profiles = current?.profiles.orEmpty()
                    // The result of what was just done here (login saved, profile chosen or removed) shows where it happened.
                    current?.notice?.let { savedNotice ->
                        SettingsNote(
                            text = savedNotice,
                            tone = if (current.noticeIsError) SettingsNoteTone.Danger else SettingsNoteTone.Info
                        )
                    }
                    if (current?.loaded == true && profiles.isEmpty()) {
                        SettingsNote(
                            text = stringResource(VpnR.string.vpn_profiles_empty) + " " +
                                stringResource(VpnR.string.vpn_profiles_empty_detail)
                        )
                    }
                    profiles.forEach { profile ->
                        SettingsActionRow(
                            title = profile.name,
                            subtitle = if (profile.readable) {
                                val kind = stringResource(VpnR.string.vpn_profiles_pending, profile.kind)
                                val login = when (profile.login) {
                                    VpnSettingsController.LOGIN_SAVED -> stringResource(R.string.iptv_vpn_login_saved)
                                    VpnSettingsController.LOGIN_REQUIRED -> stringResource(R.string.iptv_vpn_login_needed)
                                    else -> ""
                                }
                                if (profile.selected) kind + " · " + stringResource(VpnR.string.vpn_profiles_selected) + login else kind + login
                            } else {
                                null
                            },
                            leadingIcon = if (profile.selected) Icons.Default.Check else null,
                            onClick = {
                                if (!busy) {
                                    returnFocus = profileRequesters.getOrPut(profile.id) { FocusRequester() }
                                    dialog = VpnDialog.ProfileMenu(profile.id)
                                }
                            },
                            modifier = Modifier.focusRequester(profileRequesters.getOrPut(profile.id) { FocusRequester() })
                        )
                    }
                    SettingsNote(text = stringResource(VpnR.string.vpn_profiles_storage_notice))
                }
            }
        }
    }

    when (val open = dialog) {
        null -> Unit
        VpnDialog.ConnectionDetails -> {
            val live = connection
            if (live != null) NuvioDialog(
                onDismiss = { dialog = null },
                title = live.title,
                subtitle = live.details(),
                width = 600.dp
            ) {
                SettingsDialogActionRow {
                    SettingsDialogActionButton(
                        text = stringResource(R.string.action_close),
                        onClick = { dialog = null },
                        primary = true
                    )
                }
            }
        }
        VpnDialog.NoPicker -> {
            NuvioDialog(
                onDismiss = { dialog = null },
                title = stringResource(VpnR.string.vpn_import_title),
                width = 560.dp
            ) {
                SettingsNote(text = stringResource(VpnR.string.vpn_profiles_no_picker), tone = SettingsNoteTone.Danger)
                SettingsNote(text = stringResource(VpnR.string.vpn_profiles_open_with_hint))
                SettingsDialogActionRow {
                    SettingsDialogActionButton(
                        text = stringResource(R.string.action_close),
                        onClick = { dialog = null },
                        primary = true
                    )
                }
            }
        }
        VpnDialog.Mode -> {
            val modes = listOf(
                VpnSettingsController.MODE_OFF,
                VpnSettingsController.MODE_HTTP,
                VpnSettingsController.MODE_HTTP_HTTPS,
                VpnSettingsController.MODE_APP
            )
            SettingsSingleChoiceDialog(
                title = stringResource(VpnR.string.vpn_scope_title),
                options = modes.map { SettingsPickerOption(it, stringResource(modeTitle(it)), stringResource(modeDetail(it))) },
                selectedValue = mode,
                onOptionSelected = { picked ->
                    dialog = null
                    // Selecting Full app again also retries an earlier declined permission request.
                    if (picked != mode || picked == VpnSettingsController.MODE_APP) controller.setMode(picked)
                },
                onDismiss = { dialog = null },
                width = 560.dp
            )
        }
        VpnDialog.Apply -> {
            val shared = current?.shared != false
            SettingsSingleChoiceDialog(
                title = stringResource(VpnR.string.vpn_apply_title),
                options = listOf(
                    SettingsPickerOption(true, stringResource(VpnR.string.vpn_apply_all), stringResource(VpnR.string.vpn_apply_all_detail)),
                    SettingsPickerOption(false, stringResource(VpnR.string.vpn_apply_one), stringResource(VpnR.string.vpn_apply_one_detail))
                ),
                selectedValue = shared,
                onOptionSelected = { picked ->
                    dialog = null
                    if (picked != shared) controller.setShared(picked)
                },
                onDismiss = { dialog = null },
                width = 560.dp
            )
        }
        is VpnDialog.ProfileMenu -> {
            val profile = current?.profiles?.firstOrNull { it.id == open.id }
            if (profile == null) {
                dialog = null
            } else {
                val useLabel = stringResource(VpnR.string.vpn_profiles_select)
                val clearLabel = stringResource(VpnR.string.vpn_profiles_clear_selection)
                val credentialsLabel = stringResource(VpnR.string.vpn_service_credentials)
                val removeLabel = stringResource(VpnR.string.vpn_profiles_remove)
                val options = mutableListOf<SettingsPickerOption<String>>()
                if (profile.readable) {
                    options.add(
                        if (profile.selected) SettingsPickerOption("clear", clearLabel)
                        else SettingsPickerOption("select", useLabel)
                    )
                    if (profile.login != VpnSettingsController.LOGIN_NONE) {
                        options.add(SettingsPickerOption("credentials", credentialsLabel))
                    }
                }
                options.add(SettingsPickerOption("remove", removeLabel))
                SettingsSingleChoiceDialog(
                    title = profile.name,
                    options = options,
                    selectedValue = "",
                    onOptionSelected = { action ->
                        dialog = null
                        when (action) {
                            "select" -> controller.selectProfile(profile.id)
                            "clear" -> controller.selectProfile(null)
                            "credentials" -> dialog = VpnDialog.Credentials(profile.id)
                            "remove" -> dialog = VpnDialog.Remove(profile.id)
                        }
                    },
                    onDismiss = { dialog = null }
                )
            }
        }
        is VpnDialog.Remove -> {
            val profile = current?.profiles?.firstOrNull { it.id == open.id }
            NuvioDialog(
                onDismiss = { dialog = null },
                title = stringResource(VpnR.string.vpn_profiles_remove_question),
                subtitle = profile?.name,
                width = 520.dp
            ) {
                SettingsDialogActionRow {
                    SettingsDialogActionButton(
                        text = stringResource(R.string.action_cancel),
                        onClick = { dialog = null }
                    )
                    SettingsDialogActionButton(
                        text = stringResource(VpnR.string.vpn_profiles_remove),
                        onClick = {
                            dialog = null
                            controller.remove(open.id)
                        },
                        primary = true
                    )
                }
            }
        }
        is VpnDialog.Credentials -> {
            var username by remember(open.id) { mutableStateOf("") }
            var password by remember(open.id) { mutableStateOf("") }
            val save = {
                val user = username
                val secret = password
                username = ""
                password = ""
                dialog = null
                controller.saveCredentials(open.id, user, secret)
            }
            NuvioDialog(
                onDismiss = { dialog = null },
                title = stringResource(VpnR.string.vpn_service_credentials),
                width = 640.dp
            ) {
                InputField(
                    value = username,
                    onValueChange = { username = it },
                    placeholder = stringResource(VpnR.string.vpn_service_username),
                    imeAction = ImeAction.Next,
                    modifier = Modifier.fillMaxWidth()
                )
                InputField(
                    value = password,
                    onValueChange = { password = it },
                    placeholder = stringResource(VpnR.string.vpn_service_password),
                    keyboardType = KeyboardType.Password,
                    isPassword = true,
                    imeAction = ImeAction.Done,
                    onImeAction = save,
                    modifier = Modifier.fillMaxWidth()
                )
                SettingsDialogActionRow {
                    SettingsDialogActionButton(
                        text = stringResource(R.string.action_cancel),
                        onClick = { dialog = null }
                    )
                    SettingsDialogActionButton(
                        text = stringResource(VpnR.string.vpn_save_credentials),
                        onClick = save,
                        primary = true
                    )
                }
            }
        }
    }
}

private fun modeTitle(mode: Int): Int = when (mode) {
    VpnSettingsController.MODE_HTTP -> VpnR.string.vpn_scope_http
    VpnSettingsController.MODE_HTTP_HTTPS -> VpnR.string.vpn_scope_http_https
    VpnSettingsController.MODE_APP -> VpnR.string.vpn_scope_app
    else -> VpnR.string.vpn_scope_off
}

private fun modeDetail(mode: Int): Int = when (mode) {
    VpnSettingsController.MODE_HTTP -> VpnR.string.vpn_scope_http_detail
    VpnSettingsController.MODE_HTTP_HTTPS -> VpnR.string.vpn_scope_http_https_detail
    VpnSettingsController.MODE_APP -> VpnR.string.vpn_scope_app_detail
    else -> VpnR.string.vpn_scope_off_detail
}

/** One trip to the file picker: only one at a time, and one that's over at once never showed a list. */
internal class PickerVisit {
    private var startedAt: Long? = null

    /** False while a picker is already open. */
    fun start(now: Long): Boolean {
        if (startedAt != null) return false
        startedAt = now
        return true
    }

    /** True when the picker closed so soon that it is taken to have never shown a file list. */
    fun end(now: Long): Boolean {
        val started = startedAt ?: return false
        startedAt = null
        return now - started < 1_500L
    }
}
