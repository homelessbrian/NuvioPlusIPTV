@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.nuvio.tv.livetv.mui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nuvio.tv.R
import com.nuvio.tv.livetv.model.GuideChannelFilters
import com.nuvio.tv.livetv.model.GuideChannelLanguages
import com.nuvio.tv.livetv.model.GuideListings
import com.nuvio.tv.livetv.model.GuideRowCounts
import com.nuvio.tv.livetv.model.GuideTimeSlots
import com.nuvio.tv.livetv.model.OpenGroup
import com.nuvio.tv.livetv.ui.guideLanguageLabel
import com.nuvio.tv.livetv.ui.guideListingsLabel
import com.nuvio.tv.livetv.ui.BarPart
import com.nuvio.tv.livetv.ui.GuideBackdrops
import com.nuvio.tv.livetv.ui.GuideInfoPart
import com.nuvio.tv.livetv.ui.LiveTvViewModel
import kotlinx.coroutines.delay

/** One switch (board 39–41): its name, an optional note under it, and a small switch in the accent colour when on. */
@Composable
private fun SwitchTile(label: String, note: String?, on: Boolean, modifier: Modifier, requester: FocusRequester? = null, onClick: () -> Unit) {
    MuiFocusBox(modifier, shape = RoundedCornerShape(12.dp), scale = 1f, requester = requester, fill = Mui.Focus, onClick = onClick) { _ ->
        Row(
            Modifier.fillMaxWidth().height(58.dp).clip(RoundedCornerShape(12.dp)).background(Mui.Raised.copy(alpha = 0.7f)).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                MuiText(label, size = 14, weight = FontWeight.SemiBold)
                if (note != null) MuiText(note, size = 12, color = Mui.Dim)
            }
            Spacer(Modifier.width(8.dp))
            Box(Modifier.width(40.dp).height(22.dp).clip(RoundedCornerShape(50)).background(if (on) Mui.accent else Mui.Track)) {
                Box(
                    Modifier.padding(3.dp).size(16.dp).clip(CircleShape).background(if (on) Mui.onAccent else Mui.Text)
                        .align(if (on) Alignment.CenterEnd else Alignment.CenterStart)
                )
            }
        }
    }
}

/** A tile that shows its current choice ("Guide ›"); OK steps to the next choice or opens what it names. */
@Composable
private fun ValueTile(label: String, value: String, modifier: Modifier, requester: FocusRequester? = null, note: String? = null, onClick: () -> Unit) {
    MuiFocusBox(modifier, shape = RoundedCornerShape(12.dp), scale = 1f, requester = requester, fill = Mui.Focus, onClick = onClick) { _ ->
        Row(
            Modifier.fillMaxWidth().height(58.dp).clip(RoundedCornerShape(12.dp)).background(Mui.Raised.copy(alpha = 0.7f)).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                MuiText(label, size = 14, weight = FontWeight.SemiBold)
                if (note != null) MuiText(note, size = 12, color = Mui.Dim)
            }
            MuiText("$value ›", size = 13, weight = FontWeight.Bold, color = Mui.Text.copy(alpha = 0.85f), modifier = Modifier.padding(start = 8.dp))
        }
    }
}

