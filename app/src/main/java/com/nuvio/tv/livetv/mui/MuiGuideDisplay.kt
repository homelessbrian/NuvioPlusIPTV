@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.nuvio.tv.livetv.mui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nuvio.tv.R
import com.nuvio.tv.livetv.model.GuideChannelFilters
import com.nuvio.tv.livetv.model.GuideChannelLanguages
import com.nuvio.tv.livetv.model.GuideListings
import com.nuvio.tv.livetv.ui.guideLanguageLabel
import com.nuvio.tv.livetv.ui.BarPart
import com.nuvio.tv.livetv.ui.GuideBackdrops
import com.nuvio.tv.livetv.ui.GuideInfoPart
import com.nuvio.tv.livetv.ui.LiveTvViewModel
import kotlinx.coroutines.delay

/** One switch: its name, an optional note, and a small switch that shows the accent when it is on. */
@Composable
private fun SwitchTile(label: String, note: String?, on: Boolean, modifier: Modifier, requester: FocusRequester? = null, onClick: () -> Unit) {
    MuiFocusBox(modifier, shape = RoundedCornerShape(14.dp), scale = 1f, ring = false, requester = requester, fill = Mui.Focus, onClick = onClick) { _ ->
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Mui.Raised.copy(alpha = 0.7f)).padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                MuiText(label, size = 15, weight = FontWeight.SemiBold)
                if (note != null) MuiText(note, size = 11, color = Mui.Dim)
            }
            Spacer(Modifier.width(8.dp))
            Box(Modifier.width(38.dp).height(22.dp).clip(RoundedCornerShape(50)).background(if (on) Mui.accent else Mui.Track)) {
                Box(
                    Modifier.padding(2.dp).size(18.dp).clip(CircleShape).background(if (on) Mui.onAccent else Mui.Dim)
                        .align(if (on) Alignment.CenterEnd else Alignment.CenterStart)
                )
            }
        }
    }
}

/** A tile that shows its current choice as text; OK steps to the next choice. */
@Composable
private fun ValueTile(label: String, value: String, modifier: Modifier, onClick: () -> Unit) {
    MuiFocusBox(modifier, shape = RoundedCornerShape(14.dp), scale = 1f, ring = false, fill = Mui.Focus, onClick = onClick) { _ ->
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Mui.Raised.copy(alpha = 0.7f)).padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MuiText(label, size = 15, weight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            if (value.isNotEmpty()) MuiText(value, size = 14, color = Mui.Dim)
        }
    }
}

@Composable
private fun Heading(text: String) {
    MuiText(text.uppercase(), size = 12, weight = FontWeight.Bold, color = Mui.Dim, modifier = Modifier.padding(start = 6.dp, top = 14.dp, bottom = 6.dp))
}

/**
 * "Guide display": what the guide's info panel shows (INFO PANEL) and how the top of the guide looks (LAYOUT). Each switch
 * writes the same Live TV setting as the classic guide's gear panel, so the two always agree.
 */
