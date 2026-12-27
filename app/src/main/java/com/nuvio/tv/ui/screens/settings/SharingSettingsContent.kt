@file:OptIn(androidx.tv.material3.ExperimentalTvMaterial3Api::class)
package com.nuvio.tv.ui.screens.settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Tune
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.tv.R
import com.nuvio.tv.livetv.sync.SyncPart
import com.nuvio.tv.livetv.ui.LiveTvSettingsViewModel
import com.nuvio.tv.settings.sharing.*
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.theme.NuvioTheme
import java.text.DateFormat
import java.util.Date

/** Sections of Settings › Profiles & Sync; the names are also the search catalogue's section keys. */
internal object SharingSections {
    const val PROFILES = "profiles"
    const val SYNC = "sync"
    const val BACKUPS = "backups"
}

private enum class SharingView { MAIN, COPY, REVIEW, OTHERS }

/** Asks before something that can't simply be undone, PIN for logins, and the backup pickers. */
private sealed interface SyncDialog {
    data class Confirm(val title: String, val message: String, val label: String, val action: () -> Unit) : SyncDialog
    data class LoginPin(val then: () -> Unit) : SyncDialog
    data class ParentalPin(val then: () -> Unit) : SyncDialog
    data object DriveRestore : SyncDialog
    data object BackupPhone : SyncDialog
    data object BackupsOnTv : SyncDialog
    data class RestoreBackup(val backup: com.nuvio.tv.livetv.sync.LiveTvBackupFile.Backup) : SyncDialog
}

/**
 * Settings › Profiles & Sync: everything about profiles, sync to other devices and backups in one
 * place. Sections open in place like Nuvio's other settings pages, and the remote's Back leaves the
 * page (only the copy steps use Back to go back a step). One setting's choices open in a pop-up.
 */
