@file:OptIn(ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.ui.screens.profile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.domain.model.UserProfile
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.theme.NuvioTheme

@Composable
internal fun ProfileSettingsSourceDialog(
    profiles: List<UserProfile>,
    selectedSourceProfileId: Int?,
    copyProviderCredentials: Boolean,
    keepMatched: Boolean = false,
    onDismiss: () -> Unit,
    onConfirm: (sourceProfileId: Int?, copyProviderCredentials: Boolean, keepMatched: Boolean) -> Unit
) {
    var pendingSourceProfileId by remember(selectedSourceProfileId) {
        mutableStateOf(selectedSourceProfileId)
    }
    var pendingCopyProviderCredentials by remember(copyProviderCredentials) {
        mutableStateOf(copyProviderCredentials)
    }
    var pendingKeepMatched by remember(keepMatched) { mutableStateOf(keepMatched) }
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        repeat(2) { withFrameNanos { } }
        runCatching { focusRequester.requestFocus() }
    }

    NuvioDialog(
        onDismiss = onDismiss,
        title = stringResource(R.string.profile_copy_settings_setup_title),
        subtitle = stringResource(R.string.profile_copy_settings_setup_subtitle),
        width = 520.dp
    ) {
        ScrollingDialogBody {
            SourceProfileButton(
                text = stringResource(R.string.profile_copy_settings_start_fresh),
                selected = pendingSourceProfileId == null,
                modifier = if (selectedSourceProfileId == null) {
                    Modifier.focusRequester(focusRequester)
                } else {
                    Modifier
                },
                onClick = {
                    pendingSourceProfileId = null
                    pendingCopyProviderCredentials = false
                    pendingKeepMatched = false
                }
            )
            profiles.forEach { profile ->
                SourceProfileButton(
                    text = profile.copySourceLabel(),
                    selected = profile.id == pendingSourceProfileId,
                    modifier = if (profile.id == selectedSourceProfileId) {
                        Modifier.focusRequester(focusRequester)
                    } else {
                        Modifier
                    },
                    onClick = { pendingSourceProfileId = profile.id }
                )
            }
            if (pendingSourceProfileId != null) {
                SourceProfileButton(
                    text = if (pendingCopyProviderCredentials) {
                        stringResource(R.string.profile_copy_settings_credentials_on)
                    } else {
                        stringResource(R.string.profile_copy_settings_credentials_off)
                    },
                    selected = pendingCopyProviderCredentials,
                    onClick = {
                        pendingCopyProviderCredentials = !pendingCopyProviderCredentials
                    }
                )
                SourceProfileButton(
                    text = if (pendingKeepMatched) {
                        stringResource(R.string.profile_keep_matched_on)
                    } else {
                        stringResource(R.string.profile_keep_matched_off)
                    },
                    selected = pendingKeepMatched,
                    onClick = { pendingKeepMatched = !pendingKeepMatched }
                )
                if (pendingKeepMatched) {
                    Text(
                        text = stringResource(R.string.profile_keep_matched_details),
                        color = NuvioTheme.colors.TextTertiary,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
            Text(
                text = stringResource(R.string.profile_copy_settings_exclusions),
                color = NuvioTheme.colors.TextTertiary,
                style = MaterialTheme.typography.bodySmall
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(
                NuvioTheme.components.dialog.actionSpacing
            )
        ) {
            SourceProfileButton(
                text = stringResource(R.string.profile_cancel),
                selected = false,
                modifier = Modifier.weight(1f),
                onClick = onDismiss
            )
            SourceProfileButton(
                text = stringResource(R.string.profile_copy_settings_apply),
                selected = true,
                modifier = Modifier.weight(1f),
                onClick = {
                    onConfirm(
                        pendingSourceProfileId,
                        pendingCopyProviderCredentials,
                        pendingKeepMatched && pendingSourceProfileId != null
                    )
                }
            )
        }
    }
}

@Composable
internal fun CopyProfileSettingsDialog(
    profiles: List<UserProfile>,
    targetProfile: UserProfile,
    isCopying: Boolean,
    errorMessage: String?,
    onDismiss: () -> Unit,
    onCopy: (sourceProfileId: Int, copyProviderCredentials: Boolean, copyLiveTv: Boolean, keepMatched: Boolean) -> Unit,
    /** Opens Settings › Profiles & Sync to copy only some settings to this profile. */
    onChooseSettings: (() -> Unit)? = null
) {
    val sourceProfiles = remember(profiles, targetProfile.id) {
        profiles.filterNot { it.id == targetProfile.id }
    }
    val defaultSourceId = remember(sourceProfiles, targetProfile.id) {
        sourceProfiles.firstOrNull { it.isPrimary }?.id ?: sourceProfiles.firstOrNull()?.id
    }
    var selectedSourceId by remember(sourceProfiles, targetProfile.id) {
        mutableStateOf(defaultSourceId)
    }
    var copyProviderCredentials by remember(targetProfile.id) { mutableStateOf(false) }
    var copyLiveTv by remember(targetProfile.id) { mutableStateOf(true) }
    var keepMatched by remember(targetProfile.id) { mutableStateOf(false) }
    val focusRequester = remember(targetProfile.id) { FocusRequester() }

    LaunchedEffect(targetProfile.id) {
        repeat(2) { withFrameNanos { } }
        runCatching { focusRequester.requestFocus() }
    }

    NuvioDialog(
        onDismiss = { if (!isCopying) onDismiss() },
        title = stringResource(R.string.profile_copy_settings_title, targetProfile.name),
        subtitle = stringResource(R.string.profile_copy_settings_subtitle),
        width = 560.dp
    ) {
        ScrollingDialogBody {
            Text(
                text = stringResource(R.string.profile_copy_settings_from),
                color = NuvioTheme.colors.TextSecondary,
                fontWeight = FontWeight.SemiBold
            )
            sourceProfiles.forEach { profile ->
                SourceProfileButton(
                    text = profile.copySourceLabel(),
                    selected = profile.id == selectedSourceId,
                    enabled = !isCopying,
                    modifier = if (profile.id == defaultSourceId) {
                        Modifier.focusRequester(focusRequester)
                    } else {
                        Modifier
                    },
                    onClick = { selectedSourceId = profile.id }
                )
            }
            SourceProfileButton(
                text = if (copyProviderCredentials) {
                    stringResource(R.string.profile_copy_settings_credentials_on)
                } else {
                    stringResource(R.string.profile_copy_settings_credentials_off)
                },
                selected = copyProviderCredentials,
                enabled = !isCopying,
                onClick = { copyProviderCredentials = !copyProviderCredentials }
            )
            SourceProfileButton(
                text = if (copyLiveTv || keepMatched) {
                    stringResource(R.string.profile_copy_settings_live_tv_on)
                } else {
                    stringResource(R.string.profile_copy_settings_live_tv_off)
                },
                selected = copyLiveTv || keepMatched,
                // Matched profiles always share Live TV.
                enabled = !isCopying && !keepMatched,
                onClick = { copyLiveTv = !copyLiveTv }
            )
            SourceProfileButton(
                text = if (keepMatched) {
                    stringResource(R.string.profile_keep_matched_on)
                } else {
                    stringResource(R.string.profile_keep_matched_off)
                },
                selected = keepMatched,
                enabled = !isCopying,
                onClick = { keepMatched = !keepMatched }
            )
            if (keepMatched) {
                Text(
                    text = stringResource(R.string.profile_keep_matched_details),
                    color = NuvioTheme.colors.TextTertiary,
                    style = MaterialTheme.typography.bodySmall
                )
            }
            Text(
                text = stringResource(R.string.profile_copy_settings_live_tv_details),
                color = NuvioTheme.colors.TextTertiary,
                style = MaterialTheme.typography.bodySmall
            )
            Text(
                text = stringResource(R.string.profile_copy_settings_details),
                color = NuvioTheme.colors.TextTertiary,
                style = MaterialTheme.typography.bodySmall
            )
            if (onChooseSettings != null) {
                SourceProfileButton(
                    text = stringResource(R.string.sharing_choose_settings),
                    onClick = onChooseSettings,
                    enabled = !isCopying,
                    selected = false
                )
                Text(
                    text = stringResource(R.string.sharing_choose_settings_summary),
                    color = NuvioTheme.colors.TextSecondary,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
        // Next to the buttons so it's on screen however far the list above is scrolled.
        if (errorMessage != null) {
            Text(
                text = errorMessage,
                color = NuvioTheme.colors.Error,
                style = MaterialTheme.typography.bodySmall
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(
                NuvioTheme.components.dialog.actionSpacing
            )
        ) {
            SourceProfileButton(
                text = stringResource(R.string.profile_cancel),
                onClick = onDismiss,
                enabled = !isCopying,
                modifier = Modifier.weight(1f),
                selected = false
            )
            SourceProfileButton(
                text = if (isCopying) {
                    stringResource(R.string.profile_copy_settings_copying)
                } else {
                    stringResource(R.string.profile_copy_settings_action)
                },
                onClick = {
                    selectedSourceId?.let { sourceProfileId ->
                        onCopy(sourceProfileId, copyProviderCredentials, copyLiveTv || keepMatched, keepMatched)
                    }
                },
                enabled = selectedSourceId != null && !isCopying,
                modifier = Modifier.weight(1f),
                selected = true
            )
        }
    }
}

/**
 * The middle of a Copy Settings pop-up: scrolls (following the highlight) when it's taller than
 * the screen, so the Cancel / Copy buttons placed after it always stay on screen.
 */
@Composable
private fun ColumnScope.ScrollingDialogBody(content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .weight(1f, fill = false)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm),
        content = content
    )
}

@Composable
private fun SourceProfileButton(
    text: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.fillMaxWidth(),
        colors = ButtonDefaults.colors(
            containerColor = if (selected) {
                NuvioTheme.colors.Secondary
            } else {
                NuvioTheme.colors.BackgroundCard
            },
            contentColor = if (selected) {
                NuvioTheme.colors.OnSecondary
            } else {
                NuvioTheme.colors.TextPrimary
            },
            focusedContainerColor = if (selected) {
                NuvioTheme.colors.SecondaryVariant
            } else {
                NuvioTheme.colors.FocusBackground
            },
            focusedContentColor = if (selected) {
                NuvioTheme.colors.OnSecondaryVariant
            } else {
                NuvioTheme.colors.FocusContent
            }
        )
    ) {
        Text(
            text = text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun UserProfile.copySourceLabel(): String {
    return if (isPrimary) {
        stringResource(R.string.profile_copy_settings_primary_source, name)
    } else {
        name
    }
}