@Composable
internal fun MuiGuideDisplayPanel(vm: LiveTvViewModel, onClose: () -> Unit, onSettings: () -> Unit = {}) {
    val settings by vm.settings.collectAsState()
    val hidden = BarPart.parse(settings.guideInfoHidden)
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(60); runCatching { first.requestFocus() } }
    fun flip(key: String) = vm.updateSettings {
        val cur = BarPart.parse(it.guideInfoHidden)
        it.copy(guideInfoHidden = BarPart.join(if (key in cur) cur - key else cur + key))
    }
    @Composable
    fun part(m: Modifier, key: String, title: String, note: String? = null) = SwitchTile(title, note, key !in hidden, m) { flip(key) }
    @Composable
    fun two(a: @Composable (Modifier) -> Unit, b: @Composable (Modifier) -> Unit) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
            a(Modifier.weight(1f)); b(Modifier.weight(1f))
        }
    }
    MuiSidePanel(title = "Guide display", subtitle = "The guide changes as you go", onClose = onClose, width = 600.dp) {
        Heading("Info panel")
        two({ m -> SwitchTile("Show info panel", "Off hides all of it", settings.showProgramDetails, m, requester = first) { vm.updateSettings { it.copy(showProgramDetails = !it.showProgramDetails) } } },
            { m -> SwitchTile("Poster", "Off: channel logo", settings.showPosters, m) { vm.updateSettings { it.copy(showPosters = !it.showPosters) } } })
        two({ m -> part(m, GuideInfoPart.CHANNEL, "Channel name & logo") }, { m -> part(m, GuideInfoPart.TAGS, "Tags", "Live, catch-up") })
        two({ m -> part(m, GuideInfoPart.TITLE, "Show title") }, { m -> part(m, GuideInfoPart.TIME, "Start – end time") })
        two({ m -> part(m, GuideInfoPart.LEFT, "Time left") },
            { m -> SwitchTile("Episode number", null, settings.showEpisodeNumbers, m) { vm.updateSettings { it.copy(showEpisodeNumbers = !it.showEpisodeNumbers) } } })
        two({ m -> part(m, GuideInfoPart.CATEGORY, "Category") },
            { m -> SwitchTile("Playlist name", null, settings.showPlaylistInInfo, m) { vm.updateSettings { it.copy(showPlaylistInInfo = !it.showPlaylistInInfo) } } })
        two({ m -> part(m, GuideInfoPart.PROGRESS, "Progress bar") }, { m -> part(m, GuideInfoPart.DESCRIPTION, "Description") })
        Heading("Layout")
        two({ m -> SwitchTile("Preview window", "Small live video", settings.showPreview, m) { vm.updateSettings { it.copy(showPreview = !it.showPreview) } } },
            { m -> SwitchTile("Smaller top", "More channels fit", settings.smallHeader, m) { vm.updateSettings { it.copy(smallHeader = !it.smallHeader) } } })
        val dark = when (settings.guideInfoBackground) { "darker" -> "Darker"; "solid" -> "Solid"; else -> "Standard" }
        two({ m -> SwitchTile("24-hour clock", null, settings.use24HourClock, m) { vm.updateSettings { it.copy(use24HourClock = !it.use24HourClock) } } },
            { m -> SwitchTile("Guide darkness", dark, settings.guideInfoBackground != "standard", m) {
                vm.updateSettings { it.copy(guideInfoBackground = when (it.guideInfoBackground) { "standard" -> "darker"; "darker" -> "solid"; else -> "standard" }) }
            } })
        SwitchTile("Background color", androidx.compose.ui.res.stringResource(GuideBackdrops.label(settings.guideBackdrop)), settings.guideBackdrop != "auto", Modifier.fillMaxWidth()) {
            vm.updateSettings { it.copy(guideBackdrop = GuideBackdrops.next(it.guideBackdrop)) }
        }
        // Channel filters (the board's second section): same choices and saved settings as the classic ⚙ menu.
        val session = vm.guideFilterSession
        val filters by session.selection.collectAsState()
        val languages by session.languages.collectAsState()
        val choices = listOf("", GuideChannelLanguages.UNKNOWN) + languages.filter { it.isNotEmpty() && it != GuideChannelLanguages.UNKNOWN }
            .sortedBy { java.util.Locale.forLanguageTag(it).displayLanguage }
        Heading(androidx.compose.ui.res.stringResource(R.string.livetv_guide_filters))
        two({ m -> ValueTile(androidx.compose.ui.res.stringResource(R.string.livetv_guide_filter_language), guideLanguageLabel(filters.language), m) {
                val at = choices.indexOf(filters.language)
                session.update(filters.copy(language = choices[(at + 1) % choices.size]))
            } },
            { m -> ValueTile(androidx.compose.ui.res.stringResource(R.string.livetv_guide_filter_listings), androidx.compose.ui.res.stringResource(when (filters.listings) {
                GuideListings.ALL -> R.string.livetv_guide_filter_all
                GuideListings.AVAILABLE -> R.string.livetv_guide_filter_has_listings
                GuideListings.MISSING -> R.string.livetv_guide_filter_no_listings
                GuideListings.PLACEHOLDER -> R.string.livetv_guide_filter_placeholder
            }), m) {
                val all = GuideListings.entries
                session.update(filters.copy(listings = all[(all.indexOf(filters.listings) + 1) % all.size]))
            } })
        if (filters.language.isNotEmpty() && filters.language != GuideChannelLanguages.UNKNOWN) {
            SwitchTile(androidx.compose.ui.res.stringResource(R.string.livetv_guide_filter_include_unknown), null, filters.includeUnknown, Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                session.update(filters.copy(includeUnknown = !filters.includeUnknown))
            }
        }
        if (filters.active) ValueTile(androidx.compose.ui.res.stringResource(R.string.livetv_guide_filter_clear), "", Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
            session.update(GuideChannelFilters())
        }
        Spacer(Modifier.height(10.dp))
        ValueTile(androidx.compose.ui.res.stringResource(R.string.iptv_settings_guide_display_all_live_tv_settings), "›", Modifier.fillMaxWidth()) { onClose(); onSettings() }
    }
}