@Composable
internal fun SharingSettingsContent(
    onBack: () -> Unit,
    onManageProfiles: () -> Unit = {},
    initialFocusRequester: FocusRequester? = null,
    allowDetailAutofocus: Boolean = true,
    vm: SharingViewModel = hiltViewModel(),
    live: LiveTvSettingsViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val rules by vm.rules.collectAsState(); val profiles by vm.profileList.collectAsState()
    val active by vm.profileManager.activeProfileId.collectAsState(); val busy by vm.busy.collectAsState(); val message by vm.message.collectAsState()
    val cloud by live.cloudSync.state.collectAsStateWithLifecycle(); val parts by live.cloudSync.enabledParts.collectAsStateWithLifecycle()
    val drive by live.driveSync.state.collectAsStateWithLifecycle()
    val liveSettings by live.settings.collectAsStateWithLifecycle()
    val primary = active == 1
    val jump = LocalSettingsSearchJump.current
    /** Under a heading of "Live TV & extras" its one part shows, already open. */
    val only = LocalExtrasSections.current
    val headingFocus = LocalExtrasHeadings.current

    var view by remember { mutableStateOf(SharingView.MAIN) }
    var open by remember(jump) { mutableStateOf(setOfNotNull(jump?.destination?.section)) }
    var otherCategory by remember { mutableIntStateOf(0) }
    var copyCategories by remember { mutableStateOf(setOf<SharingCategory>()) }
    var field by remember { mutableStateOf<SharingField?>(null) }
    var group by remember { mutableStateOf<SharingCategory?>(null) }
    var source by remember { mutableIntStateOf(active) }
    var targets by remember { mutableStateOf(setOf<Int>()) }; var selected by remember { mutableStateOf(setOf<String>()) }
    var preview by remember { mutableStateOf<SharingCopyPreview?>(null) }; var picker by remember { mutableStateOf<String?>(null) }
    var dialog by remember { mutableStateOf<SyncDialog?>(null) }
    var backupMessage by remember { mutableStateOf<String?>(null) }
    var pinWrong by remember { mutableStateOf(false) }

    val copyRow = remember { FocusRequester() }
    val viewFirst = remember { FocusRequester() }
    val otherRow = remember { FocusRequester() }
    val sectionRows = remember { mutableMapOf<String, FocusRequester>() }
    fun sectionRequester(key: String) = sectionRows.getOrPut(key) { FocusRequester() }

    fun startCopy(target: Int?) {
        source = 1; targets = if (target != null && target != 1) setOf(target) else emptySet()
        selected = emptySet(); copyCategories = emptySet(); preview = null; view = SharingView.COPY
    }
    val launch by SharingLaunch.pending.collectAsState()
    LaunchedEffect(launch) {
        val mode = launch ?: return@LaunchedEffect
        SharingLaunch.pending.value = null
        field = null; preview = null
        if (mode == SharingLaunch.Mode.COPY && primary) {
            open = open + SharingSections.PROFILES
            startCopy(SharingLaunch.copyTarget)
        } else {
            view = SharingView.MAIN
            open = open + SharingSections.SYNC
        }
        SharingLaunch.copyTarget = null
    }
    // Moving between the page and the copy steps puts the highlight on the new view's first row
    // (or back on Copy settings).
    var lastView by remember { mutableStateOf(view) }
    LaunchedEffect(view) {
        if (view == lastView) return@LaunchedEffect
        val back = view == SharingView.MAIN
        val from = lastView
        lastView = view
        withFrameNanos {}; withFrameNanos {}
        val returnTo = if (from == SharingView.OTHERS) otherRow else copyRow
        runCatching { (if (back) returnTo else viewFirst).requestFocus() }
    }
    BackHandler(enabled = view != SharingView.MAIN && !busy) {
        view = if (view == SharingView.REVIEW) SharingView.COPY else SharingView.MAIN
        if (view == SharingView.COPY) preview = null
    }

    fun label(f: SharingField) = context.getString(SharingStrings.label(f))
    fun section(f: SharingField) = context.getString(SharingStrings.section(SharingOrder.section(f)))
    // A–Z by heading, then by name, in the language the app is shown in.
    fun ordered(fields: List<SharingField>): List<SharingField> {
        val collator = java.text.Collator.getInstance(context.settingsLocale)
        return fields.filter(SharingOrder::shown).map { Triple(it, section(it), label(it)) }
            .sortedWith(compareBy<Triple<SharingField, String, String>, String>(collator) { it.second }.thenBy(collator) { it.third })
            .map { it.first }
    }
    fun categoryTitle(c: SharingCategory) = context.getString(SharingStrings.category(c))
    fun partTitle(p: SyncPart) = syncPartLabels(context, p).first
    fun count(n: Int) = context.resources.getQuantityString(R.plurals.sharing_settings_count, n, n)
    // The same words the settings pages use under each row.
    val onlyProfile = context.getString(R.string.choice_only_profile, profiles.firstOrNull { it.id == active }?.name.orEmpty())
    fun scopeName(scope: SharingScope) = if (scope == SharingScope.THIS_PROFILE) onlyProfile else context.getString(R.string.sharing_all_profiles)
    fun syncName(syncs: Boolean) = context.getString(if (syncs) R.string.choice_all_devices else R.string.choice_only_this_tv)
    fun syncValue(f: SharingField) = syncName(rules.canSync(f, active))
    fun scopeValue(f: SharingField) = scopeName(if (f.profiled) rules.scope(f, active) else SharingScope.ALL_PROFILES)
    fun confirm(title: String, message: String, label: String, action: () -> Unit) { dialog = SyncDialog.Confirm(title, message, label, action) }
    fun withLogins(go: () -> Unit) {
        if (com.nuvio.tv.livetv.parental.ParentalControls.loginsLocked(liveSettings)) { pinWrong = false; dialog = SyncDialog.LoginPin(go) } else go()
    }
    /** A restore can replace the PIN and the locks, so it asks for the PIN each time. */
    fun withPin(go: () -> Unit) {
        if (com.nuvio.tv.livetv.parental.ParentalControls.enabled(liveSettings)) { pinWrong = false; dialog = SyncDialog.ParentalPin(go) } else go()
    }
    fun toggle(key: String) { open = if (key in open) open - key else open + key }
    fun lastSynced(ms: Long) = context.getString(R.string.iptv_settings_last_synced_at, DateFormat.getTimeInstance(DateFormat.SHORT, context.settingsLocale).format(Date(ms)))
    fun mixedOr(values: Set<String>, empty: String) = when (values.size) {
        0 -> empty
        1 -> values.first()
        else -> context.getString(R.string.sharing_value_mixed)
    }
    fun groupScope(fs: List<SharingField>) = mixedOr(fs.filter { it.canCopy }.map { scopeValue(it) }.toSet(), context.getString(R.string.sharing_all_profiles))
    fun groupSyncs(fs: List<SharingField>) = fs.filter { !it.ownerManaged && it.deviceOnly == null }.map { rules.canSync(it, active) }.toSet()
    fun groupValue(fs: List<SharingField>): String {
        val syncs = groupSyncs(fs)
        val sync = mixedOr(syncs.map(::syncName).toSet(), context.getString(R.string.sharing_device_only))
        return context.getString(R.string.sharing_value_pair, groupScope(fs), sync)
    }
    val syncStatus = when {
        cloud.available -> when {
            !cloud.signedIn -> context.getString(R.string.iptv_settings_sign_in_to_nuvio_to_use_it)
            !cloud.enabled -> context.getString(R.string.playback_afr_off)
            cloud.busy -> context.getString(R.string.iptv_settings_syncing)
            cloud.lastSyncMs > 0 -> lastSynced(cloud.lastSyncMs)
            else -> context.getString(R.string.iptv_settings_on)
        }
        drive.available -> when {
            !drive.connected -> context.getString(R.string.playback_afr_off)
            drive.busy -> context.getString(R.string.iptv_settings_syncing)
            drive.lastSyncMs > 0 -> lastSynced(drive.lastSyncMs)
            else -> context.getString(R.string.iptv_settings_on)
        }
        else -> context.getString(R.string.iptv_settings_not_available_in_this_build)
    }

    val title = when (view) {
        SharingView.MAIN -> stringResource(R.string.settings_sharing_title)
        SharingView.COPY -> stringResource(R.string.sharing_copy_title)
        SharingView.REVIEW -> stringResource(R.string.sharing_review_title)
        SharingView.OTHERS -> stringResource(R.string.sharing_other_title)
    }
    val indent = if (only == null) Modifier.padding(start = NuvioTheme.spacing.lg) else Modifier
    val deeper = Modifier.padding(start = NuvioTheme.spacing.lg * if (only == null) 2 else 1)
    val shown = only ?: open

    // The short list is a page of its own, so the category's title and headings step aside.
    val ownPage = LocalExtrasOwnPage.current
    androidx.compose.runtime.DisposableEffect(ownPage, view) {
        ownPage?.value = view == SharingView.OTHERS
        onDispose { ownPage?.value = false }
    }
    // Rows stay while the list is open, also once their choice is back to the usual one.
    val changed = remember(active, view) { mutableStateOf(emptySet<String>()) }
    val changedNow = remember(rules, active) { changedElsewhere(rules, active) }
    val listed = changed.value + changedNow
    androidx.compose.runtime.SideEffect { if (changed.value != listed) changed.value = listed }
    val otherCategories = SharingOrder.categories.filter { otherSettings(it, listed).isNotEmpty() }

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)) {
        // Under "Live TV & extras" the category names the first view; the copy steps keep their titles.
        androidx.compose.runtime.CompositionLocalProvider(LocalExtrasEmbedded provides (LocalExtrasEmbedded.current && view == SharingView.MAIN)) {
            SettingsDetailHeader(title = title, subtitle = stringResource(
                when (view) {
                    SharingView.MAIN -> R.string.sharing_page_subtitle
                    SharingView.OTHERS -> R.string.sharing_other_summary
                    else -> R.string.sharing_copy_subtitle
                }
            ))
        }
        // The page keeps its place while another view shows.
        val mainList = rememberSettingsSearchListState()
        val otherRows = remember { FocusRequester() }
        val listState = if (view == SharingView.MAIN) mainList else remember(view, otherCategory) { LazyListState() }
        if (view == SharingView.OTHERS) {
            val headings = otherCategories.map { ExtrasPage(SettingsCategory.SHARING, SharingStrings.category(it)) }
            HeadingRow(headings, otherCategory, viewFirst, otherRows) { otherCategory = it }
        }
        LazyColumn(Modifier.weight(1f).focusRequester(otherRows).focusGroup(), state = listState, contentPadding = PaddingValues(bottom = 18.dp), verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xs)) {
            message?.let { m -> item(key = "message") {
                SettingsActionRow(context.getString(SharingMessages.of(m)), context.getString(R.string.sharing_dismiss), onClick = vm::clearMessage)
            } }
            when (view) {
                SharingView.REVIEW -> preview?.let { p ->
                    item(key = "summary") {
                        SettingsActionRow(context.getString(R.string.sharing_copy_direction, p.source.name, p.targets.joinToString { it.name }),
                            count(p.fields.size) + ". " + context.getString(R.string.sharing_copy_review_note), onClick = {}, modifier = Modifier.focusRequester(viewFirst))
                    }
                    items(p.fields, key = { "review_" + it.id }) { f -> SettingsActionRow(label(f), categoryTitle(f.category), onClick = {}, modifier = indent) }
                    item(key = "apply") {
                        SettingsActionRow(context.getString(R.string.sharing_apply_copy), null,
                            onClick = { vm.run(onSuccess = { preview = null; selected = emptySet(); view = SharingView.MAIN }) { apply(p) } }, enabled = !busy)
                    }
                }
                SharingView.COPY -> {
                    item(key = "from") {
                        SettingsActionRow(context.getString(R.string.sharing_copy_from), null, value = profiles.firstOrNull { it.id == source }?.name ?: context.getString(R.string.sharing_main_profile),
                            onClick = { picker = "source" }, enabled = !busy, modifier = Modifier.focusRequester(viewFirst))
                    }
                    item(key = "to") {
                        SettingsActionRow(context.getString(R.string.sharing_copy_to), null, value = profiles.filter { it.id in targets }.joinToString { it.name }.ifEmpty { context.getString(R.string.sharing_choose_profiles) },
                            onClick = { picker = "targets" }, enabled = !busy)
                    }
                    item(key = "copy_label") { SettingsSectionLabel(context.getString(R.string.sharing_copy_choose_label)) }
                    SharingOrder.categories.filter { c -> SharingCatalog.fields.any { it.category == c && it.canCopy && SharingOrder.shown(it) } }.forEach { c ->
                        val isOpen = c in copyCategories
                        val chosen = SharingCatalog.fields.count { it.category == c && it.id in selected }
                        item(key = "copy_cat_" + c.name) {
                            ExpandRow(categoryTitle(c), context.getString(R.string.sharing_selected_count, chosen), isOpen, null,
                                onClick = { copyCategories = if (isOpen) copyCategories - c else copyCategories + c })
                        }
                        if (isOpen) items(ordered(SharingOrder.fields(c).filter { it.canCopy }), key = { "copy_" + it.id }) { f ->
                            SettingsToggleRow(label(f), section(f), f.id in selected, { selected = if (f.id in selected) selected - f.id else selected + f.id }, modifier = indent, enabled = !busy)
                        }
                    }
                    item(key = "review") {
                        SettingsActionRow(context.getString(R.string.sharing_review_title), count(selected.size),
                            onClick = { vm.run(mutates = false, onSuccess = { view = SharingView.REVIEW }) { preview = copier.preview(source, targets, selected.mapNotNull(SharingCatalog.byId::get), SharingPolicy.current) } },
                            enabled = !busy && selected.isNotEmpty() && targets.isNotEmpty())
                    }
                }
                SharingView.OTHERS -> otherCategories.getOrNull(otherCategory)?.let { c ->
                    item(key = "all_" + c.name) {
                        SettingsActionRow(context.getString(R.string.sharing_group_all), null, value = groupValue(otherSettings(c, listed)), onClick = { group = c })
                    }
                    val fields = ordered(otherSettings(c, listed))
                    fields.forEachIndexed { i, f ->
                        if (i == 0 || section(fields[i - 1]) != section(f)) item(key = "sec_" + c.name + "_" + i) { SettingsSectionLabel(section(f)) }
                        item(key = "f_" + f.id) {
                            val value = if (f.deviceOnly != null) context.getString(R.string.sharing_device_only)
                                else context.getString(R.string.sharing_value_pair, scopeValue(f), syncValue(f))
                            SettingsActionRow(label(f), null, value = value, onClick = { field = f })
                        }
                    }
                }
                SharingView.MAIN -> {
                    // Under its own heading the sync part always says where it stands.
                    if (only != null && SharingSections.SYNC in only) item(key = "sync_status") { SettingsNote(syncStatus) }
                    // ------------------------------------------------ Profiles
                    if (only == null) sectionHeader(SharingSections.PROFILES, context.getString(R.string.sharing_section_profiles), context.getString(R.string.sharing_section_profiles_summary),
                        Icons.Default.People, open, initialFocusRequester.takeUnless { headingFocus } ?: sectionRequester(SharingSections.PROFILES), ::toggle)
                    if (SharingSections.PROFILES in shown) {
                        if (primary) item(key = "manage") {
                            SettingsActionRow(context.getString(R.string.profile_manage_button), context.getString(R.string.sharing_manage_profiles_summary), onClick = onManageProfiles, modifier = indent)
                        }
                        item(key = "copy") {
                            SettingsActionRow(context.getString(R.string.sharing_copy_title), context.getString(if (primary) R.string.sharing_copy_row_summary else R.string.sharing_copy_main_only),
                                onClick = { startCopy(null) }, enabled = primary && !busy, modifier = indent.focusRequester(copyRow))
                        }
                    }
                    // ------------------------------------------------ Sync to your other devices
                    if (only == null) sectionHeader(SharingSections.SYNC, context.getString(R.string.sharing_group_sync), syncStatus, Icons.Default.Sync, open, sectionRequester(SharingSections.SYNC), ::toggle)
                    if (SharingSections.SYNC in shown) {
                        if (cloud.available) {
                            when {
                                !cloud.signedIn -> item(key = "cloud_sign_in") { SettingsNote(context.getString(R.string.iptv_settings_sign_in_to_your_nuvio_account_settings_account), indent) }
                                !cloud.enabled -> {
                                    item(key = "cloud_about") { SettingsNote(context.getString(R.string.iptv_settings_your_playlists_including_their_logins_guides_favorites_sports), indent) }
                                    item(key = "cloud_on") {
                                        SettingsActionRow(context.getString(R.string.iptv_settings_turn_on), context.getString(R.string.iptv_settings_save_this_tv_s_setup_and_keep_every), onClick = { live.cloudSync.turnOn() }, modifier = indent)
                                    }
                                }
                                else -> {
                                    item(key = "cloud_account") {
                                        SettingsActionRow(context.getString(R.string.iptv_settings_account_2), context.getString(R.string.iptv_settings_the_nuvio_sign_in_this_setup_follows),
                                            cloud.email ?: context.getString(R.string.iptv_settings_signed_in), onClick = {}, modifier = indent)
                                    }
                                    item(key = "parts_label") { SettingsSectionLabel(context.getString(R.string.iptv_settings_what_to_sync), indent) }
                                    items(SyncPart.values().toList(), key = { "part_" + it.name }) { p ->
                                        val (t, d) = syncPartLabels(context, p)
                                        SettingsToggleRow(t, d, p in parts, { live.cloudSync.setPart(p, p !in parts) }, modifier = indent)
                                    }
                                    item(key = "more_label") { SettingsSectionLabel(context.getString(R.string.sharing_more), indent) }
                                    item(key = "sync_now") {
                                        SettingsActionRow(context.getString(R.string.iptv_settings_sync_now), context.getString(R.string.iptv_settings_changes_also_sync_by_themselves_a_few_seconds), onClick = { live.cloudSync.syncNow() }, modifier = indent)
                                    }
                                    item(key = "restore_prev") {
                                        SettingsActionRow(context.getString(R.string.iptv_settings_restore_earlier_copy), context.getString(R.string.iptv_settings_go_back_to_the_copy_saved_before_the), modifier = indent, onClick = {
                                            withPin { confirm(context.getString(R.string.iptv_settings_restore_the_earlier_copy), context.getString(R.string.iptv_settings_this_tv_s_setup_is_replaced_with_the), context.getString(R.string.iptv_settings_restore)) { live.cloudSync.restorePrevious() } }
                                        })
                                    }
                                }
                            }
                            if (cloud.signedIn && drive.available) item(key = "import_drive") {
                                SettingsActionRow(context.getString(R.string.iptv_settings_import_from_google_drive_2), context.getString(R.string.iptv_settings_bring_your_google_drive_backup_over_to_this), modifier = indent, onClick = {
                                    confirm(context.getString(R.string.iptv_settings_import_from_google_drive),
                                        context.getString(if (drive.connected) R.string.iptv_settings_your_google_drive_backup_is_combined_with_this else R.string.iptv_settings_you_sign_in_to_google_with_a_code),
                                        context.getString(R.string.iptv_settings_import)) { live.cloudSync.importFromDrive() }
                                })
                            }
                            if (cloud.signedIn && cloud.enabled) {
                                item(key = "cloud_off") {
                                    SettingsActionRow(context.getString(R.string.iptv_settings_turn_off_setup_sync), context.getString(R.string.iptv_settings_stop_syncing_on_this_tv_the_saved_copy), onClick = { live.cloudSync.turnOff() }, modifier = indent)
                                }
                                item(key = "cloud_delete") {
                                    SettingsActionRow(context.getString(R.string.iptv_settings_delete_saved_setup), context.getString(R.string.iptv_settings_remove_the_saved_copy_and_stop_syncing), modifier = indent, onClick = {
                                        confirm(context.getString(R.string.iptv_settings_delete_the_saved_setup), context.getString(R.string.iptv_settings_the_saved_copy_is_deleted_and_this_tv), context.getString(R.string.action_delete)) { live.cloudSync.deleteCloudCopy() }
                                    })
                                }
                            }
                            cloud.message?.let { m -> item(key = "cloud_message") { SettingsNote(m, indent) } }
                            // Still connected to Google Drive from before Setup Sync: say so, with a way to stop.
                            if (drive.connected) {
                                item(key = "drive_account") {
                                    SettingsActionRow(context.getString(R.string.sharing_google_drive), context.getString(R.string.iptv_settings_the_google_account_your_live_tv_setup_is),
                                        drive.email ?: context.getString(R.string.iptv_settings_connected), onClick = {}, modifier = indent)
                                }
                                item(key = "drive_disconnect") { DriveDisconnectRow(indent) { confirm(context.getString(R.string.iptv_settings_disconnect_google_drive), context.getString(R.string.iptv_settings_this_tv_stops_syncing_your_backup_stays_in), context.getString(R.string.iptv_settings_disconnect)) { live.driveSync.disconnect() } } }
                            }
                        } else if (drive.available) {
                            // Builds without Setup Sync keep the Google Drive sync.
                            if (!drive.connected) {
                                item(key = "drive_about") { SettingsNote(context.getString(R.string.iptv_settings_your_playlists_guides_favorites_hidden_channels_and_live), indent) }
                                item(key = "drive_connect") {
                                    SettingsActionRow(context.getString(R.string.iptv_settings_connect_google_drive), context.getString(R.string.iptv_settings_keeps_your_live_tv_setup_the_same_on), onClick = { live.driveSync.beginSignIn() }, modifier = indent)
                                }
                            } else {
                                item(key = "drive_account") {
                                    SettingsActionRow(context.getString(R.string.iptv_settings_account_2), context.getString(R.string.iptv_settings_the_google_account_your_live_tv_setup_is),
                                        drive.email ?: context.getString(R.string.iptv_settings_connected), onClick = {}, modifier = indent)
                                }
                                item(key = "drive_auto") {
                                    SettingsToggleRow(context.getString(R.string.iptv_settings_sync_automatically), context.getString(R.string.iptv_settings_back_up_changes_and_pick_up_changes_made),
                                        drive.autoSync, { live.driveSync.setAutoSync(!drive.autoSync) }, modifier = indent)
                                }
                                item(key = "drive_backup") {
                                    SettingsActionRow(context.getString(R.string.iptv_settings_back_up_now_2), context.getString(R.string.iptv_settings_save_this_tv_s_setup_to_google_drive), modifier = indent, onClick = {
                                        confirm(context.getString(R.string.iptv_settings_back_up_now), context.getString(R.string.iptv_settings_the_copy_in_your_google_drive_is_replaced), context.getString(R.string.iptv_settings_back_up)) { live.driveSync.backUpNow() }
                                    })
                                }
                                item(key = "drive_restore") {
                                    SettingsActionRow(context.getString(R.string.iptv_settings_restore_from_google_drive_2), context.getString(R.string.iptv_settings_replace_this_tv_s_setup_with_the_saved), onClick = { withPin { dialog = SyncDialog.DriveRestore } }, modifier = indent)
                                }
                                item(key = "drive_disconnect") { DriveDisconnectRow(indent) { confirm(context.getString(R.string.iptv_settings_disconnect_google_drive), context.getString(R.string.iptv_settings_this_tv_stops_syncing_your_backup_stays_in), context.getString(R.string.iptv_settings_disconnect)) { live.driveSync.disconnect() } } }
                            }
                            drive.message?.let { m -> item(key = "drive_message") { SettingsNote(m, indent) } }
                        } else {
                            item(key = "sync_unavailable") { SettingsNote(context.getString(R.string.iptv_settings_google_drive_sync_needs_to_be_set_up), indent) }
                        }
                    }
                    if (SharingSections.SYNC in shown) item(key = "other_settings") {
                        SettingsActionRow(context.getString(R.string.sharing_other_title), context.getString(R.string.sharing_other_summary),
                            onClick = { otherCategory = 0; view = SharingView.OTHERS }, modifier = indent.focusRequester(otherRow))
                    }
                    // ------------------------------------------------ Backups
                    if (only == null) sectionHeader(SharingSections.BACKUPS, context.getString(R.string.sharing_section_backups), backupMessage ?: context.getString(R.string.iptv_backup_file_summary),
                        Icons.Default.Backup, open, sectionRequester(SharingSections.BACKUPS), ::toggle)
                    if (SharingSections.BACKUPS in shown) {
                        item(key = "backup_about") { SettingsNote(context.getString(R.string.iptv_backup_file_description), indent) }
                        // The section's header says how it went; under a heading there is none.
                        if (only != null) backupMessage?.let { m -> item(key = "backup_message") { SettingsNote(m, indent) } }
                        item(key = "backup_save") {
                            SettingsActionRow(context.getString(R.string.iptv_backup_save_on_tv), context.getString(R.string.iptv_backup_save_on_tv_description), modifier = indent, onClick = {
                                withLogins {
                                    backupMessage = context.getString(R.string.iptv_backup_saving)
                                    live.saveBackupOnTv { where ->
                                        backupMessage = if (where != null) context.getString(R.string.iptv_backup_saved_to, where) else context.getString(R.string.iptv_backup_save_failed)
                                    }
                                }
                            })
                        }
                        item(key = "backup_restore") {
                            SettingsActionRow(context.getString(R.string.iptv_backup_restore_on_tv), context.getString(R.string.iptv_backup_restore_on_tv_description), onClick = { withPin { dialog = SyncDialog.BackupsOnTv } }, modifier = indent)
                        }
                        item(key = "backup_phone") {
                            SettingsActionRow(context.getString(R.string.iptv_backup_with_phone), context.getString(R.string.iptv_backup_with_phone_description), onClick = { withPin { withLogins { dialog = SyncDialog.BackupPhone } } }, modifier = indent)
                        }
                    }
                }
            }
        }
    }

    // ---------------------------------------------------------------- one setting's choices
    field?.let { f -> SettingChoicesDialog(
        title = label(f), where = categoryTitle(f.category) + " › " + section(f), field = f, active = active, rules = rules, busy = busy,
        followsPart = SharingMessages.partOf(f)?.takeIf { rules.syncChoice(f, active) == null }?.let(::partTitle),
        onScope = { picker = "scope" },
        onSync = { vm.run { setSync(f, !rules.canSync(f, active)) } },
        scopeValue = scopeValue(f),
        onDismiss = { field = null }
    ) }

    group?.let { c ->
        val all = otherSettings(c, listed)
        val syncs = groupSyncs(all)
        GroupChoicesDialog(
            title = context.getString(R.string.sharing_group_all), where = categoryTitle(c), busy = busy,
            scopeValue = groupScope(all), canScope = all.any { it.canCopy }, onScope = { picker = "group_scope" },
            canSync = syncs.isNotEmpty(), syncOn = syncs == setOf(true),
            onSync = { vm.run { setSyncAll(all, syncs != setOf(true)) } },
            onDismiss = { group = null }
        )
    }

    when (picker) {
        "group_scope" -> group?.let { c ->
            val all = otherSettings(c, listed).filter { it.canCopy }
            val current = all.map { rules.scope(it, active) }.toSet().singleOrNull()
            SettingsSingleChoiceDialog<SharingScope?>(context.getString(R.string.sharing_use_for),
                options = SharingScope.entries.filter { it == SharingScope.THIS_PROFILE || primary }
                    .map { SettingsPickerOption<SharingScope?>(it, scopeName(it)) },
                selectedValue = current, onOptionSelected = { value -> picker = null; if (value != null) vm.run { setScopeAll(all, value) } }, onDismiss = { picker = null })
        }
        "scope" -> field?.let { f -> SettingsSingleChoiceDialog(context.getString(R.string.sharing_use_for),
            options = SharingScope.entries.filter { it == SharingScope.THIS_PROFILE || primary || f.id in rules.allProfiles }
                .map { SettingsPickerOption(it, scopeName(it)) },
            selectedValue = rules.scope(f, active), onOptionSelected = { value -> picker = null; vm.run { setScope(f, value) } }, onDismiss = { picker = null }) }
        "source" -> SettingsSingleChoiceDialog(context.getString(R.string.sharing_copy_from), options = profiles.map { SettingsPickerOption(it.id, it.name) }, selectedValue = source,
            onOptionSelected = { source = it; targets = targets - it; picker = null }, onDismiss = { picker = null })
        "targets" -> SettingsMultiChoiceDialog(context.getString(R.string.sharing_copy_to), profiles.filter { it.id != source }.map { SettingsPickerOption(it.id, it.name) }, targets.toList(),
            { targets = it.toSet(); picker = null }, { picker = null })
    }

    // ---------------------------------------------------------------- sync and backup dialogs
    drive.signIn?.let { prompt -> DriveSignInDialog(prompt = prompt, onCancel = { live.driveSync.cancelSignIn() }) }
    val close = { dialog = null }
    when (val d = dialog) {
        null -> Unit
        is SyncDialog.Confirm -> ConfirmDeleteDialog(title = d.title, message = d.message, onDismiss = close, onConfirm = { d.action(); close() }, confirmLabel = d.label)
        is SyncDialog.LoginPin -> com.nuvio.tv.livetv.ui.TextInputDialog(
            title = if (pinWrong) context.getString(R.string.iptv_settings_wrong_pin_try_again) else context.getString(R.string.iptv_settings_enter_pin_for_logins),
            initial = "", hint = "PIN", confirmLabel = context.getString(R.string.iptv_settings_next), numeric = true, secret = true,
            onDismiss = close,
            onConfirm = {
                if (com.nuvio.tv.livetv.parental.ParentalControls.unlockLogins(it, liveSettings)) { pinWrong = false; close(); d.then() }
                else pinWrong = true
            }
        )
        is SyncDialog.ParentalPin -> com.nuvio.tv.livetv.ui.TextInputDialog(
            title = if (pinWrong) context.getString(R.string.iptv_settings_wrong_pin_try_again) else context.getString(R.string.iptv_settings_enter_your_current_pin),
            initial = "", hint = "PIN", confirmLabel = context.getString(R.string.iptv_settings_next), numeric = true, secret = true,
            onDismiss = close,
            onConfirm = {
                if (com.nuvio.tv.livetv.parental.ParentalControls.checkPin(it, liveSettings)) { pinWrong = false; close(); d.then() }
                else pinWrong = true
            }
        )
        SyncDialog.DriveRestore -> {
            var loaded by remember { mutableStateOf(false) }
            var info by remember { mutableStateOf<com.nuvio.tv.livetv.sync.LiveTvDriveSync.BackupInfo?>(null) }
            LaunchedEffect(Unit) { info = runCatching { live.driveSync.backupInfo() }.getOrNull(); loaded = true }
            ConfirmDeleteDialog(title = context.getString(R.string.iptv_settings_restore_from_google_drive), message = restoreMessage(context, loaded, info, live.driveSync.localChangedAt()),
                onDismiss = close, onConfirm = { live.driveSync.restoreNow(); close() }, confirmLabel = context.getString(R.string.iptv_settings_restore))
        }
        SyncDialog.BackupPhone -> BackupPhoneDialog(viewModel = live, onBackup = { b -> dialog = SyncDialog.RestoreBackup(b) }, onDismiss = close)
        SyncDialog.BackupsOnTv -> BackupsOnTvDialog(viewModel = live, onPick = { b -> dialog = SyncDialog.RestoreBackup(b) }, onDismiss = close)
        is SyncDialog.RestoreBackup -> {
            val b = d.backup
            val whenText = if (b.createdAt > 0) DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, context.settingsLocale).format(Date(b.createdAt)) else ""
            ConfirmDeleteDialog(
                title = context.getString(R.string.iptv_backup_restore_confirm_title),
                message = context.getString(R.string.iptv_backup_restore_confirm_message, whenText, b.device.ifBlank { "?" }),
                confirmLabel = context.getString(R.string.iptv_backup_restore_confirm_button),
                onConfirm = {
                    close()
                    backupMessage = context.getString(R.string.iptv_backup_restoring)
                    live.restoreBackup(b) { ok -> backupMessage = context.getString(if (ok) R.string.iptv_backup_restored else R.string.iptv_backup_restore_failed) }
                },
                onDismiss = close
            )
        }
    }
}

