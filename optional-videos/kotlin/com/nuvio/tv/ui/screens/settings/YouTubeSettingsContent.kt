/*
 * Nuvio One by zoga2o3-ops, samde and contributors. Original source and history
 * https://github.com/zoga2o3-ops/Nuvio-One/blob/54951ad0aca957299fea1d38f13b76e08097ff60/app/src/main/java/com/nuvio/tv/ui/screens/settings/YouTubeSettingsContent.kt
 * Adapted for Nuvio + IPTV on 2026-12-16. See MEDIA_CREDITS.md.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.ui.screens.settings

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import com.nuvio.tv.livetv.mui.Mui
import com.nuvio.tv.livetv.mui.MuiActionRow
import com.nuvio.tv.livetv.mui.MuiSettingsGroup
import com.nuvio.tv.livetv.mui.MuiSwitchRow
import com.nuvio.tv.livetv.mui.MuiText
import com.nuvio.tv.livetv.mui.muiTakeFocus
import androidx.compose.ui.unit.dp
import com.nuvio.tv.youtube.YouTubeContentRegion
import com.nuvio.tv.youtube.YouTubeSettings
import com.nuvio.tv.youtube.YtTab
import java.util.Locale
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Login
import androidx.compose.material.icons.filled.Logout
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.youtube.YouTubeAccountViewModel

/** Settings → YouTube: sign in with a code from youtube.com/activate, or sign out. */
@Composable
internal fun YouTubeSettingsContent(
    viewModel: YouTubeAccountViewModel,
    initialFocusRequester: FocusRequester? = null,
    /** True in the drawer from the right on the NuTube page (Modern rows); false inline in Settings (Nuvio rows). */
    drawer: Boolean = false,
    /** The drawer takes Back itself; while something in here is open, this holds what closes it. */
    drawerBack: MutableState<(() -> Unit)?>? = null,
) {
    CompositionLocalProvider(LocalNtDrawer provides drawer, LocalNtDrawerBack provides drawerBack) {
        YouTubeSettingsBody(viewModel, initialFocusRequester)
    }
}

private val LocalNtDrawer = compositionLocalOf { false }
private val LocalNtDrawerBack = compositionLocalOf<MutableState<(() -> Unit)?>?> { null }

/** Back closes what is open inside the settings, in the drawer too. */
@Composable
private fun NtBackHandler(onBack: () -> Unit) {
    val current by rememberUpdatedState(onBack)
    BackHandler { current() }
    val drawerBack = LocalNtDrawerBack.current ?: return
    DisposableEffect(drawerBack) {
        val close = { current() }
        drawerBack.value = close
        onDispose { if (drawerBack.value === close) drawerBack.value = null }
    }
}

@Composable
private fun NtGroup(title: String? = null, subtitle: String? = null, content: @Composable ColumnScope.() -> Unit) {
    if (LocalNtDrawer.current) MuiSettingsGroup(title = title, subtitle = subtitle, content = content)
    else SettingsGroupCard(title = title, subtitle = subtitle, content = content)
}

@Composable
private fun NtToggle(
    title: String, subtitle: String?, checked: Boolean, onToggle: () -> Unit,
    modifier: Modifier = Modifier, enabled: Boolean = true, choice: String? = null,
) = NtChoice(title, choice) {
    if (LocalNtDrawer.current) MuiSwitchRow(title, ntNote(subtitle, choice), checked, onToggle, modifier, enabled)
    else SettingsToggleRow(title = title, subtitle = subtitle, checked = checked, onToggle = onToggle, modifier = modifier, enabled = enabled)
}

/** In Settings a saved NuTube setting also says who it is for; the drawer on the NuTube page shows the row alone. */
@Composable
private fun NtChoice(title: String, choice: String?, row: @Composable () -> Unit) {
    if (choice == null) row() else ChoiceRow(title, "media:nutube/$choice", row = row)
}

/** The drawer has no "Applies to" button, but says when a setting stays on this TV. */
@Composable
private fun ntNote(subtitle: String?, choice: String?): String? =
    if (choice == null) subtitle else com.nuvio.tv.settings.sharing.rememberLimitedNote().with(subtitle, "media:nutube/$choice")

