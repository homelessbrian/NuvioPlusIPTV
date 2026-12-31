@file:OptIn(androidx.tv.material3.ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.ui.screens.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.settings.sharing.SharingLaunch
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.vpn.android.R as VpnR

/**
 * "Live TV & extras": the one entry in Nuvio's settings menu for everything this app adds. It lists
 * plain categories; each opens as one screen with its headings in a row. The settings themselves
 * are the existing pages, which keep their own [SettingsCategory] for search and links.
 */
internal val EXTRAS_PAGES: Set<SettingsCategory> = setOf(
    SettingsCategory.SHARING, SettingsCategory.SIDE_MENU, SettingsCategory.REMOTE_BUTTONS,
    SettingsCategory.LIVE_TV, SettingsCategory.ON_DEMAND, SettingsCategory.DOWNLOADS,
    SettingsCategory.SPORTS, SettingsCategory.MUSIC, SettingsCategory.NUTUBE,
    SettingsCategory.CALENDAR, SettingsCategory.VPN,
)

/** The menu entry that is lit while this page shows. */
internal val SettingsCategory.railCategory: SettingsCategory
    get() = if (this in EXTRAS_PAGES) SettingsCategory.EXTRAS else this

/**
 * One heading inside a category: a page, or only the [sections] of it that belong here.
 * [liveTab] is where a search result lands when it names Live TV's tab and no section.
 */
internal data class ExtrasPage(
    val category: SettingsCategory,
    @StringRes val title: Int,
    val sections: Set<String>? = null,
    val liveTab: LiveTvPage? = null,
    /** A page of its own, for settings that used to sit inside Nuvio's screens. */
    val content: (@Composable () -> Unit)? = null,
)

internal data class ExtrasGroup(@StringRes val title: Int, val pages: List<ExtrasPage>)

private fun live(@StringRes title: Int, tab: LiveTvPage, vararg sections: String) =
    ExtrasPage(SettingsCategory.LIVE_TV, title, sections.toSet(), tab)

private fun sports(@StringRes title: Int, vararg sections: String) =
    ExtrasPage(SettingsCategory.SPORTS, title, sections.toSet())

private fun moved(category: SettingsCategory, @StringRes title: Int, section: String, content: @Composable () -> Unit) =
    ExtrasPage(category, title, setOf(section), content = content)

private fun sharing(@StringRes title: Int, section: String) =
    ExtrasPage(SettingsCategory.SHARING, title, setOf(section))

internal val EXTRAS_GROUPS: List<ExtrasGroup> = listOf(
    ExtrasGroup(
        R.string.extras_channels, listOf(
            live(R.string.iptv_settings_playlists_guides, LiveTvPage.MAIN, "sources"),
            live(R.string.iptv_settings_channels, LiveTvPage.MAIN, "channels"),
            live(R.string.iptv_settings_groups, LiveTvPage.MAIN, "groups"),
        )
    ),
    ExtrasGroup(
        R.string.extras_guide, listOf(
            live(R.string.iptv_settings_guide_layout, LiveTvPage.GUIDE, "layout"),
            live(R.string.iptv_settings_guide_listings, LiveTvPage.GUIDE, "listings"),
            live(R.string.iptv_settings_reminders, LiveTvPage.GUIDE, "reminders"),
        )
    ),
    ExtrasGroup(
        R.string.extras_watching, listOf(
            live(R.string.extras_changing_channels, LiveTvPage.PLAYBACK, "watching"),
            live(R.string.iptv_settings_picture_sound, LiveTvPage.PLAYBACK, "picture"),
            ExtrasPage(SettingsCategory.REMOTE_BUTTONS, R.string.remote_buttons_title),
        )
    ),
    ExtrasGroup(
        R.string.iptv_settings_sports, listOf(
            sports(R.string.iptv_sports_your_teams, "teams"),
            sports(R.string.livetv_backups_watching, "watching"),
            sports(R.string.iptv_sports_reminders, "reminders"),
            sports(R.string.home_rows_channels_title, "channels"),
            sports(R.string.extras_replays, "replays", "about"),
        )
    ),
    ExtrasGroup(
        R.string.extras_movies, listOf(
            live(R.string.iptv_settings_on_demand, LiveTvPage.ON_DEMAND, "on_demand", "on_demand_more").copy(category = SettingsCategory.ON_DEMAND),
            moved(SettingsCategory.ON_DEMAND, R.string.extras_sources, "sources") { SourcesSettingsPage() },
            moved(SettingsCategory.ON_DEMAND, R.string.playback_section_seek_thumbnails, "seek_thumbnails") { SeekThumbnailSettingsPage() },
            moved(SettingsCategory.ON_DEMAND, R.string.watch_stats_title, "watch_stats") { WatchStatsSettingsPage() },
        )
    ),
    ExtrasGroup(
        R.string.extras_recordings, listOf(
            live(R.string.iptv_settings_recordings, LiveTvPage.RECORDINGS, "recordings"),
            ExtrasPage(SettingsCategory.DOWNLOADS, R.string.dls_title),
        )
    ),
    ExtrasGroup(
        R.string.extras_media, listOf(
            ExtrasPage(SettingsCategory.MUSIC, R.string.media_music_enabled),
            ExtrasPage(SettingsCategory.NUTUBE, R.string.media_videos_enabled),
        )
    ),
    ExtrasGroup(
        R.string.extras_home, listOf(
            ExtrasPage(SettingsCategory.SIDE_MENU, R.string.iptv_settings_menu_and_features),
            live(R.string.extras_when_live_opens, LiveTvPage.PLAYBACK, "opens"),
            live(R.string.extras_live_in_nuvio, LiveTvPage.INTEGRATION, "home_preview", "nuvio", "search_streams"),
            live(R.string.extras_clock, LiveTvPage.PLAYBACK, "clock"),
            ExtrasPage(SettingsCategory.CALENDAR, R.string.calendar_title),
        )
    ),
    ExtrasGroup(R.string.extras_parental, listOf(live(R.string.extras_parental, LiveTvPage.MAIN, "parental"))),
    ExtrasGroup(
        R.string.extras_internet, listOf(
            ExtrasPage(SettingsCategory.VPN, VpnR.string.vpn_profiles_title),
            live(R.string.extras_connection_help, LiveTvPage.MAIN, "connection", "help"),
            moved(SettingsCategory.LIVE_TV, R.string.tv_setup_title, "tv_setup") { TvSetupSettingsPage() },
            moved(SettingsCategory.LIVE_TV, R.string.extras_webhooks, "webhooks") { WebhookSettingsPage() },
        )
    ),
    ExtrasGroup(
        R.string.extras_sync, listOf(
            sharing(R.string.sharing_section_profiles, SharingSections.PROFILES),
            sharing(R.string.extras_sync_heading, SharingSections.SYNC),
            sharing(R.string.sharing_section_backups, SharingSections.BACKUPS),
        )
    ),
)

/** The categories with only the pages this profile and build have. */
internal fun extrasGroups(available: Set<SettingsCategory>): List<ExtrasGroup> =
    EXTRAS_GROUPS.map { group -> group.copy(pages = group.pages.filter { it.category in available }) }
        .filter { it.pages.isNotEmpty() }

/**
 * The category and heading to show for a page opened from the list, from a search result or from a
 * link elsewhere. A result's section decides first, then the category last opened, then its tab.
 */
internal fun extrasPlace(
    groups: List<ExtrasGroup>,
    category: SettingsCategory,
    destination: SettingsSearchDestination?,
    lastGroup: Int,
): Pair<ExtrasGroup, Int>? {
    val all = groups.flatMap { group -> group.pages.indices.map { group to it } }
        .filter { (group, i) -> group.pages[i].category == category }
    fun page(place: Pair<ExtrasGroup, Int>) = place.first.pages[place.second]
    return all.firstOrNull { destination?.section != null && page(it).sections?.contains(destination.section) == true }
        ?: all.firstOrNull { destination == null && it.first.title == lastGroup }
        ?: all.firstOrNull { destination?.livePage != null && page(it).liveTab == destination.livePage }
        ?: all.firstOrNull()
}

/** True while a page shows below its category's title, so it leaves its own title off. */
internal val LocalExtrasEmbedded = compositionLocalOf { false }

/** The sections of the page that belong under the heading being shown; null shows the whole page. */
internal val LocalExtrasSections = compositionLocalOf<Set<String>?> { null }

/** True while a category shows its headings: the first heading takes the highlight, not a setting. */
internal val LocalExtrasHeadings = compositionLocalOf { false }

/** A page sets this while it shows a screen of its own, with its own title and headings. */
internal val LocalExtrasOwnPage = compositionLocalOf<MutableState<Boolean>?> { null }

/**
 * The requester a settings page may put on its first row. Under headings the page gets none, since
 * the same requester on a row and on the first heading would let the row take the highlight.
 */
@Composable
internal fun FocusRequester?.unlessHeadings(): FocusRequester? = if (LocalExtrasHeadings.current) null else this

/** What the list remembers, so Back returns to the category it was opened from. */
internal class ExtrasHubState {
    var lastGroup: Int = 0
}

@Composable
internal fun ExtrasHubContent(
    state: ExtrasHubState,
    available: Set<SettingsCategory>,
    initialFocusRequester: FocusRequester?,
    /** Rows after the categories, where the list stands on its own (the guide's Live TV settings). */
    footer: (@Composable () -> Unit)? = null,
    onOpen: (SettingsCategory) -> Unit,
) {
    val groups = extrasGroups(available)
    val last = groups.indexOfFirst { it.title == state.lastGroup }.coerceAtLeast(0)
    val list = rememberLazyListState(initialFirstVisibleItemIndex = remember { (last - 2).coerceAtLeast(0) })
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)) {
        SettingsDetailHeader(title = stringResource(R.string.extras_title), subtitle = stringResource(R.string.extras_subtitle))
        LazyColumn(
            state = list,
            modifier = Modifier.fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xs),
        ) {
            itemsIndexed(groups, key = { _, group -> group.title }) { index, group ->
                SettingsActionRow(
                    title = stringResource(group.title),
                    subtitle = null,
                    modifier = if (index == last && initialFocusRequester != null) Modifier.focusRequester(initialFocusRequester) else Modifier,
                    trailingIcon = Icons.Default.ChevronRight,
                    onClick = {
                        state.lastGroup = group.title
                        onOpen(group.pages.first().category)
                    },
                )
            }
            if (footer != null) item(key = "footer") { footer() }
        }
    }
}