// Guide filter dropdown contributed by ghbarker (2026) for Nuvio + IPTV.
// https://github.com/homelessbrian/NuvioPlusIPTV/pull/379
@Composable
private fun <T> FilterDropdown(
    label: String,
    selected: T,
    choices: List<T>,
    nameOf: @Composable (T) -> String,
    modifier: Modifier,
    note: String? = null,
    onSelect: (T) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    var restoreFocus by remember { mutableStateOf(false) }
    var anchorWidth by remember { mutableIntStateOf(0) }
    val anchor = remember { FocusRequester() }
    val selectedItem = remember { FocusRequester() }
    fun close() {
        restoreFocus = true
        expanded = false
    }
    LaunchedEffect(expanded) {
        if (!expanded && restoreFocus) {
            delay(100)
            runCatching { anchor.requestFocus() }
            restoreFocus = false
        }
    }
    Box(modifier.onSizeChanged { anchorWidth = it.width }) {
        ValueTile(label, nameOf(selected), Modifier.fillMaxWidth(), requester = anchor, note = note) { expanded = true }
        val guideDensity = LocalDensity.current
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = ::close,
            // Popup content can have a different density from the scaled TV guide.
            // Keep the anchor width in pixels and use the guide scale for each option.
            modifier = Modifier.layout { measurable, constraints ->
                val width = anchorWidth.coerceIn(constraints.minWidth, constraints.maxWidth)
                val child = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
                layout(width, child.height) { child.placeRelative(0, 0) }
            }.heightIn(max = 300.dp),
            containerColor = Mui.Card,
            shape = RoundedCornerShape(14.dp),
        ) {
            LaunchedEffect(Unit) {
                repeat(4) {
                    withFrameNanos { }
                    if (runCatching { selectedItem.requestFocus() }.getOrDefault(false)) return@LaunchedEffect
                }
            }
            androidx.compose.runtime.CompositionLocalProvider(LocalDensity provides guideDensity) {
                choices.forEach { choice ->
                    val checked = choice == selected
                    MuiFocusBox(
                        Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 3.dp).height(42.dp),
                        shape = RoundedCornerShape(8.dp),
                        scale = 1f,
                        requester = selectedItem.takeIf { checked },
                        fill = Mui.Focus,
                        onClick = { onSelect(choice); close() },
                    ) {
                        Row(
                            Modifier.fillMaxSize().padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            MuiText(nameOf(choice), size = 15, maxLines = 1, modifier = Modifier.weight(1f))
                            if (checked) MuiText("✓", size = 15, color = Mui.accent)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Heading(text: String, note: String? = null) {
    Row(Modifier.padding(start = 2.dp, top = 12.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        MuiText(text.uppercase(), size = 12, weight = FontWeight.Bold, color = Mui.Dim)
        if (note != null) MuiText(" · $note", size = 12, color = Mui.Dim.copy(alpha = 0.8f))
    }
}

@Composable
private fun Two(a: @Composable (Modifier) -> Unit, b: (@Composable (Modifier) -> Unit)? = null) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        a(Modifier.weight(1f))
        if (b != null) b(Modifier.weight(1f)) else Spacer(Modifier.weight(1f))
    }
}

/** Which page of the Live TV display panel is shown. */
internal enum class MuiDisplayTab { GROUPS, GUIDE, LOOK }

/**
 * "Live TV display" (boards 39–41): replaces Guide display, opened from the ⚙ menu on both tabs. Three pages:
 * Groups & channels, Guide, Look & filters, with "Starting page" and "Starting group" at the top of the first two.
 * Every switch writes the Live TV setting that already exists (same saved value, synced, shared with the classic
 * look and Settings › Live TV), so the two looks always agree. Changes show behind the panel straight away.
 */
@Composable
internal fun MuiGuideDisplayPanel(
    vm: LiveTvViewModel,
    onClose: () -> Unit,
    onSettings: () -> Unit = {},
    startTab: MuiDisplayTab = MuiDisplayTab.GUIDE,
) {
    val settings by vm.settings.collectAsState()
    val hidden = BarPart.parse(settings.guideInfoHidden)
    val limited = com.nuvio.tv.settings.sharing.rememberLimitedNote()
    var tab by remember { mutableStateOf(startTab) }
    // A page inside a page: Built-in groups, Info panel parts. Back goes up to the page first.
    var sub by remember { mutableStateOf<String?>(null) }
    val first = remember { FocusRequester() }
    val tabReqs = remember { MuiDisplayTab.entries.associateWith { FocusRequester() } }
    LaunchedEffect(Unit) { muiTakeFocus(tabReqs[tab]) }
    // Back from one of those pages lands on the tile that opened it.
    val subReqs = remember { mapOf("builtin" to FocusRequester(), "parts" to FocusRequester()) }
    var lastSub by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(sub) {
        if (sub != null) { lastSub = sub; muiTakeFocus(first) }
        else lastSub?.let { muiTakeFocus(subReqs[it]) }
    }
    fun flip(key: String) = vm.updateSettings {
        val cur = BarPart.parse(it.guideInfoHidden)
        it.copy(guideInfoHidden = BarPart.join(if (key in cur) cur - key else cur + key))
    }
    val on = stringResource(R.string.mui_disp_on)
    val off = stringResource(R.string.mui_disp_off)
    MuiSidePanel(
        title = stringResource(R.string.mui_disp_title), subtitle = stringResource(R.string.mui_disp_subtitle),
        onClose = { if (sub != null) sub = null else onClose() }, width = 620.dp,
    ) {
        when (sub) {
            "builtin" -> {
                Heading(stringResource(R.string.mui_disp_builtin))
                Two({ m -> SwitchTile(stringResource(R.string.iptv_settings_favorites), limited.with(null, "live/show_favorites_group"), settings.showFavoritesGroup, m, requester = first) { vm.updateSettings { it.copy(showFavoritesGroup = !it.showFavoritesGroup) } } },
                    { m -> SwitchTile(stringResource(R.string.mui_recents), limited.with(null, "live/show_recent_group"), settings.showRecentGroup, m) { vm.updateSettings { it.copy(showRecentGroup = !it.showRecentGroup) } } })
                Two({ m -> SwitchTile(stringResource(R.string.mui_disp_all_channels), limited.with(null, "live/show_all_group"), settings.showAllChannelsGroup, m) { vm.updateSettings { it.copy(showAllChannelsGroup = !it.showAllChannelsGroup) } } })
                return@MuiSidePanel
            }
            "parts" -> {
                Heading(stringResource(R.string.mui_disp_parts))
                @Composable
                fun part(m: Modifier, key: String, title: String, note: String? = null, req: FocusRequester? = null) =
                    SwitchTile(title, note, key !in hidden, m, requester = req) { flip(key) }
                Two({ m -> part(m, GuideInfoPart.CHANNEL, stringResource(R.string.mui_disp_part_channel), req = first) }, { m -> part(m, GuideInfoPart.TAGS, stringResource(R.string.mui_disp_part_tags), stringResource(R.string.mui_disp_part_tags_note)) })
                Two({ m -> part(m, GuideInfoPart.TITLE, stringResource(R.string.mui_disp_part_title)) }, { m -> part(m, GuideInfoPart.TIME, stringResource(R.string.mui_disp_part_time)) })
                Two({ m -> part(m, GuideInfoPart.LEFT, stringResource(R.string.mui_disp_part_left)) }, { m -> part(m, GuideInfoPart.CATEGORY, stringResource(R.string.mui_disp_part_category)) })
                Two({ m -> part(m, GuideInfoPart.PROGRESS, stringResource(R.string.mui_disp_part_progress)) }, { m -> part(m, GuideInfoPart.DESCRIPTION, stringResource(R.string.mui_disp_part_description)) })
                return@MuiSidePanel
            }
        }
        // ---- the three pages
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(bottom = 10.dp)) {
            listOf(
                MuiDisplayTab.GROUPS to stringResource(R.string.mui_disp_tab_groups),
                MuiDisplayTab.GUIDE to stringResource(R.string.mui_guide),
                MuiDisplayTab.LOOK to stringResource(R.string.mui_disp_tab_look),
            ).forEach { (t, label) ->
                MuiPill(label, selected = tab == t, requester = tabReqs[t], height = 36.dp, off = Mui.Raised, onClick = { tab = t })
            }
        }
        if (tab != MuiDisplayTab.LOOK) {
            val openTab = when (settings.openLiveTvTab) { "channels" -> stringResource(R.string.mui_channels); "last" -> stringResource(R.string.mui_set_open_tab_last); else -> stringResource(R.string.mui_guide) }
            val openGroup = when (settings.openGroup) {
                OpenGroup.LAST -> stringResource(R.string.iptv_settings_open_group_last)
                OpenGroup.FAVORITES -> stringResource(R.string.iptv_settings_favorites)
                OpenGroup.DEFAULT -> stringResource(R.string.iptv_settings_open_group_default)
            }
            Two({ m -> ValueTile(stringResource(R.string.choice_name_start_page), openTab, m, note = limited.of("live/open_live_tv_tab")) {
                    vm.updateSettings { it.copy(openLiveTvTab = com.nuvio.tv.livetv.modern.modernNext(it.openLiveTvTab, listOf("guide", "channels", "last"))) }
                } },
                { m -> ValueTile(stringResource(R.string.choice_name_start_group), openGroup, m, note = limited.of("live/open_group")) {
                    vm.updateSettings {
                        val all = OpenGroup.entries
                        val next = all[(all.indexOf(it.openGroup) + 1) % all.size]
                        it.copy(openGroup = next, rememberLastGroup = next == OpenGroup.LAST)
                    }
                } })
        }
        when (tab) {
            MuiDisplayTab.GROUPS -> {
                Heading(stringResource(R.string.mui_disp_group_list), stringResource(R.string.mui_disp_both_tabs))
                Two({ m -> SwitchTile(stringResource(R.string.mui_set_group_icons), limited.with(stringResource(R.string.mui_disp_group_icons_note), "live/group_icons"), settings.groupIcons, m) { vm.updateSettings { it.copy(groupIcons = !it.groupIcons) } } },
                    { m -> SwitchTile(stringResource(R.string.mui_disp_counts), limited.with(stringResource(R.string.mui_disp_counts_note), "live/show_group_counts"), settings.showGroupCounts, m) { vm.updateSettings { it.copy(showGroupCounts = !it.showGroupCounts) } } })
                val builtIns = listOfNotNull(
                    stringResource(R.string.iptv_settings_favorites).takeIf { settings.showFavoritesGroup },
                    stringResource(R.string.mui_recents).takeIf { settings.showRecentGroup },
                    stringResource(R.string.mui_disp_all_short).takeIf { settings.showAllChannelsGroup },
                ).joinToString(", ").ifEmpty { off }
                Two({ m -> SwitchTile(stringResource(R.string.mui_disp_by_playlist), limited.with(stringResource(R.string.mui_disp_by_playlist_note), "live/group_playlist_headings"), settings.groupPlaylistHeadings, m) { vm.updateSettings { it.copy(groupPlaylistHeadings = !it.groupPlaylistHeadings) } } },
                    { m -> ValueTile(stringResource(R.string.mui_disp_builtin), builtIns, m, requester = subReqs["builtin"]) { sub = "builtin" } })
                Heading(stringResource(R.string.mui_disp_channel_rows), stringResource(R.string.mui_disp_both_tabs))
                Two({ m -> SwitchTile(stringResource(R.string.mui_disp_numbers), limited.with(null, "live/show_channel_numbers"), settings.showChannelNumbers, m) { vm.updateSettings { it.copy(showChannelNumbers = !it.showChannelNumbers) } } },
                    { m -> SwitchTile(stringResource(R.string.mui_disp_sequential), limited.with(stringResource(R.string.mui_disp_sequential_note), "live/sequential_numbers"), settings.sequentialNumbers, m) { vm.updateSettings { it.copy(sequentialNumbers = !it.sequentialNumbers) } } })
                Two({ m -> SwitchTile(stringResource(R.string.mui_disp_logos), limited.with(null, "live/show_channel_logos"), settings.showChannelLogos, m) { vm.updateSettings { it.copy(showChannelLogos = !it.showChannelLogos) } } },
                    { m -> SwitchTile(stringResource(R.string.mui_disp_names), limited.with(stringResource(R.string.mui_disp_names_note), "live/show_channel_names"), settings.showChannelNames, m) { vm.updateSettings { it.copy(showChannelNames = !it.showChannelNames) } } })
                Two({ m -> SwitchTile(stringResource(R.string.mui_disp_two_line), limited.with(stringResource(R.string.mui_disp_two_line_note), "live/two_line_channel_names"), settings.twoLineChannelNames, m) { vm.updateSettings { it.copy(twoLineChannelNames = !it.twoLineChannelNames) } } },
                    { m -> SwitchTile(stringResource(R.string.mui_disp_quality), limited.with(stringResource(R.string.mui_disp_quality_note), "live/show_quality_badges"), settings.showQualityBadges, m) { vm.updateSettings { it.copy(showQualityBadges = !it.showQualityBadges) } } })
                Two({ m -> SwitchTile(stringResource(R.string.mui_guide_favorite_badge), limited.with(stringResource(R.string.mui_guide), "live/modern_guide_favorite_badge"),
                    settings.showGuideFavoriteBadge, m, onClick = vm::toggleModernGuideFavoriteBadge) },
                    { m -> SwitchTile(stringResource(R.string.mui_guide_catchup_badge), limited.with(stringResource(R.string.mui_guide), "live/modern_guide_catchup_badge"),
                        settings.showGuideCatchupBadge, m, onClick = vm::toggleModernGuideCatchupBadge) })
            }
            MuiDisplayTab.GUIDE -> {
                Heading(stringResource(R.string.mui_disp_info_panel))
                Two({ m -> SwitchTile(stringResource(R.string.mui_disp_show_info), limited.with(stringResource(R.string.mui_disp_show_info_note), "live/show_program_details"), settings.showProgramDetails, m) { vm.updateSettings { it.copy(showProgramDetails = !it.showProgramDetails) } } },
                    { m -> SwitchTile(stringResource(R.string.mui_disp_artwork), limited.with(stringResource(R.string.mui_disp_artwork_note), "live/guide_info_hidden"), BarPart.POSTER !in hidden, m) { flip(BarPart.POSTER) } })
                Two({ m -> SwitchTile(stringResource(R.string.mui_disp_24h), limited.with(null, "live/clock_24h"), settings.use24HourClock, m) { vm.updateSettings { it.copy(use24HourClock = !it.use24HourClock) } } },
                    { m -> SwitchTile(stringResource(R.string.mui_disp_poster), limited.with(stringResource(R.string.mui_disp_poster_note), "live/show_posters"), settings.showPosters, m) { vm.updateSettings { it.copy(showPosters = !it.showPosters) } } })
                val shownParts = listOf(GuideInfoPart.CHANNEL, GuideInfoPart.TAGS, GuideInfoPart.TITLE, GuideInfoPart.TIME, GuideInfoPart.LEFT,
                    GuideInfoPart.CATEGORY, GuideInfoPart.PROGRESS, GuideInfoPart.DESCRIPTION).count { it !in hidden }
                Two({ m -> SwitchTile(stringResource(R.string.mui_disp_smaller_top), limited.with(stringResource(R.string.mui_disp_smaller_top_note), "live/small_header"), settings.smallHeader, m) { vm.updateSettings { it.copy(smallHeader = !it.smallHeader) } } },
                    { m -> ValueTile(stringResource(R.string.mui_disp_parts), if (shownParts == 8) stringResource(R.string.mui_disp_all_8) else "$shownParts / 8", m, requester = subReqs["parts"]) { sub = "parts" } })
                Heading(stringResource(R.string.mui_disp_layout))
                Two({ m ->
                    FilterDropdown(
                        note = limited.of("live/guide_time_slots"),
                        label = stringResource(R.string.mui_disp_time_slots),
                        selected = settings.guideTimeSlots,
                        choices = GuideTimeSlots.choices,
                        nameOf = { slots ->
                            if (slots == GuideTimeSlots.AUTO) stringResource(R.string.iptv_settings_auto)
                            else stringResource(R.string.mui_disp_half_hour_slots, slots)
                        },
                        modifier = m,
                    ) { slots -> vm.updateSettings { it.copy(guideTimeSlots = slots) } }
                }, { m ->
                    val shown = guideRowShown(GuideRowFit.rows(settings), settings.guideRows)
                    FilterDropdown(
                        note = limited.of("live/guide_rows"),
                        label = stringResource(R.string.mui_disp_rows),
                        selected = shown,
                        choices = guideRowChoices(GuideRowFit.rows(settings), shown),
                        nameOf = { rows ->
                            if (rows == GuideRowCounts.AUTO) stringResource(R.string.iptv_settings_auto)
                            else String.format(java.util.Locale.getDefault(), "%d", rows)
                        },
                        modifier = m,
                    ) { rows ->
                        // OK on the ticked count leaves the saved one, which may be bigger than fits now.
                        if (rows != shown) vm.updateSettings { it.copy(guideRows = rows) }
                    }
                })
                Two({ m ->
                    SwitchTile(
                        stringResource(R.string.mui_disp_two_line_program_titles),
                        limited.with(stringResource(R.string.mui_disp_two_line_program_titles_note), "live/two_line_program_titles"),
                        settings.twoLineProgramTitles,
                        m,
                    ) { vm.updateSettings { it.copy(twoLineProgramTitles = !it.twoLineProgramTitles) } }
                }, { m -> SwitchTile(stringResource(R.string.mui_disp_preview), limited.with(stringResource(R.string.mui_disp_preview_note), "live/show_preview"), settings.showPreview, m) { vm.updateSettings { it.copy(showPreview = !it.showPreview) } } })
                Two({ m -> SwitchTile(stringResource(R.string.mui_disp_detailed), limited.with(stringResource(R.string.mui_disp_detailed_note), "live/detailed_guide_rows"), settings.detailedGuideRows, m) { vm.updateSettings { it.copy(detailedGuideRows = !it.detailedGuideRows) } } },
                    { m -> SwitchTile(stringResource(R.string.mui_disp_episodes), limited.with("S2 E5", "live/show_episode_numbers"), settings.showEpisodeNumbers, m) { vm.updateSettings { it.copy(showEpisodeNumbers = !it.showEpisodeNumbers) } } })
                Two({ m -> SwitchTile(stringResource(R.string.mui_disp_playlist_name), limited.with(null, "live/show_playlist_in_info"), settings.showPlaylistInInfo, m) { vm.updateSettings { it.copy(showPlaylistInInfo = !it.showPlaylistInInfo) } } })
            }
            MuiDisplayTab.LOOK -> {
                Heading(stringResource(R.string.mui_disp_look), stringResource(R.string.mui_disp_both_tabs))
                // No Darkness tile: the Modern guide always uses the open look.
                Two({ m -> ValueTile(stringResource(R.string.mui_disp_background), stringResource(GuideBackdrops.label(settings.guideBackdrop)), m, note = limited.of("live/guide_backdrop")) {
                        vm.updateSettings { it.copy(guideBackdrop = GuideBackdrops.next(it.guideBackdrop)) }
                    } })
                // Channel filters: the same choices and saved settings as the classic ⚙ menu.
                val session = vm.guideFilterSession
                val filters by session.selection.collectAsState()
                val languages by session.languages.collectAsState()
                val choices = listOf("", GuideChannelLanguages.UNKNOWN) + (languages + filters.language)
                    .filter { it.isNotEmpty() && it != GuideChannelLanguages.UNKNOWN }
                    .sortedBy { java.util.Locale.forLanguageTag(it).displayLanguage }
                Heading(stringResource(R.string.livetv_guide_filters), stringResource(R.string.mui_disp_both_tabs))
                Two({ m -> FilterDropdown(stringResource(R.string.livetv_guide_filter_language), filters.language, choices, { guideLanguageLabel(it) }, m) { choice ->
                        session.update { it.copy(language = choice) }
                    } },
                    { m -> FilterDropdown(stringResource(R.string.livetv_guide_filter_listings), filters.listings, GuideListings.entries, { guideListingsLabel(it) }, m) { choice ->
                        session.update { it.copy(listings = choice) }
                    } })
                Two({ m -> SwitchTile(stringResource(R.string.livetv_guide_filter_include_unknown), stringResource(R.string.mui_disp_unknown_note), filters.includeUnknown, m) {
                        session.update { it.copy(includeUnknown = !it.includeUnknown) }
                    } },
                    { m -> ValueTile(stringResource(R.string.livetv_guide_filter_clear), if (filters.active) on else "", m) { session.update { GuideChannelFilters() } } })
                Spacer(Modifier.height(6.dp))
                ValueTile(stringResource(R.string.iptv_settings_guide_display_all_live_tv_settings), "", Modifier.fillMaxWidth()) { onClose(); onSettings() }
            }
        }
    }
}