@Composable
private fun NtAction(
    title: String, subtitle: String?, onClick: () -> Unit, modifier: Modifier = Modifier,
    value: String? = null, enabled: Boolean = true, leadingIcon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    choice: String? = null,
) = NtChoice(title, choice) {
    if (LocalNtDrawer.current) MuiActionRow(title, ntNote(subtitle, choice), onClick, modifier, value, enabled, leadingIcon)
    else SettingsActionRow(title = title, subtitle = subtitle, value = value, onClick = onClick, modifier = modifier, enabled = enabled, leadingIcon = leadingIcon)
}

@Composable
private fun NtText(text: String, size: Int, dim: Boolean = false, bold: Boolean = false, modifier: Modifier = Modifier) {
    if (LocalNtDrawer.current) MuiText(text, modifier, size = size, color = if (dim) Mui.Dim else Mui.Text, weight = if (bold) FontWeight.Bold else FontWeight.Normal, maxLines = 3, strong = bold)
    else Text(
        text = text, modifier = modifier,
        style = (if (size > 20) MaterialTheme.typography.displaySmall else MaterialTheme.typography.bodyLarge).let { if (bold) it.copy(fontWeight = FontWeight.Bold) else it },
        color = if (dim) NuvioTheme.colors.TextSecondary else NuvioTheme.colors.TextPrimary
    )
}

