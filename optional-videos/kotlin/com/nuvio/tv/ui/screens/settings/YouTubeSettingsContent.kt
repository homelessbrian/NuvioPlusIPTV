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
    modifier: Modifier = Modifier, enabled: Boolean = true,
) {
    if (LocalNtDrawer.current) MuiSwitchRow(title, subtitle, checked, onToggle, modifier, enabled)
    else SettingsToggleRow(title = title, subtitle = subtitle, checked = checked, onToggle = onToggle, modifier = modifier, enabled = enabled)
}

@Composable
private fun NtAction(
    title: String, subtitle: String?, onClick: () -> Unit, modifier: Modifier = Modifier,
    value: String? = null, enabled: Boolean = true, leadingIcon: androidx.compose.ui.graphics.vector.ImageVector? = null,
) {
    if (LocalNtDrawer.current) MuiActionRow(title, subtitle, onClick, modifier, value, enabled, leadingIcon)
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
    val section = stringResource(R.string.media_videos_enabled)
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
                        "On your phone or computer, go to ${state.url} and enter:", size = 14, dim = true,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                    NtText(
                        state.code.orEmpty(), size = 34, bold = true,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
                    )
                    NtAction(
                        title = "Cancel",
                        subtitle = "Waiting for you to approve on your other device",
                        onClick = viewModel::cancelSignIn,
                        modifier = first
                    )
                }
                state.signedIn -> {
                    NtAction(
                        title = "Signed in",
                        subtitle = state.accountName ?: "Your YouTube account is connected",
                        onClick = {},
                        enabled = false
                    )
                    NtAction(
                        title = "Sign out",
                        subtitle = "Removes the account from this device",
                        onClick = viewModel::signOut,
                        leadingIcon = Icons.Default.Logout,
                        modifier = first
                    )
                }
                else -> {
                    NtAction(
                        title = "Sign in",
                        subtitle = state.error ?: "Get a code to enter at youtube.com/activate",
                        onClick = viewModel::startSignIn,
                        leadingIcon = Icons.Default.Login,
                        modifier = first
                    )
                }
            }
        }

        NtGroup(title = stringResource(R.string.nutube_settings_header)) {
            NtToggle(
                title = "Continue watching on Home",
                subtitle = "Show unfinished videos in a separate row for this profile",
                checked = homeRow,
                onToggle = {
                    homeRow = !homeRow
                    YouTubeSettings.setContinueWatchingOnHome(context, homeRow)
                }
            )
            NtToggle(
                title = "Clock",
                subtitle = "Show the time in the $section header",
                checked = clockOn,
                onToggle = {
                    clockOn = !clockOn
                    YouTubeSettings.setShowClock(context, clockOn)
                }
            )
        }

        NtGroup(title = stringResource(R.string.nutube_settings_playback)) {
            NtToggle(
                title = "Thumbnail previews with sound",
                subtitle = "Play a preview when you pause on a thumbnail",
                checked = videoPreviews,
                onToggle = {
                    videoPreviews = !videoPreviews
                    YouTubeSettings.setVideoPreviews(context, videoPreviews)
                }
            )
            NtToggle(
                title = "Automatically select subtitles",
                subtitle = "Use your preferred subtitles when available",
                checked = autoSubtitles,
                onToggle = {
                    autoSubtitles = !autoSubtitles
                    YouTubeSettings.setAutoSubtitles(context, autoSubtitles)
                }
            )
            NtAction(
                title = "Content region",
                subtitle = "The country whose videos show in News and Live. Automatic follows this device.",
                value = contentRegionLabel(contentRegion),
                onClick = { showContentRegion = true }
            )
            NtAction(
                title = "Posters per row",
                subtitle = "How many videos fit across $section rows and grids",
                value = "$posterColumns",
                onClick = {
                    posterColumns = if (posterColumns >= 5) 3 else posterColumns + 1
                    YouTubeSettings.setPosterColumns(context, posterColumns)
                }
            )
            NtToggle(
                title = "Autoplay next video",
                subtitle = "When a video ends, play a related video, or the next one in the list",
                checked = autoplay,
                onToggle = {
                    autoplay = !autoplay
                    YouTubeSettings.setAutoplayNext(context, autoplay)
                }
            )
            NtAction(
                title = "Device compatibility",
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
                title = "Video format",
                subtitle = if (YouTubeSettings.compatibilityActive(context))
                    "Auto uses H.264 on this device for smoother playback. Pick H.264 if video stutters."
                else "Auto prefers VP9, then H.264, and leaves AV1 for last. Pick H.264 if video stutters.",
                value = YouTubeSettings.codecLabel(codec),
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
                            "Compatibility mode off for full codec quality",
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                }
            )
            NtAction(
                title = "Default quality",
                subtitle = if (quality <= 0 && YouTubeSettings.compatibilityActive(context))
                    "Auto currently starts at ${YouTubeSettings.compatibilityMaxHeight(context)}p on this device. You can still change it in the player."
                else "The video size to start at. You can still change it in the player.",
                value = YouTubeSettings.qualityLabel(quality),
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
                                "Compatibility mode off for higher quality",
                                Toast.LENGTH_SHORT,
                            ).show()
                        before == "off" && compatibility == "auto" && quality <= 0 ->
                            Toast.makeText(
                                context,
                                "Compatibility mode back on Automatic",
                                Toast.LENGTH_SHORT,
                            ).show()
                    }
                }
            )
            NtAction(
                title = "Volume offset",
                subtitle = "Makes $section quieter or louder than the other sections. Negative is quieter.",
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
            subtitle = "Community-written titles and thumbnails in place of clickbait. Takes effect the next time a page loads."
        ) {
            NtToggle(
                title = "Better titles",
                subtitle = "Plain titles where the community has written one",
                checked = deTitles,
                onToggle = {
                    deTitles = !deTitles
                    YouTubeSettings.setDeArrowTitles(context, deTitles)
                }
            )
            NtToggle(
                title = "Better thumbnails",
                subtitle = "Thumbnails picked from the video itself",
                checked = deThumbs,
                onToggle = {
                    deThumbs = !deThumbs
                    YouTubeSettings.setDeArrowThumbnails(context, deThumbs)
                }
            )
        }

        NtGroup(
            title = stringResource(R.string.nutube_settings_feeds),
            subtitle = "Leave things out of the $section page. History always shows everything you've watched."
        ) {
            NtToggle(
                title = "Hide Shorts",
                subtitle = "Short vertical videos",
                checked = hideShorts,
                onToggle = {
                    hideShorts = !hideShorts
                    YouTubeSettings.setHideShorts(context, hideShorts)
                }
            )
            NtToggle(
                title = "Hide watched videos",
                subtitle = "Videos you've mostly watched, on this device or on your account",
                checked = hideWatched,
                onToggle = {
                    hideWatched = !hideWatched
                    YouTubeSettings.setHideWatched(context, hideWatched)
                }
            )
            NtToggle(
                title = "Hide upcoming videos",
                subtitle = "Premieres and streams that haven't started, which can't be played yet",
                checked = hideUpcoming,
                onToggle = {
                    hideUpcoming = !hideUpcoming
                    YouTubeSettings.setHideUpcoming(context, hideUpcoming)
                }
            )
        }

        NtGroup(
            title = "Hidden words and channels",
            subtitle = "Videos with these words in the title or channel name, and these channels, stay off the $section page"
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
                    label = { Text("Type a word or phrase, then press Done") },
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
                    subtitle = "Press OK to stop hiding this word",
                    onClick = {
                        YouTubeSettings.removeHiddenKeyword(context, word)
                        hiddenWords = YouTubeSettings.hiddenKeywords(context)
                    }
                )
            }
            hiddenChannels.forEach { (id, name) ->
                NtAction(
                    title = name,
                    subtitle = "Hidden channel. Press OK to show it again",
                    onClick = {
                        YouTubeSettings.unhideChannel(context, id)
                        hiddenChannels = YouTubeSettings.hiddenChannels(context)
                    }
                )
            }
            if (hiddenWords.isEmpty() && hiddenChannels.isEmpty()) {
                NtText(
                    "Nothing hidden yet. Hide a channel from the $section panel in the player.", size = 13, dim = true,
                    modifier = Modifier.padding(vertical = 8.dp)
                )
            }
        }

        NtGroup(
            title = stringResource(R.string.nutube_settings_tabs),
            subtitle = "Choose which tabs show along the top of the $section page"
        ) {
            NtToggle(
                title = "Open on the last tab used",
                subtitle = "Off: the page always opens on the first tab",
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
            tabOrder.filter { !reordering }.forEach { tab ->
                val shown = tab.name !in hiddenTabs
                val onlyOneLeft = shown && YtTab.entries.count { it.name !in hiddenTabs } <= 1
                NtToggle(
                    title = stringResource(tab.titleRes),
                    subtitle = when {
                        onlyOneLeft -> "At least one tab has to stay on"
                        tab.needsSignIn -> "Needs a signed-in account"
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

        NtGroup(
            title = stringResource(R.string.nutube_settings_sponsorblock),
            subtitle = "Skips parts of videos that viewers have marked, such as sponsor reads"
        ) {
            NtToggle(
                title = "Skip marked segments",
                subtitle = "Jumps past them and shows what was skipped",
                checked = sponsorOn,
                onToggle = {
                    sponsorOn = !sponsorOn
                    YouTubeSettings.setSponsorBlockEnabled(context, sponsorOn)
                }
            )
            if (sponsorOn) {
                NtToggle(
                    title = "Ask before skipping",
                    subtitle = "Shows a card when a marked part starts; press OK to skip it",
                    checked = sponsorAsk,
                    onToggle = {
                        sponsorAsk = !sponsorAsk
                        YouTubeSettings.setSponsorAsk(context, sponsorAsk)
                    }
                )
                NtToggle(
                    title = "Show a notice when skipping",
                    subtitle = "A short message such as \"Skipped: Sponsor\"",
                    checked = sponsorNotice,
                    onToggle = {
                        sponsorNotice = !sponsorNotice
                        YouTubeSettings.setSponsorNotice(context, sponsorNotice)
                    }
                )
            }
            if (sponsorOn) {
                YouTubeSettings.sponsorCategories.forEach { (key, label) ->
                    NtToggle(
                        title = label,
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

        // Where videos are saved and their quality: Settings › Downloads.
    }

    if (showContentRegion) {
        SettingsSingleChoiceDialog(
            title = "Content region",
            subtitle = "Which country's videos appear in News and Live",
            options = contentRegionChoices(),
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

private fun contentRegionChoices(): List<SettingsPickerOption<String>> =
    (listOf(SettingsPickerOption("", "Automatic (device)")) +
        Locale.getISOCountries()
            .map { code ->
                SettingsPickerOption(code, runCatching {
                    Locale.Builder().setRegion(code).build().getDisplayCountry(Locale.getDefault())
                }.getOrNull()?.takeIf { it.isNotBlank() } ?: code)
            })
        .sortedBy { it.title }

private fun contentRegionLabel(region: String): String =
    if (region.isBlank()) "Automatic"
    else runCatching {
        Locale.Builder().setRegion(region).build().getDisplayCountry(Locale.getDefault())
    }.getOrNull()?.takeIf { it.isNotBlank() } ?: region