/**
 * Shows [opened]. A page that belongs to "Live TV & extras" is drawn as its category: the title,
 * the headings in a row, and the settings of the heading picked. [page] draws one settings page.
 */
@Composable
internal fun ExtrasPaneHost(
    opened: SettingsCategory,
    state: ExtrasHubState,
    available: Set<SettingsCategory>,
    first: FocusRequester?,
    page: @Composable (SettingsCategory) -> Unit,
) {
    // A search that finds no row to land on is dropped after a moment; the heading it opened stays.
    val current = LocalSettingsSearchJump.current
    val asked = remember(opened) { arrayOfNulls<SettingsSearchJump>(1) }
    if (current != null) asked[0] = current
    val jump = asked[0]
    val place = if (opened in EXTRAS_PAGES) {
        remember(opened, jump, available) {
            // A link into Profiles & Sync says which part it wants.
            val destination = jump?.destination ?: SharingLaunch.pending.value?.takeIf { opened == SettingsCategory.SHARING }?.let {
                val section = if (it == SharingLaunch.Mode.COPY) SharingSections.PROFILES else SharingSections.SYNC
                SettingsSearchDestination(opened, section)
            }
            extrasPlace(extrasGroups(available), opened, destination, state.lastGroup)
        }
    } else null
    if (place == null) {
        page(opened)
        return
    }
    val (group, start) = place
    SideEffect { state.lastGroup = group.title }
    var selected by remember(place) { mutableIntStateOf(start) }
    val heading = group.pages.getOrElse(selected) { group.pages.first() }
    val headings = group.pages.size > 1
    val ownPage = remember(place) { mutableStateOf(false) }
    val below = remember { FocusRequester() }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)) {
        if (!ownPage.value) SettingsDetailHeader(title = stringResource(group.title), subtitle = "")
        if (headings && !ownPage.value) HeadingRow(group.pages, selected, first, below) { selected = it }
        Box(
            Modifier.fillMaxWidth().weight(1f)
                .then(if (!headings && first != null) Modifier.focusRequester(first).focusGroup() else Modifier)
                .then(if (headings) Modifier.focusRequester(below).focusGroup() else Modifier)
        ) {
            key(heading) {
                CompositionLocalProvider(
                    LocalExtrasEmbedded provides true,
                    LocalExtrasSections provides heading.sections,
                    LocalExtrasHeadings provides headings,
                    LocalExtrasOwnPage provides ownPage,
                ) {
                    val own = heading.content
                    if (own != null) own() else page(heading.category)
                }
            }
        }
    }
}