@Composable
private fun YouTubeSettingsBody(
    viewModel: YouTubeAccountViewModel,
    initialFocusRequester: FocusRequester?,
) {
    val state by viewModel.state.collectAsState()
    LaunchedEffect(Unit) { viewModel.refresh() }

    val context = LocalContext.current
    var sponsorOn by remember { mutableStateOf(YouTubeSettings.sponsorBlockEnabled(context)) }
    var categories by remember { mutableStateOf(YouTubeSettings.sponsorCategoriesOn(context)) }
    var quality by remember { mutableStateOf(YouTubeSettings.preferredHeight(context)) }
    var volumeOffset by remember { mutableStateOf(YouTubeSettings.volumeOffsetDb(context)) }
    var hiddenTabs by remember { mutableStateOf(YouTubeSettings.hiddenTabs(context)) }
    var autoplay by remember { mutableStateOf(YouTubeSettings.autoplayNext(context)) }
    var autoSubtitles by remember { mutableStateOf(YouTubeSettings.autoSubtitles(context)) }
    var videoPreviews by remember { mutableStateOf(YouTubeSettings.videoPreviews(context)) }
    var sponsorAsk by remember { mutableStateOf(YouTubeSettings.sponsorAsk(context)) }
    var sponsorNotice by remember { mutableStateOf(YouTubeSettings.sponsorNotice(context)) }
    var deTitles by remember { mutableStateOf(YouTubeSettings.deArrowTitles(context)) }
    var tabOrder by remember { mutableStateOf(YouTubeSettings.tabOrder(context)) }
    var reordering by remember { mutableStateOf(false) }
    var rememberTab by remember { mutableStateOf(YouTubeSettings.rememberLastTab(context)) }
    var deThumbs by remember { mutableStateOf(YouTubeSettings.deArrowThumbnails(context)) }
    var hiddenWords by remember { mutableStateOf(YouTubeSettings.hiddenKeywords(context)) }
    var hiddenChannels by remember { mutableStateOf(YouTubeSettings.hiddenChannels(context)) }
    var newWord by remember { mutableStateOf("") }
    var addingWord by remember { mutableStateOf(false) }
    var hideShorts by remember { mutableStateOf(YouTubeSettings.hideShorts(context)) }
    var hideWatched by remember { mutableStateOf(YouTubeSettings.hideWatched(context)) }
    var hideUpcoming by remember { mutableStateOf(YouTubeSettings.hideUpcoming(context)) }
    var codec by remember { mutableStateOf(YouTubeSettings.codecPreference(context)) }
    var compatibility by remember { mutableStateOf(YouTubeSettings.compatibilityMode(context)) }
    var contentRegion by remember { mutableStateOf(YouTubeSettings.contentRegion(context)) }
    var showContentRegion by remember { mutableStateOf(false) }
    var posterColumns by remember { mutableStateOf(YouTubeSettings.posterColumns(context)) }
    var homeRow by remember { mutableStateOf(YouTubeSettings.continueWatchingOnHome(context)) }
    var clockOn by remember { mutableStateOf(YouTubeSettings.showClock(context)) }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(if (LocalNtDrawer.current) 4.dp else NuvioTheme.spacing.md)
    ) {
        NtGroup(title = stringResource(R.string.nutube_settings_account)) {
            val first = if (initialFocusRequester != null) Modifier.focusRequester(initialFocusRequester) else Modifier
            when {
                state.code != null -> {
                    NtText(
                        stringResource(R.string.nutube_phone_code_hint, state.url), size = 14, dim = true,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                    NtText(
                        state.code.orEmpty(), size = 34, bold = true,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
                    )
                    NtAction(
                        title = stringResource(R.string.action_cancel),
                        subtitle = stringResource(R.string.nutube_waiting_approval),
                        onClick = viewModel::cancelSignIn,
                        modifier = first
                    )
                }
                state.signedIn -> {
                    NtAction(
                        title = stringResource(R.string.nutube_set_signed_in),
                        subtitle = state.accountName ?: stringResource(R.string.nutube_set_signed_in_sub),
                        onClick = {},
                        enabled = false
                    )
                    if (state.canShare) NtAction(
                        title = stringResource(R.string.account_applies_to),
                        subtitle = stringResource(
                            if (state.shared) R.string.sharing_all_profiles else R.string.sharing_this_profile
                        ),
                        onClick = { viewModel.setShared(!state.shared) }
                    )
                    NtAction(
                        title = stringResource(R.string.nutube_set_sign_out),
                        subtitle = stringResource(R.string.nutube_set_sign_out_sub),
                        onClick = viewModel::signOut,
                        leadingIcon = Icons.Default.Logout,
                        modifier = first
                    )
                }
                else -> {
                    NtAction(
                        title = stringResource(R.string.nutube_sign_in),
                        subtitle = state.error ?: stringResource(R.string.nutube_set_sign_in_sub),
                        onClick = viewModel::startSignIn,
                        leadingIcon = Icons.Default.Login,
                        modifier = first
                    )
                }
            }
        }

        NtGroup(title = stringResource(R.string.nutube_settings_header)) {
            NtToggle(
                title = stringResource(R.string.nutube_set_continue_home),
                choice = "continue_watching_home",
                subtitle = stringResource(R.string.nutube_set_continue_home_sub),
                checked = homeRow,
                onToggle = {
                    homeRow = !homeRow
                    YouTubeSettings.setContinueWatchingOnHome(context, homeRow)
                }
            )
            NtToggle(
                title = stringResource(R.string.nutube_set_clock),
                choice = "show_clock",
                subtitle = stringResource(R.string.nutube_set_clock_sub),
                checked = clockOn,
                onToggle = {
                    clockOn = !clockOn
                    YouTubeSettings.setShowClock(context, clockOn)
                }
            )
        }

        NtGroup(title = stringResource(R.string.nutube_settings_playback)) {
            NtToggle(
                title = stringResource(R.string.nutube_set_previews),
                choice = "video_previews",
                subtitle = stringResource(R.string.nutube_set_previews_sub),
                checked = videoPreviews,
                onToggle = {
                    videoPreviews = !videoPreviews
                    YouTubeSettings.setVideoPreviews(context, videoPreviews)
                }
            )
            NtToggle(
                title = stringResource(R.string.nutube_set_auto_subtitles),
                choice = "auto_subtitles",
                subtitle = stringResource(R.string.nutube_set_auto_subtitles_sub),
                checked = autoSubtitles,
                onToggle = {
                    autoSubtitles = !autoSubtitles
                    YouTubeSettings.setAutoSubtitles(context, autoSubtitles)
                }
            )
            NtAction(
                title = stringResource(R.string.nutube_set_region),
                choice = "content_region",
                subtitle = stringResource(R.string.nutube_set_region_sub),
                value = contentRegionLabel(contentRegion, stringResource(R.string.nutube_set_region_auto)),
                onClick = { showContentRegion = true }
            )
            NtAction(
                title = stringResource(R.string.nutube_set_posters),
                choice = "poster_columns",
                subtitle = stringResource(R.string.nutube_set_posters_sub),
                value = "$posterColumns",
                onClick = {
                    posterColumns = if (posterColumns >= 5) 3 else posterColumns + 1
                    YouTubeSettings.setPosterColumns(context, posterColumns)
                }
            )
            NtToggle(
                title = stringResource(R.string.nutube_set_autoplay),
                choice = "autoplay_next",
                subtitle = stringResource(R.string.nutube_set_autoplay_sub),
                checked = autoplay,
                onToggle = {
                    autoplay = !autoplay
                    YouTubeSettings.setAutoplayNext(context, autoplay)
                }
            )
            NtAction(
                title = stringResource(R.string.nutube_set_compat),
                choice = "compatibility_mode",
                subtitle = YouTubeSettings.compatibilityDescription(context, compatibility),
                value = YouTubeSettings.compatibilityLabel(context, compatibility),
                onClick = {
                    val next = when (compatibility) {
                        "auto" -> "on"
                        "on" -> "off"
                        else -> "auto"
                    }
                    YouTubeSettings.setCompatibilityMode(context, next)
                    compatibility = next
                }
            )
            NtAction(
                title = stringResource(R.string.nutube_set_format),
                choice = "codec_preference",
                subtitle = if (YouTubeSettings.compatibilityActive(context))
                    stringResource(R.string.nutube_set_format_compat_sub)
                else stringResource(R.string.nutube_set_format_sub),
                value = YouTubeSettings.codecLabel(context, codec),
                onClick = {
                    val before = compatibility
                    val choices = YouTubeSettings.codecChoices
                    codec = choices[(choices.indexOf(codec).coerceAtLeast(0) + 1) % choices.size]
                    YouTubeSettings.setCodecPreference(context, codec)
                    YouTubeSettings.onUserSelectedCodec(context, codec)
                    compatibility = YouTubeSettings.compatibilityMode(context)
                    if (before != "off" && compatibility == "off") {
                        Toast.makeText(
                            context,
                            context.getString(R.string.nutube_set_compat_off_codec),
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                }
            )
            NtAction(
                title = stringResource(R.string.nutube_set_quality),
                choice = "preferred_height",
                subtitle = if (quality <= 0 && YouTubeSettings.compatibilityActive(context))
                    stringResource(R.string.nutube_set_quality_compat_sub, YouTubeSettings.compatibilityMaxHeight(context))
                else stringResource(R.string.nutube_set_quality_sub),
                value = YouTubeSettings.qualityLabel(context, quality),
                onClick = {
                    val before = compatibility
                    val choices = YouTubeSettings.qualityCycle(context)
                    quality = choices[(choices.indexOf(quality).coerceAtLeast(0) + 1) % choices.size]
                    YouTubeSettings.setPreferredHeight(context, quality)
                    YouTubeSettings.onUserSelectedQuality(context, quality)
                    compatibility = YouTubeSettings.compatibilityMode(context)
                    when {
                        before != "off" && compatibility == "off" ->
                            Toast.makeText(
                                context,
                                context.getString(R.string.nutube_set_compat_off_quality),
                                Toast.LENGTH_SHORT,
                            ).show()
                        before == "off" && compatibility == "auto" && quality <= 0 ->
                            Toast.makeText(
                                context,
                                context.getString(R.string.nutube_set_compat_auto_again),
                                Toast.LENGTH_SHORT,
                            ).show()
                    }
                }
            )
            NtAction(
                title = stringResource(R.string.nutube_set_volume),
                choice = "volume_offset_db",
                subtitle = stringResource(R.string.nutube_set_volume_sub),
                value = YouTubeSettings.volumeOffsetLabel(volumeOffset),
                onClick = {
                    val choices = YouTubeSettings.volumeOffsetChoices
                    volumeOffset = choices[(choices.indexOf(volumeOffset).coerceAtLeast(0) + 1) % choices.size]
                    YouTubeSettings.setVolumeOffsetDb(context, volumeOffset)
                }
            )
        }

        NtGroup(
            title = "DeArrow",
            subtitle = stringResource(R.string.nutube_set_dearrow_sub)
        ) {
            NtToggle(
                title = stringResource(R.string.nutube_set_titles),
                choice = "dearrow_titles",
                subtitle = stringResource(R.string.nutube_set_titles_sub),
                checked = deTitles,
                onToggle = {
                    deTitles = !deTitles
                    YouTubeSettings.setDeArrowTitles(context, deTitles)
                }
            )
            NtToggle(
                title = stringResource(R.string.nutube_set_thumbs),
                choice = "dearrow_thumbnails",
                subtitle = stringResource(R.string.nutube_set_thumbs_sub),
                checked = deThumbs,
                onToggle = {
                    deThumbs = !deThumbs
                    YouTubeSettings.setDeArrowThumbnails(context, deThumbs)
                }
            )
        }

        NtGroup(
            title = stringResource(R.string.nutube_settings_feeds),
            subtitle = stringResource(R.string.nutube_set_feeds_sub)
        ) {
            NtToggle(
                title = stringResource(R.string.nutube_set_hide_shorts),
                choice = "hide_shorts",
                subtitle = stringResource(R.string.nutube_set_hide_shorts_sub),
                checked = hideShorts,
                onToggle = {
                    hideShorts = !hideShorts
                    YouTubeSettings.setHideShorts(context, hideShorts)
                }
            )
            NtToggle(
                title = stringResource(R.string.nutube_set_hide_watched),
                choice = "hide_watched",
                subtitle = stringResource(R.string.nutube_set_hide_watched_sub),
                checked = hideWatched,
                onToggle = {
                    hideWatched = !hideWatched
                    YouTubeSettings.setHideWatched(context, hideWatched)
                }
            )
            NtToggle(
                title = stringResource(R.string.nutube_set_hide_upcoming),
                choice = "hide_upcoming",
                subtitle = stringResource(R.string.nutube_set_hide_upcoming_sub),
                checked = hideUpcoming,
                onToggle = {
                    hideUpcoming = !hideUpcoming
                    YouTubeSettings.setHideUpcoming(context, hideUpcoming)
                }
            )
        }

        NtGroup(
            title = stringResource(R.string.nutube_set_hidden),
            subtitle = stringResource(R.string.nutube_set_hidden_sub)
        ) {
            // The highlight goes back to the row that opened the field once it's put away.
            val addWordFocus = remember { FocusRequester() }
            var wordAsked by remember { mutableStateOf(false) }
            LaunchedEffect(addingWord) {
                if (addingWord) wordAsked = true else if (wordAsked) muiTakeFocus(addWordFocus)
            }
            // The keyboard only opens once you choose to type, not when you scroll past the field.
            if (!addingWord) {
                NtAction(
                    title = stringResource(R.string.nutube_set_add_word),
                    choice = "hidden_keywords",
                    subtitle = stringResource(R.string.nutube_set_add_word_sub),
                    onClick = { addingWord = true },
                    modifier = Modifier.focusRequester(addWordFocus)
                )
            } else {
                val wordFocus = remember { FocusRequester() }
                val keyboard = LocalSoftwareKeyboardController.current
                LaunchedEffect(Unit) {
                    runCatching { wordFocus.requestFocus() }
                    keyboard?.show()
                }
                // Back puts the box away without adding anything.
                NtBackHandler {
                    newWord = ""
                    addingWord = false
                }
                OutlinedTextField(
                    value = newWord,
                    onValueChange = { newWord = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.nutube_set_word_field)) },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = {
                        YouTubeSettings.addHiddenKeyword(context, newWord)
                        hiddenWords = YouTubeSettings.hiddenKeywords(context)
                        newWord = ""
                        addingWord = false
                        keyboard?.hide()
                    }),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        cursorColor = Color.White,
                        focusedBorderColor = Color.White,
                        unfocusedBorderColor = Color.Gray,
                        focusedLabelColor = Color.White,
                        unfocusedLabelColor = Color.Gray
                    ),
                    modifier = Modifier.fillMaxWidth().padding(vertical = NuvioTheme.spacing.xs).focusRequester(wordFocus)
                )
            }
            hiddenWords.forEach { word ->
                NtAction(
                    title = word,
                    subtitle = stringResource(R.string.nutube_set_word_sub),
                    onClick = {
                        YouTubeSettings.removeHiddenKeyword(context, word)
                        hiddenWords = YouTubeSettings.hiddenKeywords(context)
                    }
                )
            }
            hiddenChannels.forEach { (id, name) ->
                NtAction(
                    title = name,
                    subtitle = stringResource(R.string.nutube_set_channel_sub),
                    onClick = {
                        YouTubeSettings.unhideChannel(context, id)
                        hiddenChannels = YouTubeSettings.hiddenChannels(context)
                    }
                )
            }
            if (hiddenWords.isEmpty() && hiddenChannels.isEmpty()) {
                NtText(
                    stringResource(R.string.nutube_set_hidden_none), size = 13, dim = true,
                    modifier = Modifier.padding(vertical = 8.dp)
                )
            }
        }

        NtGroup(
            title = stringResource(R.string.nutube_settings_tabs),
            subtitle = stringResource(R.string.nutube_set_tabs_sub)
        ) {
            NtToggle(
                title = stringResource(R.string.nutube_set_last_tab),
                choice = "remember_last_tab",
                subtitle = stringResource(R.string.nutube_set_last_tab_sub),
                checked = rememberTab,
                onToggle = {
                    rememberTab = !rememberTab
                    YouTubeSettings.setRememberLastTab(context, rememberTab)
                }
            )
            val orderFocus = remember { FocusRequester() }
            var orderAsked by remember { mutableStateOf(false) }
            LaunchedEffect(reordering) {
                if (reordering) orderAsked = true else if (orderAsked) muiTakeFocus(orderFocus)
            }
            NtAction(
                title = stringResource(R.string.nutube_set_order),
                choice = "tab_order",
                subtitle = stringResource(R.string.nutube_set_order_sub),
                onClick = { reordering = true },
                modifier = Modifier.focusRequester(orderFocus)
            )
            if (reordering) {
                NtBackHandler { reordering = false }
                TabOrderEditor(
                    order = tabOrder,
                    hidden = hiddenTabs,
                    onChange = {
                        tabOrder = it
                        YouTubeSettings.setTabOrder(context, it)
                    }
                )
            }
            // The switches show in your order, except while you're moving tabs around.
            // One button for the whole list: its switches are saved together.
            ChoiceRow(stringResource(R.string.sharing_nutube_hidden_tabs), "media:nutube/hidden_tabs") {
                Column(verticalArrangement = Arrangement.spacedBy(if (LocalNtDrawer.current) 4.dp else NuvioTheme.spacing.xs)) {
                    tabOrder.filter { !reordering }.forEach { tab ->
                        val shown = tab.name !in hiddenTabs
                        val onlyOneLeft = shown && YtTab.entries.count { it.name !in hiddenTabs } <= 1
                        NtToggle(
                            title = stringResource(tab.titleRes),
                            subtitle = when {
                                onlyOneLeft -> stringResource(R.string.nutube_set_tab_last)
                                tab.needsSignIn -> stringResource(R.string.nutube_set_tab_sign_in)
                                else -> null
                            },
                            checked = shown,
                            enabled = !onlyOneLeft,
                            onToggle = {
                                YouTubeSettings.setTabVisible(context, tab, !shown)
                                hiddenTabs = YouTubeSettings.hiddenTabs(context)
                            }
                        )
                    }
                }
            }
        }

        NtGroup(
            title = stringResource(R.string.nutube_settings_sponsorblock),
            subtitle = stringResource(R.string.nutube_set_sponsor_sub)
        ) {
            NtToggle(
                title = stringResource(R.string.nutube_set_skip),
                choice = "sponsorblock_enabled",
                subtitle = stringResource(R.string.nutube_set_skip_sub),
                checked = sponsorOn,
                onToggle = {
                    sponsorOn = !sponsorOn
                    YouTubeSettings.setSponsorBlockEnabled(context, sponsorOn)
                }
            )
            if (sponsorOn) {
                NtToggle(
                    title = stringResource(R.string.nutube_set_ask),
                    choice = "sponsorblock_ask",
                    subtitle = stringResource(R.string.nutube_set_ask_sub),
                    checked = sponsorAsk,
                    onToggle = {
                        sponsorAsk = !sponsorAsk
                        YouTubeSettings.setSponsorAsk(context, sponsorAsk)
                    }
                )
                NtToggle(
                    title = stringResource(R.string.nutube_set_notice),
                    choice = "sponsorblock_notice",
                    subtitle = stringResource(R.string.nutube_set_notice_sub),
                    checked = sponsorNotice,
                    onToggle = {
                        sponsorNotice = !sponsorNotice
                        YouTubeSettings.setSponsorNotice(context, sponsorNotice)
                    }
                )
            }
            if (sponsorOn) {
                // One button for the whole list: its switches are saved together.
                ChoiceRow(stringResource(R.string.sharing_nutube_sponsorblock_categories), "media:nutube/sponsorblock_categories") {
                    Column(verticalArrangement = Arrangement.spacedBy(if (LocalNtDrawer.current) 4.dp else NuvioTheme.spacing.xs)) {
                        YouTubeSettings.sponsorCategories.forEach { (key, labelRes) ->
                            NtToggle(
                                title = stringResource(labelRes),
                                subtitle = null,
                                checked = key in categories,
                                onToggle = {
                                    val on = key !in categories
                                    YouTubeSettings.setSponsorCategory(context, key, on)
                                    categories = YouTubeSettings.sponsorCategoriesOn(context)
                                }
                            )
                        }
                    }
                }
            }
        }

        // Where videos are saved and their quality: Settings › Downloads.
    }

    if (showContentRegion) {
        SettingsSingleChoiceDialog(
            title = stringResource(R.string.nutube_set_region),
            subtitle = stringResource(R.string.nutube_set_region_dialog_sub),
            options = contentRegionChoices(stringResource(R.string.nutube_set_region_auto_device)),
            selectedValue = contentRegion,
            onOptionSelected = { region ->
                contentRegion = region
                YouTubeSettings.setContentRegion(context, region)
                YouTubeContentRegion.apply(context)
                showContentRegion = false
            },
            onDismiss = { showContentRegion = false }
        )
    }
}