/** A section heading that opens in place, like Nuvio's other settings sections. */
private fun LazyListScope.sectionHeader(
    key: String, title: String, summary: String, icon: ImageVector, open: Set<String>, requester: FocusRequester, toggle: (String) -> Unit
) = item(key = "section_$key") {
    ExpandRow(title, summary, key in open, null, icon = icon, requester = requester, onClick = { toggle(key) })
}

@Composable
private fun ExpandRow(
    title: String, summary: String?, isOpen: Boolean, modifier: Modifier?, icon: ImageVector? = null, requester: FocusRequester? = null, onClick: () -> Unit
) {
    var m = modifier ?: Modifier
    if (requester != null) m = m.focusRequester(requester)
    SettingsActionRow(
        title = title, subtitle = summary,
        onClick = onClick, leadingIcon = icon,
        trailingIcon = if (isOpen) Icons.Default.ExpandMore else Icons.AutoMirrored.Filled.KeyboardArrowRight,
        modifier = m
    )
}

@Composable
private fun DriveDisconnectRow(modifier: Modifier, onClick: () -> Unit) {
    val context = LocalContext.current
    SettingsActionRow(context.getString(R.string.sharing_drive_disconnect), context.getString(R.string.iptv_settings_stop_syncing_on_this_tv_your_backup_stays), onClick = onClick, modifier = modifier)
}

