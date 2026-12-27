@file:OptIn(androidx.tv.material3.ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.ui.screens.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.RadioButtonChecked
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.settings.sharing.SharingCatalog
import com.nuvio.tv.settings.sharing.SharingField
import com.nuvio.tv.settings.sharing.SharingMessages
import com.nuvio.tv.settings.sharing.SharingScope
import com.nuvio.tv.settings.sharing.SharingViewModel
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.theme.NuvioTheme

/** Marks a choice that is limited to one profile or one TV. */
private val LIMITED = Color(0xFFFFB74D)

private class ChoiceRequest(val title: String, val fields: List<SharingField>)

private class ChoiceHost(
    val words: (List<SharingField>) -> AnnotatedString,
    val editable: (List<SharingField>) -> Boolean,
    val open: (ChoiceRequest) -> Unit,
)

private val LocalChoiceHost = compositionLocalOf<ChoiceHost?> { null }

/**
 * Gives the settings rows inside [content] their choice words and buttons, and shows the popup
 * that changes them. The choices themselves are the ones Profiles & Sync keeps.
 */
@Composable
internal fun SettingChoices(viewModel: SharingViewModel = hiltViewModel(), content: @Composable () -> Unit) {
    val rules by viewModel.rules.collectAsState()
    val active by viewModel.profileManager.activeProfileId.collectAsState()
    val profiles by viewModel.profileList.collectAsState()
    val message by viewModel.message.collectAsState()
    val cloud by viewModel.cloud.collectAsState()
    var request by remember { mutableStateOf<ChoiceRequest?>(null) }
    val context = LocalContext.current
    val name = profiles.firstOrNull { it.id == active }?.name.orEmpty()

    fun words(fields: List<SharingField>): AnnotatedString {
        val state = choiceState(fields, rules, active)
        return buildAnnotatedString {
            fun part(text: String, limited: Boolean) {
                if (limited) withStyle(SpanStyle(color = LIMITED)) { append(text) } else append(text)
            }
            when (state.profiles) {
                ChoiceProfiles.ALL -> part(context.getString(R.string.sharing_all_profiles), false)
                ChoiceProfiles.ONE -> part(context.getString(R.string.choice_only_profile, name), true)
                ChoiceProfiles.MIXED -> part(context.getString(R.string.choice_profiles_differ), true)
                ChoiceProfiles.USUAL -> part(context.getString(R.string.choice_profiles_usual), false)
            }
            append(" · ")
            when (state.devices) {
                ChoiceDevices.ALL -> part(context.getString(R.string.choice_all_devices), false)
                ChoiceDevices.THIS -> part(context.getString(R.string.choice_only_this_tv), true)
                ChoiceDevices.MIXED -> part(context.getString(R.string.choice_devices_differ), true)
                ChoiceDevices.USUAL -> part(context.getString(R.string.choice_devices_usual), false)
            }
            if (state.always) {
                append(" · ")
                append(context.getString(R.string.choice_always))
            }
        }
    }

    val host = ChoiceHost(
        words = ::words,
        editable = { choiceState(it, rules, active).editable },
        open = { viewModel.clearMessage(); request = it },
    )
    CompositionLocalProvider(LocalChoiceHost provides host, content = content)

    val open = request ?: return
    val state = choiceState(open.fields, rules, active)
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(80); runCatching { first.requestFocus() } }
    // Sharing with all profiles is the main profile's to start; others can only join what is shared.
    val canShare = active == 1 || open.fields.all { !it.canCopy || it.id in rules.allProfiles }
    val scope = open.fields.filter { it.canCopy }.map { rules.scope(it, active) }.toSet().singleOrNull()
    val sent = open.fields.filter { !it.ownerManaged && it.deviceOnly == null }.map { rules.canSync(it, active) }.toSet().singleOrNull()

    NuvioDialog(onDismiss = { request = null }, title = open.title, width = 560.dp) {
        Column(
            // Takes what the title and Close leave, so Close keeps its full height.
            modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xs),
        ) {
            var focusTaken = false
            fun firstModifier(): Modifier =
                if (focusTaken) Modifier else Modifier.focusRequester(first).also { focusTaken = true }

            message?.let { ChoiceNote(stringResource(SharingMessages.of(it))) }
            if (state.canChangeProfiles) {
                ChoiceNote(stringResource(R.string.choice_who))
                ChoiceOption(stringResource(R.string.sharing_all_profiles), scope == SharingScope.ALL_PROFILES, canShare, if (canShare) firstModifier() else Modifier) {
                    viewModel.run { setScopeAll(open.fields, SharingScope.ALL_PROFILES) }
                }
                ChoiceOption(stringResource(R.string.choice_only_profile, name), scope == SharingScope.THIS_PROFILE, true, firstModifier()) {
                    viewModel.run { setScopeAll(open.fields, SharingScope.THIS_PROFILE) }
                }
                if (!canShare) ChoiceNote(stringResource(R.string.choice_main_profile_only))
            }
            if (state.canChangeDevices) {
                ChoiceNote(stringResource(R.string.choice_which_devices))
                ChoiceOption(stringResource(R.string.choice_all_devices), sent == true, true, firstModifier()) {
                    viewModel.run { setSyncAll(open.fields, true) }
                }
                ChoiceOption(stringResource(R.string.choice_only_this_tv), sent == false, true, firstModifier()) {
                    viewModel.run { setSyncAll(open.fields, false) }
                }
                if (open.fields.any { it.performance }) ChoiceNote(stringResource(R.string.choice_performance_note))
                // Nuvio's account carries some of these itself; this app's sync setup says nothing about them.
                if (!cloud.enabled && open.fields.any { !rules.handledByNuvio(it, active) }) ChoiceNote(stringResource(R.string.choice_sync_setup))
            }
        }
        SettingsDialogActionRow {
            SettingsDialogActionButton(text = stringResource(R.string.action_close), onClick = { request = null }, primary = true)
        }
    }
}