private fun contentRegionChoices(automatic: String): List<SettingsPickerOption<String>> =
    (listOf(SettingsPickerOption("", automatic)) +
        Locale.getISOCountries()
            .map { code ->
                SettingsPickerOption(code, runCatching {
                    Locale.Builder().setRegion(code).build().getDisplayCountry(Locale.getDefault())
                }.getOrNull()?.takeIf { it.isNotBlank() } ?: code)
            })
        .sortedBy { it.title }

private fun contentRegionLabel(region: String, automatic: String): String =
    if (region.isBlank()) automatic
    else runCatching {
        Locale.Builder().setRegion(region).build().getDisplayCountry(Locale.getDefault())
    }.getOrNull()?.takeIf { it.isNotBlank() } ?: region

/** Every saved choice the rows above stand for, for the line at the top of the Settings page. */
internal val NUTUBE_CHOICE_KEYS: List<String> = listOf(
    "media:nutube/continue_watching_home",
    "media:nutube/show_clock",
    "media:nutube/video_previews",
    "media:nutube/auto_subtitles",
    "media:nutube/content_region",
    "media:nutube/poster_columns",
    "media:nutube/autoplay_next",
    "media:nutube/compatibility_mode",
    "media:nutube/codec_preference",
    "media:nutube/preferred_height",
    "media:nutube/volume_offset_db",
    "media:nutube/dearrow_titles",
    "media:nutube/dearrow_thumbnails",
    "media:nutube/hide_shorts",
    "media:nutube/hide_watched",
    "media:nutube/hide_upcoming",
    "media:nutube/hidden_keywords",
    "media:nutube/remember_last_tab",
    "media:nutube/tab_order",
    "media:nutube/sponsorblock_enabled",
    "media:nutube/sponsorblock_ask",
    "media:nutube/sponsorblock_notice",
    "media:nutube/hidden_tabs",
    "media:nutube/sponsorblock_categories",
)