/** "All settings in this group": the same two choices as one setting, applied to the whole group. */
@Composable
private fun GroupChoicesDialog(
    title: String, where: String, busy: Boolean, scopeValue: String, canScope: Boolean, onScope: () -> Unit,
    canSync: Boolean, syncOn: Boolean, onSync: () -> Unit, onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(80); runCatching { first.requestFocus() } }
    NuvioDialog(onDismiss = onDismiss, title = title, subtitle = where, width = 600.dp) {
        SettingsActionRow(context.getString(R.string.sharing_use_for),
            context.getString(if (canScope) R.string.sharing_use_for_note else R.string.sharing_use_for_device_wide),
            value = scopeValue, onClick = { if (!busy) onScope() }, enabled = canScope, modifier = Modifier.focusRequester(first))
        // Rows stay on while saving: one that goes grey hands the highlight to Close.
        if (canSync) SettingsToggleRow(context.getString(R.string.sharing_sync_devices), context.getString(R.string.sharing_sync_note), syncOn, { if (!busy) onSync() })
        SettingsNote(context.getString(R.string.sharing_group_all_note), Modifier)
        SettingsDialogActionRow {
            SettingsDialogActionButton(text = context.getString(R.string.action_close), onClick = onDismiss, primary = true)
        }
    }
}