/**
 * A settings row with its choices: [row] says under its text who the setting is for, and a button
 * beside it changes that. [keys] are the stored choices the row stands for.
 */
@Composable
internal fun ChoiceRow(title: String, vararg keys: String, enabled: Boolean = true, row: @Composable () -> Unit) {
    val host = LocalChoiceHost.current
    val fields = remember(*keys) { keys.mapNotNull(SharingCatalog.byId::get) }
    if (host == null || fields.isEmpty()) {
        row()
        return
    }
    // A greyed setting has no button: there is nothing to reach it from.
    val button: (@Composable (Modifier) -> Unit)? = if (!enabled || !host.editable(fields)) null else { modifier ->
        Card(
            modifier = modifier,
            onClick = { host.open(ChoiceRequest(title, fields)) },
            colors = settingsRowColors(),
            border = settingsRowBorder(),
            shape = CardDefaults.shape(settingsRowShape()),
            scale = CardDefaults.scale(focusedScale = 1f, pressedScale = 1f),
        ) {
            val spoken = stringResource(R.string.choice_change, title)
            // Words, so it says what it changes. A longer translation or large text wraps to two lines.
            Box(
                Modifier.widthIn(min = 72.dp, max = 132.dp).heightIn(min = 62.dp)
                    .padding(horizontal = 14.dp, vertical = NuvioTheme.spacing.sm)
                    .semantics { contentDescription = spoken },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.choice_applies_to),
                    style = MaterialTheme.typography.labelLarge,
                    color = NuvioTheme.colors.TextPrimary,
                    textAlign = TextAlign.Center,
                    maxLines = 3,
                )
            }
        }
    }
    ChoiceLine(
        gap = NuvioTheme.spacing.sm,
        button = button,
    ) {
        CompositionLocalProvider(LocalSettingsRowNote provides host.words(fields), content = row)
    }
}

/**
 * The line at the top of a page: says who the whole page is for, and changes every choice on it
 * at once. [keys] are all the stored choices the page's rows stand for.
 */
@Composable
internal fun ChoicePageLine(keys: List<String>, @StringRes label: Int = R.string.choice_whole_page) {
    val host = LocalChoiceHost.current ?: return
    val fields = remember(keys) { keys.mapNotNull(SharingCatalog.byId::get) }
    if (fields.isEmpty() || !host.editable(fields)) return
    val title = stringResource(label)
    SettingsGroupCard {
        CompositionLocalProvider(LocalSettingsRowNote provides host.words(fields)) {
            SettingsActionRow(
                title = title,
                subtitle = null,
                value = stringResource(R.string.choice_change_page),
                onClick = { host.open(ChoiceRequest(title, fields)) },
            )
        }
    }
}

@Composable
private fun ChoiceOption(label: String, chosen: Boolean, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    SettingsActionRow(
        title = label,
        subtitle = null,
        onClick = onClick,
        enabled = enabled,
        trailingIcon = if (chosen) Icons.Default.RadioButtonChecked else Icons.Default.RadioButtonUnchecked,
        modifier = modifier.fillMaxWidth(),
    )
}

@Composable
private fun ChoiceNote(text: String) {
    Text(text = text, style = MaterialTheme.typography.bodySmall, color = NuvioTheme.colors.TextSecondary)
}
