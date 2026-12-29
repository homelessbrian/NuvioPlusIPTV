package com.nuvio.tv.ui.screens.settings

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.tv.livetv.calendar.CalendarEntryPoint
import com.nuvio.tv.livetv.calendar.SideMenuPages
import com.nuvio.tv.domain.model.DiscoverLocation
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.livetv.record.LiveTvNotice
import com.nuvio.tv.livetv.ui.focusedTextColor
import com.nuvio.tv.R
import com.nuvio.tv.livetv.ui.liveCellColors
import com.nuvio.tv.ui.theme.NuvioTheme
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.launch

/** One page's row in Menu & Features: a switch, or a choice when [value] is set. */
private data class PageRow(val title: String, val subtitle: String, val on: Boolean, val value: String? = null, val onClick: () -> Unit)

/**
 * Settings → Menu & Features: the one place that decides which pages are in the app (each
 * switch turns its whole feature on or off, not just its menu entry), their order in the side
 * menu, and the page the app opens on. Settings is always there, at the bottom.
 */
@Composable
fun SideMenuSettingsContent(initialFocusRequester: FocusRequester? = null) {
    val context = LocalContext.current
    val entry = remember { EntryPointAccessors.fromApplication(context.applicationContext, CalendarEntryPoint::class.java) }
    val prefs = remember { entry.liveTvPreferences() }
    val sports = remember { entry.sportsRepository() }
    val calendar = remember { entry.liveCalendarRepository() }
    val layout = remember { entry.layoutPreferences() }
    val onDemand = remember { entry.onDemandRepository() }
    val s by prefs.settings.collectAsStateWithLifecycle(initialValue = LiveTvSettings())
    val sportsSettings by sports.settings.collectAsStateWithLifecycle()
    val follows by calendar.follows.collectAsStateWithLifecycle()
    val discover by layout.discoverLocation.collectAsStateWithLifecycle(initialValue = DiscoverLocation.IN_SEARCH)
    val onDemandHas by onDemand.hasContent.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    fun update(t: (LiveTvSettings) -> LiveTvSettings) = scope.launch { prefs.updateSettings(t) }
    var dialog by remember { mutableStateOf<String?>(null) }
    val pickStartFirstNotice = stringResource(R.string.iptv_settings_pick_another_page_first)
    val menuOrderPutBackNotice = stringResource(R.string.iptv_settings_menu_order_put_back)

    val order = SideMenuPages.order(s.sideMenuOrder).filter { it != SideMenuPages.VIDEOS || com.nuvio.tv.mediaextras.VIDEOS_AVAILABLE }
    val hidden = SideMenuPages.hidden(s.sideMenuHidden)
    val startRoute = com.nuvio.tv.livetv.startup.StartPage.routeFor(s, sportsSettings.showInSidebar)
    fun move(id: String, by: Int) {
        val list = order.toMutableList()
        val i = list.indexOf(id)
        val j = i + by
        if (i < 0 || j !in list.indices) return
        list.removeAt(i)
        list.add(j, id)
        update { it.copy(sideMenuOrder = list.joinToString(",")) }
    }
    fun setHidden(id: String, off: Boolean) = update {
        val now = SideMenuPages.hidden(it.sideMenuHidden)
        it.copy(sideMenuHidden = (if (off) now + id else now - id).joinToString(","))
    }

    // What each page's row says and does.
    @Composable
    fun rowFor(id: String): PageRow = when (id) {
        SideMenuPages.HOME -> {
            val off = id in hidden && startRoute != null
            PageRow(stringResource(R.string.nav_home), if (startRoute == null) stringResource(R.string.iptv_settings_home_subtitle_open_elsewhere)
                else stringResource(R.string.iptv_settings_home_subtitle),
                !off) {
                if (!off && startRoute == null) {
                    LiveTvNotice.show(pickStartFirstNotice)
                    dialog = "start"
                } else setHidden(id, !off)
            }
        }
        SideMenuPages.SEARCH -> PageRow(stringResource(R.string.nav_search), stringResource(R.string.iptv_settings_search_subtitle), id !in hidden) { setHidden(id, id !in hidden) }
        SideMenuPages.LIBRARY -> PageRow(stringResource(R.string.nav_library), stringResource(R.string.iptv_settings_library_subtitle), id !in hidden) { setHidden(id, id !in hidden) }
        SideMenuPages.DISCOVER -> PageRow(
            stringResource(R.string.nav_discover), stringResource(R.string.iptv_settings_discover_subtitle), discover != DiscoverLocation.OFF,
            value = when (discover) { DiscoverLocation.IN_SIDEBAR -> stringResource(R.string.iptv_settings_in_the_menu); DiscoverLocation.IN_SEARCH -> stringResource(R.string.iptv_settings_inside_search); DiscoverLocation.OFF -> stringResource(R.string.iptv_settings_off) }
        ) { dialog = "discover" }
        SideMenuPages.CALENDAR -> {
            val mode = when { id in hidden -> "OFF"; s.calendarInMenu -> "ALWAYS"; else -> "BELL" }
            PageRow(
                stringResource(R.string.calendar_title),
                when (mode) {
                    "OFF" -> stringResource(R.string.iptv_settings_calendar_subtitle_off)
                    "ALWAYS" -> stringResource(R.string.iptv_settings_calendar_subtitle_always)
                    else -> stringResource(R.string.iptv_settings_calendar_subtitle_automatic)
                },
                mode != "OFF",
                value = when (mode) { "OFF" -> stringResource(R.string.iptv_settings_off); "ALWAYS" -> stringResource(R.string.iptv_settings_always_in_the_menu); else -> stringResource(R.string.iptv_settings_automatic) }
            ) { dialog = "calendar" }
        }
        SideMenuPages.LIVE_TV -> PageRow(stringResource(R.string.iptv_settings_live_tv), stringResource(R.string.iptv_settings_live_tv_subtitle), s.showInSidebar) {
            update { it.copy(showInSidebar = !it.showInSidebar) }
        }
        SideMenuPages.SPORTS -> PageRow(stringResource(R.string.iptv_settings_sports), stringResource(R.string.iptv_settings_sports_subtitle), sportsSettings.showInSidebar) {
            sports.updateSettings { it.copy(showInSidebar = !it.showInSidebar) }
        }
        SideMenuPages.ON_DEMAND -> {
            val mode = when { !s.onDemandEnabled -> "OFF"; s.onDemandInSidebar -> "ON"; else -> "NO_MENU" }
            PageRow(
                stringResource(R.string.iptv_settings_on_demand),
                when {
                    mode == "OFF" -> stringResource(R.string.iptv_settings_on_demand_subtitle_off)
                    mode == "NO_MENU" -> stringResource(R.string.iptv_settings_on_demand_subtitle_no_menu)
                    onDemandHas -> stringResource(R.string.iptv_settings_on_demand_subtitle)
                    else -> stringResource(R.string.iptv_settings_on_demand_subtitle_imported)
                },
                mode != "OFF",
                value = when (mode) { "OFF" -> stringResource(R.string.iptv_settings_off); "NO_MENU" -> stringResource(R.string.iptv_settings_off_the_menu_only); else -> stringResource(R.string.iptv_settings_on) }
            ) { dialog = "on_demand" }
        }
        SideMenuPages.RECORDINGS -> PageRow(
            stringResource(R.string.iptv_settings_recordings),
            if (s.recordingsInSidebar) stringResource(R.string.iptv_settings_recordings_subtitle)
            else stringResource(R.string.iptv_settings_recordings_subtitle_off),
            s.recordingsInSidebar
        ) { update { it.copy(recordingsInSidebar = !it.recordingsInSidebar) } }
        SideMenuPages.VIDEOS -> PageRow(
            stringResource(R.string.media_videos_enabled), stringResource(R.string.media_videos_hint), s.videosEnabled
        ) { update { it.copy(videosEnabled = !it.videosEnabled) } }
        SideMenuPages.MUSIC -> PageRow(
            stringResource(R.string.media_music_enabled), stringResource(R.string.media_music_hint), s.musicEnabled
        ) { update { it.copy(musicEnabled = !it.musicEnabled) } }
        SideMenuPages.DOWNLOADS -> PageRow(
            stringResource(R.string.iptv_od_downloads),
            if (id !in hidden) stringResource(R.string.iptv_settings_downloads_subtitle)
            else stringResource(R.string.iptv_settings_downloads_subtitle_off),
            id !in hidden
        ) { setHidden(id, id !in hidden) }
        else -> PageRow(id, "", true) {}
    }

    val startChoices = buildList {
        add("HOME" to stringResource(R.string.nav_home))
        if (s.showInSidebar) add("LIVE_TV" to stringResource(R.string.iptv_settings_live_tv))
        if (sportsSettings.showInSidebar) add("SPORTS" to stringResource(R.string.iptv_settings_sports))
        if (s.onDemandEnabled && s.onDemandInSidebar && onDemandHas) add("ON_DEMAND" to stringResource(R.string.iptv_settings_on_demand))
        if (SideMenuPages.CALENDAR !in hidden) add("CALENDAR" to stringResource(R.string.calendar_title))
        if (SideMenuPages.LIBRARY !in hidden) add("LIBRARY" to stringResource(R.string.nav_library))
        if (SideMenuPages.SEARCH !in hidden) add("SEARCH" to stringResource(R.string.nav_search))
    }
    val startLabel = if (startRoute == null) stringResource(R.string.nav_home) else startChoices.firstOrNull { it.first == s.openOn }?.second ?: stringResource(R.string.nav_home)

    val first = initialFocusRequester.unlessHeadings() ?: remember { FocusRequester() }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)) {
        SettingsDetailHeader(
            title = stringResource(R.string.iptv_settings_menu_and_features),
            subtitle = stringResource(R.string.iptv_settings_menu_and_features_subtitle)
        )
        SettingChoices {
            LazyColumn(
                state = rememberSettingsSearchListState(),
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(bottom = 18.dp),
                verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)
            ) {
                item(key = "start") {
                    SettingsGroupCard(title = stringResource(R.string.iptv_settings_when_the_app_starts)) {
                        ChoiceRow(stringResource(R.string.iptv_settings_open_the_app_on), "live/open_on") {
                            SettingsActionRow(
                                title = stringResource(R.string.iptv_settings_open_the_app_on),
                                subtitle = stringResource(R.string.iptv_settings_open_the_app_on_subtitle),
                                value = startLabel,
                                onClick = { dialog = "start" },
                                modifier = Modifier.focusRequester(first)
                            )
                        }
                    }
                }
                item(key = "pages") {
                    SettingsGroupCard(title = stringResource(R.string.iptv_settings_pages), subtitle = stringResource(R.string.iptv_settings_pages_subtitle)) {
                        // One choice for the list: which pages show, and in what order.
                        ChoicePageLine(
                            remember {
                                listOf(
                                    "live/side_menu_order", "live/side_menu_hidden", "live/show_in_sidebar",
                                    "live/on_demand_enabled", "live/on_demand_in_sidebar", "live/sports_in_sidebar",
                                    "live/recordings_in_sidebar", "live/calendar_in_menu",
                                )
                            },
                            label = R.string.choice_all_pages,
                        )
                        order.forEachIndexed { index, id ->
                            val r = rowFor(id)
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (r.value != null) {
                                    SettingsActionRow(
                                        title = r.title,
                                        subtitle = r.subtitle,
                                        value = r.value,
                                        onClick = r.onClick,
                                        modifier = Modifier.weight(1f)
                                    )
                                } else {
                                    SettingsToggleRow(
                                        title = r.title,
                                        subtitle = r.subtitle,
                                        checked = r.on,
                                        onToggle = r.onClick,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                ArrowButton(up = true, enabled = index > 0) { move(id, -1) }
                                ArrowButton(up = false, enabled = index < order.lastIndex) { move(id, 1) }
                            }
                        }
                    }
                }
                if (s.musicEnabled) item(key = "music_browsing") {
                    SettingsGroupCard(title = stringResource(R.string.media_music_enabled)) {
                        ChoiceRow(stringResource(R.string.media_music_while_browsing), "live/music_while_browsing") {
                            SettingsToggleRow(
                                title = stringResource(R.string.media_music_while_browsing),
                                subtitle = stringResource(R.string.media_browse_hint),
                                checked = s.musicWhileBrowsing,
                                onToggle = { update { it.copy(musicWhileBrowsing = !it.musicWhileBrowsing) } }
                            )
                        }
                        ChoiceRow(stringResource(R.string.media_music_background_play), "live/music_background_play") {
                            SettingsToggleRow(
                                title = stringResource(R.string.media_music_background_play),
                                subtitle = stringResource(R.string.media_music_background_play_hint),
                                checked = s.musicBackgroundPlay,
                                onToggle = { update { it.copy(musicBackgroundPlay = !it.musicBackgroundPlay) } }
                            )
                        }
                    }
                }
                item(key = "look") {
                    val topBarCtx = androidx.compose.ui.platform.LocalContext.current
                    androidx.compose.runtime.LaunchedEffect(Unit) {
                        com.nuvio.tv.ui.components.LegacyTopBarPrefs.ensureLoaded(topBarCtx)
                    }
                    val topBarEnabled by com.nuvio.tv.ui.components.LegacyTopBarPrefs.enabled.collectAsState()
                    val topBarMatchTheme by com.nuvio.tv.ui.components.LegacyTopBarPrefs.matchTheme.collectAsState()
                    SettingsGroupCard(title = stringResource(R.string.iptv_settings_how_the_menu_looks)) {
                        SettingsToggleRow(
                            title = "Floating top bar navigation",
                            subtitle = "Show the floating pill bar at the top instead of the left sidebar",
                            checked = topBarEnabled,
                            onToggle = { com.nuvio.tv.ui.components.LegacyTopBarPrefs.setEnabled(topBarCtx, !topBarEnabled) }
                        )
                        SettingsToggleRow(
                            title = "Match top bar to theme",
                            subtitle = "Apply the selected app theme colors to the floating top bar, avatar ring, and clock",
                            checked = topBarMatchTheme,
                            enabled = topBarEnabled,
                            onToggle = { com.nuvio.tv.ui.components.LegacyTopBarPrefs.setMatchTheme(topBarCtx, !topBarMatchTheme) }
                        )
                        ChoiceRow(stringResource(R.string.iptv_settings_line_above_live_tv), "live/side_menu_line") {
                            SettingsToggleRow(
                                title = stringResource(R.string.iptv_settings_line_above_live_tv),
                                subtitle = stringResource(R.string.iptv_settings_line_above_live_tv_subtitle),
                                checked = s.sideMenuLine,
                                onToggle = { update { it.copy(sideMenuLine = !it.sideMenuLine) } }
                            )
                        }
                        ChoiceRow(stringResource(R.string.iptv_settings_shrink_the_menu_to_fit), "live/side_menu_fit") {
                            SettingsToggleRow(
                                title = stringResource(R.string.iptv_settings_shrink_the_menu_to_fit),
                                subtitle = stringResource(R.string.iptv_settings_shrink_the_menu_to_fit_subtitle),
                                checked = s.sideMenuFit,
                                onToggle = { update { it.copy(sideMenuFit = !it.sideMenuFit) } }
                            )
                        }
                    }
                }
                item(key = "reset") {
                    SettingsGroupCard {
                        SettingsActionRow(
                            title = stringResource(R.string.iptv_settings_put_back_the_usual_order),
                            subtitle = stringResource(R.string.iptv_settings_usual_order),
                            onClick = {
                                update { it.copy(sideMenuOrder = "") }
                                LiveTvNotice.show(menuOrderPutBackNotice)
                            }
                        )
                    }
                }
            }
        }
    }

    when (dialog) {
        "start" -> SettingsSingleChoiceDialog(
            title = stringResource(R.string.iptv_settings_open_the_app_on),
            options = startChoices.map { SettingsPickerOption(it.first, it.second) },
            selectedValue = if (startRoute == null) "HOME" else s.openOn,
            onOptionSelected = { v ->
                update {
                    // Back to Home: Home goes back in the menu too.
                    if (v == "HOME") it.copy(openOn = v, sideMenuHidden = (SideMenuPages.hidden(it.sideMenuHidden) - SideMenuPages.HOME).joinToString(","))
                    else it.copy(openOn = v)
                }
                dialog = null
            },
            onDismiss = { dialog = null }
        )
        "discover" -> SettingsSingleChoiceDialog(
            title = stringResource(R.string.nav_discover),
            options = listOf(
                SettingsPickerOption(DiscoverLocation.IN_SIDEBAR, stringResource(R.string.iptv_settings_in_the_menu), stringResource(R.string.iptv_settings_discover_own_page)),
                SettingsPickerOption(DiscoverLocation.IN_SEARCH, stringResource(R.string.iptv_settings_inside_search), stringResource(R.string.iptv_settings_discover_search_tab)),
                SettingsPickerOption(DiscoverLocation.OFF, stringResource(R.string.iptv_settings_off), null)
            ),
            selectedValue = discover,
            onOptionSelected = { v -> scope.launch { layout.setDiscoverLocation(v) }; dialog = null },
            onDismiss = { dialog = null }
        )
        "on_demand" -> SettingsSingleChoiceDialog(
            title = stringResource(R.string.iptv_settings_on_demand),
            options = listOf(
                SettingsPickerOption("ON", stringResource(R.string.iptv_settings_on), stringResource(R.string.iptv_settings_on_demand_on_description)),
                SettingsPickerOption("NO_MENU", stringResource(R.string.iptv_settings_off_the_menu_only), stringResource(R.string.iptv_settings_on_demand_no_menu_description)),
                SettingsPickerOption("OFF", stringResource(R.string.iptv_settings_off), stringResource(R.string.iptv_settings_on_demand_off_description))
            ),
            selectedValue = when { !s.onDemandEnabled -> "OFF"; s.onDemandInSidebar -> "ON"; else -> "NO_MENU" },
            onOptionSelected = { v ->
                update { it.copy(onDemandEnabled = v != "OFF", onDemandInSidebar = v == "ON") }
                dialog = null
            },
            onDismiss = { dialog = null }
        )
        "calendar" -> SettingsSingleChoiceDialog(
            title = stringResource(R.string.calendar_title),
            options = listOf(
                SettingsPickerOption("BELL", stringResource(R.string.iptv_settings_automatic), stringResource(R.string.iptv_settings_calendar_automatic_description)),
                SettingsPickerOption("ALWAYS", stringResource(R.string.iptv_settings_always_in_the_menu), stringResource(R.string.iptv_settings_calendar_always_description)),
                SettingsPickerOption("OFF", stringResource(R.string.iptv_settings_off), stringResource(R.string.iptv_settings_calendar_off_description))
            ),
            selectedValue = when { SideMenuPages.CALENDAR in hidden -> "OFF"; s.calendarInMenu -> "ALWAYS"; else -> "BELL" },
            onOptionSelected = { v ->
                update {
                    val h = SideMenuPages.hidden(it.sideMenuHidden)
                    it.copy(
                        calendarInMenu = v == "ALWAYS",
                        sideMenuHidden = (if (v == "OFF") h + SideMenuPages.CALENDAR else h - SideMenuPages.CALENDAR).joinToString(",")
                    )
                }
                dialog = null
            },
            onDismiss = { dialog = null }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ArrowButton(up: Boolean, enabled: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val colors = liveCellColors(focused, Color.White.copy(alpha = 0.08f))
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier
            .size(46.dp)
            .clip(shape)
            .background(colors.background)
            .border(if (focused) 2.dp else 0.dp, colors.border, shape)
            .onFocusChanged { focused = it.isFocused }
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                enabled = enabled,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        androidx.tv.material3.Icon(
            if (up) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
            contentDescription = androidx.compose.ui.res.stringResource(if (up) com.nuvio.tv.R.string.iptv_settings_move_up else com.nuvio.tv.R.string.iptv_settings_move_down),
            tint = focusedTextColor(focused).copy(alpha = if (enabled) 1f else 0.3f),
            modifier = Modifier.size(22.dp)
        )
    }
}

/** Settings → Calendar. */
@Composable
fun CalendarSettingsContent(initialFocusRequester: FocusRequester? = null) {
    val context = LocalContext.current
    val entry = remember { EntryPointAccessors.fromApplication(context.applicationContext, CalendarEntryPoint::class.java) }
    val prefs = remember { entry.liveTvPreferences() }
    val calendar = remember { entry.liveCalendarRepository() }
    val s by prefs.settings.collectAsStateWithLifecycle(initialValue = LiveTvSettings())
    val follows by calendar.follows.collectAsStateWithLifecycle()
    val hiddenShows by calendar.hiddenShows.collectAsStateWithLifecycle()
    val state by calendar.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    fun update(t: (LiveTvSettings) -> LiveTvSettings) = scope.launch { prefs.updateSettings(t) }
    val lookingUpAgainNotice = stringResource(R.string.iptv_settings_looking_up_your_shows_again)
    val countries = listOf(
        "US" to R.string.collections_editor_country_us, "CA" to R.string.iptv_settings_country_ca, "GB" to R.string.collections_editor_country_uk, "IE" to R.string.iptv_settings_country_ie, "AU" to R.string.iptv_settings_country_au,
        "NZ" to R.string.iptv_settings_country_nz, "DE" to R.string.iptv_settings_country_de, "FR" to R.string.iptv_settings_country_fr, "ES" to R.string.iptv_settings_country_es, "IT" to R.string.iptv_settings_country_it, "NL" to R.string.iptv_settings_country_nl,
        "BE" to R.string.iptv_settings_country_be, "SE" to R.string.iptv_settings_country_se, "NO" to R.string.iptv_settings_country_no, "DK" to R.string.iptv_settings_country_dk, "FI" to R.string.iptv_settings_country_fi, "BR" to R.string.iptv_settings_country_br,
        "MX" to R.string.iptv_settings_country_mx, "AR" to R.string.iptv_settings_country_ar, "IN" to R.string.iptv_settings_india, "JP" to R.string.iptv_settings_country_jp, "KR" to R.string.iptv_settings_country_kr, "ZA" to R.string.iptv_settings_country_za
    )
    val first = initialFocusRequester.unlessHeadings() ?: remember { FocusRequester() }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)) {
        SettingsDetailHeader(
            title = stringResource(R.string.calendar_title),
            subtitle = stringResource(R.string.iptv_settings_calendar_subtitle)
        )
        SettingChoices {
            LazyColumn(
                state = rememberSettingsSearchListState(),
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(bottom = 18.dp),
                verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)
            ) {
                item(key = "home") {
                    SettingsGroupCard(title = stringResource(R.string.iptv_settings_on_home)) {
                        ChoiceRow(stringResource(R.string.iptv_settings_new_episode_cards), "live/calendar_new_episode_cards") {
                            SettingsToggleRow(
                                stringResource(R.string.iptv_settings_new_episode_cards),
                                stringResource(R.string.iptv_settings_new_episode_cards_subtitle),
                                s.calendarNewEpisodeCards,
                                { update { it.copy(calendarNewEpisodeCards = !it.calendarNewEpisodeCards) } },
                                modifier = Modifier.focusRequester(first)
                            )
                        }
                        ChoiceRow(stringResource(R.string.iptv_settings_your_shows_in_upcoming_row), "live/calendar_upcoming_row") {
                            SettingsToggleRow(
                                stringResource(R.string.iptv_settings_your_shows_in_upcoming_row),
                                stringResource(R.string.iptv_settings_your_shows_in_upcoming_row_subtitle),
                                s.calendarUpcomingRow,
                                { update { it.copy(calendarUpcomingRow = !it.calendarUpcomingRow) } }
                            )
                        }
                    }
                }
                item(key = "page") {
                    SettingsGroupCard(title = stringResource(R.string.iptv_settings_the_calendar)) {
                        ChoiceRow(stringResource(R.string.iptv_settings_games_for_teams_you_follow), "live/calendar_sports") {
                            SettingsToggleRow(
                                stringResource(R.string.iptv_settings_games_for_teams_you_follow),
                                stringResource(R.string.iptv_settings_games_for_teams_you_follow_subtitle),
                                s.calendarSports,
                                { update { it.copy(calendarSports = !it.calendarSports) } }
                            )
                        }
                        ChoiceRow(stringResource(R.string.iptv_settings_hide_spoilers), "live/calendar_hide_spoilers") {
                            SettingsToggleRow(
                                stringResource(R.string.iptv_settings_hide_spoilers),
                                stringResource(R.string.iptv_settings_hide_spoilers_subtitle),
                                s.calendarHideSpoilers,
                                { update { it.copy(calendarHideSpoilers = !it.calendarHideSpoilers) } }
                            )
                        }
                        ChoiceRow(stringResource(R.string.iptv_settings_opens_in), "live/calendar_view") {
                            SettingsActionRow(
                                title = stringResource(R.string.iptv_settings_opens_in),
                                subtitle = stringResource(R.string.iptv_settings_opens_in_subtitle),
                                value = when (s.calendarView) { "MONTH" -> stringResource(R.string.calendar_view_month); "WEEK" -> stringResource(R.string.iptv_calendar_view_week); else -> stringResource(R.string.calendar_view_agenda) },
                                onClick = {
                                    update {
                                        it.copy(calendarView = when (it.calendarView) { "MONTH" -> "LIST"; "WEEK" -> "MONTH"; else -> "WEEK" })
                                    }
                                }
                            )
                        }
                        ChoiceRow(stringResource(R.string.iptv_settings_picking_an_episode_in_your_guide), "live/calendar_ok_action") {
                            SettingsActionRow(
                                title = stringResource(R.string.iptv_settings_picking_an_episode_in_your_guide),
                                subtitle = stringResource(R.string.iptv_settings_picking_an_episode_subtitle),
                                value = if (s.calendarOkAction == "PAGE") stringResource(R.string.iptv_calendar_show_page) else stringResource(R.string.iptv_settings_live_tv_options),
                                onClick = { update { it.copy(calendarOkAction = if (it.calendarOkAction == "PAGE") "LIVE" else "PAGE") } }
                            )
                        }
                        var savedOpen by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
                        ChoiceRow(stringResource(R.string.iptv_settings_saved_channels), "live/calendar_channel_picks") {
                            SettingsActionRow(
                                title = stringResource(R.string.iptv_settings_saved_channels),
                                subtitle = stringResource(R.string.iptv_settings_saved_channels_subtitle),
                                value = stringResource(R.string.layout_open),
                                onClick = { savedOpen = true }
                            )
                        }
                        if (savedOpen) com.nuvio.tv.livetv.calendar.CalendarSavedChannelsDialog(onDismiss = { savedOpen = false })
                        ChoiceRow(stringResource(R.string.iptv_settings_your_country), "live/calendar_country") {
                            SettingsActionRow(
                                title = stringResource(R.string.iptv_settings_your_country),
                                subtitle = stringResource(R.string.iptv_settings_your_country_subtitle),
                                value = countries.firstOrNull { it.first == s.calendarCountry }?.let { stringResource(it.second) } ?: s.calendarCountry,
                                onClick = {
                                    val i = countries.indexOfFirst { it.first == s.calendarCountry }
                                    update { it.copy(calendarCountry = countries[(i + 1) % countries.size].first) }
                                }
                            )
                        }
                        ChoiceRow(stringResource(R.string.iptv_settings_airing_today_leave_out_news), "live/calendar_skip_news_talk") {
                            SettingsToggleRow(
                                stringResource(R.string.iptv_settings_airing_today_leave_out_news),
                                stringResource(R.string.iptv_settings_also_sports_and_panel_shows),
                                s.calendarSkipNewsTalk,
                                { update { it.copy(calendarSkipNewsTalk = !it.calendarSkipNewsTalk) } }
                            )
                        }
                    }
                }
                item(key = "data") {
                    SettingsGroupCard(title = stringResource(R.string.iptv_settings_your_shows)) {
                        SettingsActionRow(
                            title = stringResource(R.string.iptv_settings_look_up_all_shows_again),
                            subtitle = if (state.loading) stringResource(R.string.iptv_settings_looking_up) else
                                stringResource(R.string.iptv_settings_shows_on_your_calendar, state.showCount) + " · " +
                                    stringResource(if (follows.size == 1) R.string.iptv_settings_bell_rung else R.string.iptv_settings_bells_rung, follows.size) +
                                    if (hiddenShows.isNotEmpty()) " · " + stringResource(R.string.iptv_settings_hidden_count, hiddenShows.size) else "",
                            onClick = {
                                calendar.refresh(force = true)
                                LiveTvNotice.show(lookingUpAgainNotice)
                            }
                        )
                    }
                }
            }
        }
    }
}