/** One setting's choices: which profiles use it and whether it goes to your other devices. */
@Composable
private fun SettingChoicesDialog(
    title: String, where: String, field: SharingField, active: Int, rules: SharingRules, busy: Boolean, followsPart: String?,
    scopeValue: String, onScope: () -> Unit, onSync: () -> Unit, onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(80); runCatching { first.requestFocus() } }
    NuvioDialog(onDismiss = onDismiss, title = title, subtitle = where, width = 600.dp) {
        when {
            field.ownerManaged -> {
                SettingsActionRow(context.getString(R.string.sharing_managed_separately), field.deviceOnly?.let { SharingStrings.device(it) }?.let { context.getString(it) }, onClick = onDismiss, modifier = Modifier.focusRequester(first))
            }
            else -> {
                SettingsActionRow(context.getString(R.string.sharing_use_for),
                    context.getString(if (!field.profiled) R.string.sharing_use_for_device_wide else R.string.sharing_use_for_note),
                    value = scopeValue, onClick = { if (!busy) onScope() }, enabled = field.profiled, modifier = Modifier.focusRequester(first))
                if (field.deviceOnly != null) {
                    SettingsActionRow(context.getString(R.string.sharing_kept_on_device), SharingStrings.device(field.deviceOnly!!)?.let { context.getString(it) }, onClick = {}, enabled = false)
                } else {
                    val note = when {
                        followsPart != null -> context.getString(R.string.sharing_sync_follows_part, followsPart)
                        field.performance -> context.getString(R.string.sharing_sync_performance_note)
                        else -> context.getString(R.string.sharing_sync_note)
                    }
                    SettingsToggleRow(context.getString(R.string.sharing_sync_devices), note, rules.canSync(field, active), { if (!busy) onSync() })
                }
            }
        }
        SettingsDialogActionRow {
            SettingsDialogActionButton(text = context.getString(R.string.action_close), onClick = onDismiss, primary = true)
        }
    }
}