/** The category's headings; moving onto one shows it. Long translations scroll sideways. */
@Composable
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
internal fun HeadingRow(
    pages: List<ExtrasPage>,
    selected: Int,
    first: FocusRequester?,
    /** The settings under the headings: Down goes to the first of them, not to whatever is nearest. */
    below: FocusRequester,
    onSelect: (Int) -> Unit,
) {
    // Coming up from the settings below lands on the heading you're on, not whichever is nearest.
    var rowHasFocus by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .onFocusChanged { rowHasFocus = it.hasFocus }
            .focusGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        pages.forEachIndexed { index, page ->
            var focused by remember { mutableStateOf(false) }
            val on = index == selected
            Text(
                stringResource(page.title),
                color = if (focused) NuvioTheme.colors.OnSecondary else if (on) NuvioTheme.colors.TextPrimary else NuvioTheme.colors.TextSecondary,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                modifier = Modifier
                    .then(if (on && first != null) Modifier.focusRequester(first) else Modifier)
                    .focusProperties {
                        canFocus = on || rowHasFocus
                        down = below
                    }
                    .clip(RoundedCornerShape(50))
                    .background(
                        when {
                            focused -> NuvioTheme.colors.Secondary
                            on -> Color.White.copy(alpha = 0.14f)
                            else -> Color.White.copy(alpha = 0.06f)
                        }
                    )
                    .onFocusChanged { focused = it.isFocused; if (it.isFocused) onSelect(index) }
                    .clickable { onSelect(index) }
                    .padding(horizontal = 18.dp, vertical = 9.dp),
            )
        }
    }
}
