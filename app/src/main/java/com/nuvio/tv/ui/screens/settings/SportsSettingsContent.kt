package com.nuvio.tv.ui.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Tune
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.livetv.mui.CardStyle
import com.nuvio.tv.livetv.mui.labelRes
import com.nuvio.tv.livetv.mui.MuiFollowPage
import com.nuvio.tv.livetv.mui.MuiFollowTab
import com.nuvio.tv.livetv.record.LiveTvNotice
import com.nuvio.tv.livetv.sports.ArrangeDialog
import com.nuvio.tv.livetv.sports.ChannelLink
import com.nuvio.tv.livetv.sports.ChannelRegions
import com.nuvio.tv.livetv.sports.League
import com.nuvio.tv.livetv.sports.SportsCatalog
import com.nuvio.tv.livetv.sports.SportsPicker
import com.nuvio.tv.livetv.sports.SportsScoreDelay
import com.nuvio.tv.livetv.sports.SportsAutoplay
import com.nuvio.tv.livetv.sports.SportsAutoplayMode
import com.nuvio.tv.livetv.sports.SportsSettings
import com.nuvio.tv.livetv.sports.SportsViewModel
import com.nuvio.tv.livetv.ui.LiveDialog
import com.nuvio.tv.livetv.ui.LiveFocusRow
import com.nuvio.tv.livetv.ui.LiveText
import com.nuvio.tv.livetv.ui.MenuItem
import com.nuvio.tv.livetv.ui.ModernGuideTheme
import com.nuvio.tv.livetv.ui.ModernLook
import com.nuvio.tv.livetv.ui.focusedTextColor
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.delay

private val REMIND_TIMES = listOf(0, 5, 10, 15, 30, 60)

@Composable
private fun remindLabel(m: Int): String =
    if (m <= 0) stringResource(R.string.iptv_sports_remind_when_starts)
    else stringResource(R.string.iptv_sports_remind_minutes_before, m)

private enum class ChannelCheckMode(val titleRes: Int, val shortLabelRes: Int, val descriptionRes: Int) {
    OFF(R.string.iptv_sports_autoplay_off, R.string.iptv_sports_autoplay_off, R.string.iptv_sports_channel_check_off_hint),
    IDLE(R.string.iptv_sports_channel_check_idle, R.string.iptv_sports_channel_check_idle_short, R.string.iptv_sports_channel_check_idle_hint),
    WHILE_WATCHING(
        R.string.iptv_sports_channel_check_preview,
        R.string.iptv_sports_channel_check_preview_short,
        R.string.iptv_sports_channel_check_preview_hint
    )
}

/** One channel-check policy and picker for Sports and grouped Live TV stations. */
@Composable
internal fun ChannelChecksSetting(repo: com.nuvio.tv.livetv.sports.SportsRepository) {
    val s by repo.settings.collectAsStateWithLifecycle()
    var open by remember { mutableStateOf(false) }
    val channelCheckMode = when {
        !s.autoCheckChannels -> ChannelCheckMode.OFF
        s.checkChannelsDuringPlayback -> ChannelCheckMode.WHILE_WATCHING
        else -> ChannelCheckMode.IDLE
    }
    ChoiceRow(stringResource(R.string.iptv_sports_channel_checks), "live/sports#autoCheckChannels", "live/sports#checkChannelsDuringPlayback") {
        SettingsActionRow(
            title = stringResource(R.string.iptv_sports_channel_checks),
            subtitle = stringResource(R.string.iptv_sports_channel_checks_hint),
            value = stringResource(channelCheckMode.shortLabelRes),
            leadingIcon = Icons.Default.Tune,
            onClick = { open = true }
        )
    }
    if (open) SettingsSingleChoiceDialog(
        title = stringResource(R.string.iptv_sports_channel_checks),
        options = ChannelCheckMode.entries.map { SettingsPickerOption(it, stringResource(it.titleRes), description = stringResource(it.descriptionRes)) },
        selectedValue = channelCheckMode,
        onOptionSelected = { mode ->
            repo.updateSettings {
                it.copy(
                    autoCheckChannels = mode != ChannelCheckMode.OFF,
                    checkChannelsDuringPlayback = mode == ChannelCheckMode.WHILE_WATCHING
                )
            }
            open = false
        },
        onDismiss = { open = false },
        subtitle = stringResource(R.string.iptv_sports_channel_checks_dialog_hint)
    )
}

/** Every stored choice a row on this page stands for, for the line at the top. */
private val SPORTS_SECTION_KEYS: Map<String, List<String>> = mapOf(
    "teams" to listOf(
        "live/sports_mine",
        "live/sports#leagueOrder",
        "live/sports#hiddenLeagues",
        "live/sports#region",
    ),
    "watching" to listOf(
        "live/sports#hideScores",
        "live/sports#scoreDelaySeconds",
        "live/sports#cardDesign",
        "live/sports#scoreOnInfoBar",
        "live/sports#cornerCard",
        "live/sports#pinnedScores",
        "live/sports#goalPopups",
        "live/sports#videoWindow",
        "live/sports#plainGameRows",
        "live/sports#jumpBetweenCards",
        "live/sports#showSpread",
        "live/sports#onlyOnMyChannels",
        "live/sports#includeHiddenGroups",
        "live/sports#bestChannelFirst",
        "live/sports#gameAutoplay",
        "live/sports#gameAutoplayChecks",
        "live/sports#autoCheckChannels",
        "live/sports#checkChannelsDuringPlayback",
    ),
    "reminders" to listOf(
        "live/sports#remindMyTeams",
        "live/sports#remindMinutes",
        "live/sports#autoSwitch",
        "live/sports#scoringAlerts",
        "live/sports#leagueAlerts",
    ),
    "channels" to listOf(
        "live/backup_group_by",
        "live/backup_group_order",
        "live/backup_quality_order",
        "live/backup_source_order",
        "live/sports#channelRegion",
        "live/sports#preferredGroups",
        "live/sports#networkChannels",
        "live/sports#teamChannels",
        "live/sports#leagueChannels",
        "live/sports#eventChannels",
    ),
    "replays" to listOf(
        "live/sports#showHighlights",
        "live/sports#showCondensed",
    ),
)
private val SPORTS_PAGE_KEYS = SPORTS_SECTION_KEYS.values.flatten()

/** Sports, in Nuvio's settings (next to Live TV). */
@Composable
fun SportsSettingsContent(
    initialFocusRequester: FocusRequester? = null,
    viewModel: SportsViewModel = hiltViewModel()
) {
    val s by viewModel.settings.collectAsStateWithLifecycle()
    val f by viewModel.follows.collectAsStateWithLifecycle()
    var dialog by remember { mutableStateOf<String?>(null) }
    fun update(t: (SportsSettings) -> SportsSettings) = viewModel.repo.updateSettings(t)
    val region = SportsCatalog.regionOf(s)
    val shownCount = SportsCatalog.leagues.count { SportsCatalog.shown(it, s) }
    val links = s.networkChannels.size + s.teamChannels.size + s.leagueChannels.size + s.eventChannels.size
    val fixes = links + s.blocked.size
    /** Inside "Live TV & extras" one heading's sections show at a time. */
    val only = LocalExtrasSections.current
    fun shows(section: String) = only == null || section in only
    val rowFocus = initialFocusRequester.unlessHeadings()


    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)
    ) {
        SettingsDetailHeader(
            title = stringResource(R.string.iptv_settings_sports),
            subtitle = stringResource(R.string.iptv_sports_settings_subtitle)
        )
        SettingChoices {
            LazyColumn(
                state = rememberSettingsSearchListState(),
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(bottom = 18.dp),
                verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)
            ) {
                if (!s.showInSidebar) item(key = "off") {
                    SettingsGroupCard {
                        SettingsActionRow(
                            title = stringResource(R.string.iptv_sports_turned_off),
                            subtitle = stringResource(R.string.iptv_sports_turned_off_hint),
                            value = stringResource(R.string.iptv_settings_turn_on),
                            onClick = { update { it.copy(showInSidebar = true) } }
                        )
                    }
                }
                if (s.showInSidebar) item(key = "page") {
                    ChoicePageLine(remember(only) { only?.flatMap { SPORTS_SECTION_KEYS[it].orEmpty() } ?: SPORTS_PAGE_KEYS })
                }
                if (shows("teams")) item(key = "teams") {
                    SettingsGroupCard(title = stringResource(R.string.iptv_sports_your_teams).takeIf { only == null }) {
                        val names = (f.teams.map { it.name } + f.pins.mapNotNull { SportsCatalog.league(it)?.name } + f.words.map { "\"$it\"" })
                        ChoiceRow(stringResource(R.string.iptv_sports_teams_leagues_follow), "live/sports_mine") {
                            SettingsActionRow(
                                title = stringResource(R.string.iptv_sports_teams_leagues_follow),
                                subtitle = if (names.isEmpty()) stringResource(R.string.iptv_sports_follow_none)
                                else names.take(6).joinToString(", ") + if (names.size > 6) stringResource(R.string.iptv_sports_follow_more, names.size - 6) else "",
                                value = if (names.isEmpty()) null else names.size.toString(),
                                leadingIcon = Icons.Default.Star,
                                onClick = { dialog = "teams" },
                                modifier = if (rowFocus != null) Modifier.focusRequester(rowFocus) else Modifier
                            )
                        }
                        ChoiceRow(stringResource(R.string.iptv_sports_arrange_my_sports), "live/sports#leagueOrder", "live/sports#hiddenLeagues") {
                            SettingsActionRow(
                                title = stringResource(R.string.iptv_sports_arrange_my_sports),
                                subtitle = stringResource(R.string.iptv_sports_arrange_my_sports_hint),
                                leadingIcon = Icons.Default.Tune,
                                onClick = { dialog = "arrange" }
                            )
                        }
                        ChoiceRow(stringResource(R.string.choice_name_leagues_from), "live/sports#region") {
                            SettingsActionRow(
                                title = stringResource(R.string.choice_name_leagues_from),
                                subtitle = stringResource(R.string.iptv_sports_your_region_hint),
                                value = if (s.region.isBlank()) stringResource(R.string.iptv_sports_region_name_this_tv, stringResource(SportsCatalog.regionNameRes(region))) else stringResource(SportsCatalog.regionNameRes(region)),
                                leadingIcon = Icons.Default.Public,
                                onClick = { dialog = "region" }
                            )
                        }
                    }
                }
                if (shows("watching")) item(key = "watching") {
                    SettingsGroupCard(title = stringResource(R.string.livetv_backups_watching).takeIf { only == null }) {
                        ChoiceRow(stringResource(R.string.sports_hub_hide_scores), "live/sports#hideScores") {
                            SettingsToggleRow(
                                stringResource(R.string.sports_hub_hide_scores),
                                stringResource(R.string.iptv_sports_hide_scores_hint),
                                s.hideScores,
                                { update { it.copy(hideScores = !it.hideScores) } }
                            )
                        }
                        if (!s.hideScores) {
                            ChoiceRow(stringResource(R.string.iptv_sports_score_delay), "live/sports#scoreDelaySeconds") {
                                SettingsActionRow(
                                    title = stringResource(R.string.iptv_sports_score_delay),
                                    subtitle = stringResource(R.string.iptv_sports_score_delay_hint),
                                    value = stringResource(SportsScoreDelay.labelRes(s.scoreDelaySeconds), SportsScoreDelay.labelArg(s.scoreDelaySeconds)),
                                    leadingIcon = Icons.Default.Timer,
                                    onClick = { dialog = "scoreDelay" }
                                )
                            }
                        }
                        val designs = CardStyle.offered
                        val design = CardStyle.of(s.cardDesign)
                        ChoiceRow(stringResource(R.string.mui_sports_card_design), "live/sports#cardDesign") {
                            SettingsActionRow(
                                title = stringResource(R.string.mui_sports_card_design),
                                subtitle = stringResource(R.string.mui_sports_card_design_hint),
                                value = stringResource(design.labelRes),
                                leadingIcon = Icons.Default.Tune,
                                onClick = { update { it.copy(cardDesign = designs[(designs.indexOf(CardStyle.of(it.cardDesign)) + 1).mod(designs.size)].id) } }
                            )
                        }
                        ChoiceRow(stringResource(R.string.iptv_sports_score_info_bar), "live/sports#scoreOnInfoBar") {
                            SettingsToggleRow(
                                stringResource(R.string.iptv_sports_score_info_bar),
                                stringResource(R.string.iptv_sports_score_info_bar_hint),
                                s.scoreOnInfoBar,
                                { update { it.copy(scoreOnInfoBar = !it.scoreOnInfoBar) } }
                            )
                        }
                        if (s.scoreOnInfoBar) {
                            ChoiceRow(stringResource(R.string.iptv_sports_game_card_panel), "live/sports#cornerCard") {
                                SettingsToggleRow(
                                    stringResource(R.string.iptv_sports_game_card_panel),
                                    stringResource(R.string.iptv_sports_game_card_panel_hint),
                                    s.cornerCard,
                                    { update { it.copy(cornerCard = !it.cornerCard) } }
                                )
                            }
                        }
                        ChoiceRow(stringResource(R.string.iptv_sports_pinned_scoreboards), "live/sports#pinnedScores") {
                            SettingsToggleRow(
                                stringResource(R.string.iptv_sports_pinned_scoreboards),
                                stringResource(R.string.iptv_sports_pinned_scoreboards_hint),
                                s.pinnedScores,
                                { update { it.copy(pinnedScores = !it.pinnedScores) } }
                            )
                        }
                        ChoiceRow(stringResource(R.string.iptv_sports_goal_popups), "live/sports#goalPopups") {
                            SettingsToggleRow(
                                stringResource(R.string.iptv_sports_goal_popups),
                                stringResource(R.string.iptv_sports_goal_popups_hint),
                                s.goalPopups,
                                { update { it.copy(goalPopups = !it.goalPopups) } }
                            )
                        }
                        ChoiceRow(stringResource(R.string.iptv_sports_video_window), "live/sports#videoWindow") {
                            SettingsToggleRow(
                                stringResource(R.string.iptv_sports_video_window),
                                stringResource(R.string.iptv_sports_video_window_hint),
                                s.videoWindow,
                                { update { it.copy(videoWindow = !it.videoWindow) } }
                            )
                        }
                        ChoiceRow(stringResource(R.string.choice_name_simple_cards), "live/sports#plainGameRows") {
                            SettingsToggleRow(
                                stringResource(R.string.choice_name_simple_cards),
                                stringResource(R.string.iptv_sports_plain_rows_hint),
                                s.plainGameRows,
                                { update { it.copy(plainGameRows = !it.plainGameRows) } }
                            )
                        }
                        ChoiceRow(stringResource(R.string.iptv_sports_jump_cards), "live/sports#jumpBetweenCards") {
                            SettingsToggleRow(
                                stringResource(R.string.iptv_sports_jump_cards),
                                stringResource(R.string.iptv_sports_jump_cards_hint),
                                s.jumpBetweenCards,
                                { update { it.copy(jumpBetweenCards = !it.jumpBetweenCards) } }
                            )
                        }
                        ChoiceRow(stringResource(R.string.iptv_sports_spread), "live/sports#showSpread") {
                            SettingsToggleRow(
                                stringResource(R.string.iptv_sports_spread),
                                stringResource(R.string.iptv_sports_spread_hint),
                                s.showSpread,
                                {
                                    // The lines now, instead of league by league as each is next due.
                                    if (!s.showSpread) viewModel.repo.refreshNow()
                                    update { it.copy(showSpread = !it.showSpread) }
                                }
                            )
                        }
                        ChoiceRow(stringResource(R.string.iptv_sports_only_my_channels), "live/sports#onlyOnMyChannels") {
                            SettingsToggleRow(
                                stringResource(R.string.iptv_sports_only_my_channels),
                                stringResource(R.string.iptv_sports_only_my_channels_hint),
                                s.onlyOnMyChannels,
                                { update { it.copy(onlyOnMyChannels = !it.onlyOnMyChannels) } }
                            )
                        }
                        ChoiceRow(stringResource(R.string.iptv_sports_include_hidden_groups), "live/sports#includeHiddenGroups") {
                            SettingsToggleRow(
                                stringResource(R.string.iptv_sports_include_hidden_groups),
                                stringResource(R.string.iptv_sports_include_hidden_groups_hint),
                                s.includeHiddenGroups,
                                { update { it.copy(includeHiddenGroups = !it.includeHiddenGroups) } }
                            )
                        }
                        ChoiceRow(stringResource(R.string.iptv_sports_best_channel_first), "live/sports#bestChannelFirst") {
                            SettingsToggleRow(
                                stringResource(R.string.iptv_sports_best_channel_first),
                                stringResource(R.string.iptv_sports_best_channel_first_hint),
                                s.bestChannelFirst,
                                { update { it.copy(bestChannelFirst = !it.bestChannelFirst) } }
                            )
                        }
                        ChoiceRow(stringResource(R.string.iptv_sports_autoplay), "live/sports#gameAutoplay") {
                            SettingsActionRow(
                                title = stringResource(R.string.iptv_sports_autoplay),
                                subtitle = stringResource(R.string.iptv_sports_autoplay_hint),
                                value = stringResource(s.gameAutoplay.titleResource()),
                                onClick = { dialog = "gameAutoplay" },
                            )
                        }
                        if (s.gameAutoplay == SportsAutoplayMode.CHECK) {
                            ChoiceRow(stringResource(R.string.iptv_sports_autoplay_limit), "live/sports#gameAutoplayChecks") {
                                SettingsActionRow(
                                    title = stringResource(R.string.iptv_sports_autoplay_limit),
                                    subtitle = stringResource(R.string.iptv_sports_autoplay_limit_hint),
                                    value = s.gameAutoplayChecks.toString(),
                                    onClick = { dialog = "gameAutoplayChecks" },
                                )
                            }
                        }
                        ChannelChecksSetting(viewModel.repo)
                    }
                }
                if (shows("reminders")) item(key = "reminders") {
                    SettingsGroupCard(title = stringResource(R.string.iptv_sports_reminders).takeIf { only == null }) {
                        ChoiceRow(stringResource(R.string.iptv_sports_remind_my_teams), "live/sports#remindMyTeams") {
                            SettingsToggleRow(
                                stringResource(R.string.iptv_sports_remind_my_teams),
                                stringResource(R.string.iptv_sports_remind_my_teams_hint),
                                s.remindMyTeams,
                                { update { it.copy(remindMyTeams = !it.remindMyTeams) } }
                            )
                        }
                        ChoiceRow(stringResource(R.string.iptv_sports_how_early), "live/sports#remindMinutes") {
                            SettingsActionRow(
                                title = stringResource(R.string.iptv_sports_how_early),
                                subtitle = stringResource(R.string.iptv_sports_how_early_hint),
                                value = remindLabel(s.remindMinutes),
                                leadingIcon = Icons.Default.Notifications,
                                onClick = { dialog = "remind" }
                            )
                        }
                        ChoiceRow(stringResource(R.string.iptv_sports_auto_switch_game), "live/sports#autoSwitch") {
                            SettingsToggleRow(
                                stringResource(R.string.iptv_sports_auto_switch_game),
                                stringResource(R.string.iptv_sports_auto_switch_game_hint),
                                s.autoSwitch,
                                { update { it.copy(autoSwitch = !it.autoSwitch) } }
                            )
                        }
                        ChoiceRow(stringResource(R.string.iptv_sports_scoring_alerts), "live/sports#scoringAlerts") {
                            SettingsToggleRow(
                                stringResource(R.string.iptv_sports_scoring_alerts),
                                stringResource(R.string.iptv_sports_scoring_alerts_hint),
                                s.scoringAlerts,
                                { update { it.copy(scoringAlerts = !it.scoringAlerts) } }
                            )
                        }
                        SettingsToggleRow(
                            title = stringResource(R.string.iptv_sports_league_alerts),
                            subtitle = stringResource(R.string.iptv_sports_league_alerts_hint),
                            checked = s.scoringAlerts && s.leagueAlerts,
                            onToggle = { update { it.copy(leagueAlerts = !it.leagueAlerts) } },
                            enabled = s.scoringAlerts,
                            choice = "live/sports#leagueAlerts"
                        )
                    }
                }
                if (shows("channels")) item(key = "channels") {
                    SettingsGroupCard(title = stringResource(R.string.home_rows_channels_title).takeIf { only == null }) {
                        // The same Channel Order as Live TV settings (Backups, Quick Channels and game pages).
                        ChoiceRow(stringResource(R.string.choice_name_backup_order), "live/backup_group_by", "live/backup_group_order", "live/backup_quality_order", "live/backup_source_order") {
                            SettingsActionRow(
                                title = stringResource(R.string.choice_name_backup_order),
                                subtitle = stringResource(R.string.iptv_backup_order_row_subtitle),
                                leadingIcon = Icons.Default.Tune,
                                onClick = { dialog = "channelOrder" }
                            )
                        }
                        val updatingSports = stringResource(R.string.iptv_sports_updating)
                        SettingsActionRow(
                            title = stringResource(R.string.iptv_sports_find_channels_again),
                            subtitle = stringResource(R.string.iptv_sports_find_channels_again_hint),
                            leadingIcon = Icons.Default.Refresh,
                            onClick = { viewModel.repo.refreshNow(); LiveTvNotice.show(updatingSports) }
                        )
                        ChoiceRow(stringResource(R.string.iptv_sports_channels_from_title), "live/sports#channelRegion") {
                            SettingsActionRow(
                                title = stringResource(R.string.iptv_sports_channels_from_title),
                                subtitle = stringResource(R.string.iptv_sports_channels_from_hint),
                                value = ChannelRegions.shortNameRes(s.channelRegion)?.let { stringResource(it) } ?: ChannelRegions.shortName(s.channelRegion),
                                leadingIcon = Icons.Default.Public,
                                onClick = { dialog = "channelRegion" }
                            )
                        }
                        ChoiceRow(stringResource(R.string.iptv_sports_preferred_groups), "live/sports#preferredGroups") {
                            SettingsActionRow(
                                title = stringResource(R.string.iptv_sports_preferred_groups),
                                subtitle = stringResource(R.string.iptv_sports_preferred_groups_hint),
                                value = if (s.preferredGroups.isEmpty()) stringResource(R.string.iptv_settings_none) else s.preferredGroups.size.toString(),
                                leadingIcon = Icons.Default.Star,
                                onClick = { dialog = "groups" }
                            )
                        }
                        ChoiceRow(stringResource(R.string.iptv_sports_your_channel_links), "live/sports#networkChannels", "live/sports#teamChannels", "live/sports#leagueChannels", "live/sports#eventChannels") {
                            SettingsActionRow(
                                title = stringResource(R.string.iptv_sports_your_channel_links),
                                subtitle = stringResource(R.string.iptv_sports_your_channel_links_hint),
                                value = if (links == 0) stringResource(R.string.iptv_settings_none) else links.toString(),
                                leadingIcon = Icons.Default.LiveTv,
                                onClick = { dialog = "links" }
                            )
                        }
                        SettingsActionRow(
                            title = stringResource(R.string.iptv_sports_forget_fixes),
                            subtitle = stringResource(R.string.iptv_sports_forget_fixes_hint),
                            value = if (fixes == 0) stringResource(R.string.iptv_settings_none) else fixes.toString(),
                            leadingIcon = Icons.Default.Refresh,
                            enabled = fixes > 0,
                            onClick = { dialog = "clear" }
                        )
                    }
                }
                if (shows("replays")) item(key = "replays") {
                    SettingsGroupCard(title = stringResource(R.string.iptv_sports_replays_highlights_title).takeIf { only == null }) {
                        ChoiceRow(stringResource(R.string.iptv_sports_show_highlights), "live/sports#showHighlights") {
                            SettingsToggleRow(
                                stringResource(R.string.iptv_sports_show_highlights),
                                stringResource(R.string.iptv_sports_show_highlights_hint),
                                s.showHighlights,
                                { update { it.copy(showHighlights = !it.showHighlights) } }
                            )
                        }
                        ChoiceRow(stringResource(R.string.iptv_sports_show_condensed), "live/sports#showCondensed") {
                            SettingsToggleRow(
                                stringResource(R.string.iptv_sports_show_condensed),
                                stringResource(R.string.iptv_sports_show_condensed_hint),
                                s.showCondensed,
                                { update { it.copy(showCondensed = !it.showCondensed) } }
                            )
                        }
                    }
                }
                if (shows("about")) item(key = "about") {
                    Text(
                        text = stringResource(R.string.iptv_sports_data_credit),
                        style = MaterialTheme.typography.bodySmall,
                        color = NuvioTheme.colors.TextTertiary,
                        modifier = Modifier.padding(start = NuvioTheme.spacing.lg, end = NuvioTheme.spacing.lg)
                    )
                }
            }
        }
    }

    val close: () -> Unit = { dialog = null }
    when (dialog) {
        "teams" -> {
            val modern = ModernLook.on
            val closeTeams = {
                close()
                viewModel.repo.markSetUp()
            }
            Dialog(
                onDismissRequest = closeTeams,
                properties = DialogProperties(usePlatformDefaultWidth = false)
            ) {
                if (modern) {
                    MuiFollowPage(viewModel, MuiFollowTab.TEAMS, reserveNavPill = false, onClose = closeTeams)
                } else {
                    ModernGuideTheme {
                        Box(Modifier.fillMaxSize().background(NuvioTheme.colors.Background)) {
                            SportsPicker(viewModel, onClose = closeTeams)
                        }
                    }
                }
            }
        }
        "arrange" -> ModernGuideTheme { ArrangeDialog(f, viewModel, onDismiss = close) }
        "gameAutoplay" -> SettingsSingleChoiceDialog(
            title = stringResource(R.string.iptv_sports_autoplay),
            options = SportsAutoplayMode.entries.map { mode ->
                val description = when (mode) {
                    SportsAutoplayMode.OFF -> R.string.iptv_sports_autoplay_off_hint
                    SportsAutoplayMode.IMMEDIATE -> R.string.iptv_sports_autoplay_immediate_hint
                    SportsAutoplayMode.CHECK -> R.string.iptv_sports_autoplay_check_hint
                }
                SettingsPickerOption(mode, stringResource(mode.titleResource()), description = stringResource(description))
            },
            selectedValue = s.gameAutoplay,
            onOptionSelected = { mode -> update { it.copy(gameAutoplayChoice = mode) }; dialog = null },
            onDismiss = { dialog = null },
        )
        "gameAutoplayChecks" -> SettingsSingleChoiceDialog(
            title = stringResource(R.string.iptv_sports_autoplay_limit),
            options = SportsAutoplay.checkChoices.map { SettingsPickerOption(it, it.toString()) },
            selectedValue = s.gameAutoplayChecks,
            onOptionSelected = { count -> update { it.copy(gameAutoplayChecks = count) }; dialog = null },
            onDismiss = { dialog = null },
        )
        "channelOrder" -> {
            val live by viewModel.liveSettings.collectAsStateWithLifecycle(initialValue = null)
            val playlists by viewModel.playlists.collectAsStateWithLifecycle(initialValue = null)
            val current = live
            if (current != null && playlists != null) BackupOrderDialog(
                settings = current,
                playlists = playlists.orEmpty(),
                addonNames = { viewModel.repo.liveStreamAddonNames() },
                groupNames = viewModel::groupNames,
                onUpdate = viewModel::updateLiveSettings,
                onDismiss = close
            )
        }

        "region" -> SettingsSingleChoiceDialog(
            title = stringResource(R.string.choice_name_leagues_from),
            options = listOf(SettingsPickerOption("", stringResource(R.string.iptv_sports_region_same_tv, stringResource(SportsCatalog.regionNameRes(SportsCatalog.deviceRegion()))))) +
                SportsCatalog.regions.map { SettingsPickerOption(it.first, stringResource(SportsCatalog.regionNameRes(it.first))) },
            selectedValue = s.region,
            onOptionSelected = { v -> update { it.copy(region = v) }; close() },
            onDismiss = close
        )
        "channelRegion" -> SettingsSingleChoiceDialog(
            title = stringResource(R.string.home_rows_option_channels),
            options = ChannelRegions.all.map { SettingsPickerOption(it.first, ChannelRegions.nameRes(it.first)?.let { res -> stringResource(res) } ?: it.second) },
            selectedValue = s.channelRegion,
            onOptionSelected = { v -> update { it.copy(channelRegion = v) }; close() },
            onDismiss = close
        )
        "scoreDelay" -> SettingsSingleChoiceDialog(
            title = stringResource(R.string.iptv_sports_score_delay),
            options = SportsScoreDelay.CHOICES.map { SettingsPickerOption(it, stringResource(SportsScoreDelay.labelRes(it), SportsScoreDelay.labelArg(it))) },
            selectedValue = s.scoreDelaySeconds,
            onOptionSelected = { v -> update { it.copy(scoreDelaySeconds = v) }; close() },
            onDismiss = close
        )
        "tsdbKey" -> com.nuvio.tv.livetv.ui.TextInputDialog(
            title = stringResource(R.string.mui_sports_artwork_key_title),
            initial = s.tsdbKey,
            hint = stringResource(R.string.mui_sports_artwork_key_hint_input),
            confirmLabel = stringResource(R.string.mui_save),
            onDismiss = close,
            onConfirm = { v -> update { it.copy(tsdbKey = v.trim()) }; close() }
        )
        "remind" -> SettingsSingleChoiceDialog(
            title = stringResource(R.string.iptv_guide_remind_me),
            options = REMIND_TIMES.map { SettingsPickerOption(it, remindLabel(it)) },
            selectedValue = s.remindMinutes,
            onOptionSelected = { v -> update { it.copy(remindMinutes = v) }; close() },
            onDismiss = close
        )
        "groups" -> GroupsDialog(
            viewModel = viewModel,
            chosen = s.preferredGroups,
            onToggle = { g ->
                val key = g.lowercase().trim()
                update { cur -> cur.copy(preferredGroups = if (key in cur.preferredGroups) cur.preferredGroups - key else cur.preferredGroups + key) }
            },
            onDismiss = close
        )
        "leagues" -> LeaguesDialog(s, onToggle = { l -> update { cur -> SportsCatalog.toggleShown(l, cur) } }, onDismiss = close)
        "links" -> LinksDialog(s, viewModel, onForgetAll = { dialog = "clear" }, onDismiss = close)
        "clear" -> {
            val first = remember { FocusRequester() }
            LiveDialog(onDismiss = close, width = 480.dp) {
                LiveText(stringResource(R.string.iptv_sports_forget_fixes_confirm), size = 20.sp, weight = FontWeight.Bold)
                LiveText(
                    stringResource(R.string.iptv_sports_forget_fixes_confirm_hint),
                    color = NuvioTheme.colors.TextSecondary, size = 13.sp, maxLines = 3
                )
                Spacer(Modifier.height(12.dp))
                MenuItem(stringResource(R.string.iptv_sports_forget_them), Modifier.focusRequester(first)) { viewModel.repo.clearFixes(); close() }
                MenuItem(stringResource(R.string.action_cancel)) { close() }
            }
            LaunchedEffect(Unit) { delay(80); runCatching { first.requestFocus() } }
        }
    }
}

@Composable
private fun LeaguesDialog(s: SportsSettings, onToggle: (League) -> Unit, onDismiss: () -> Unit) {
    val first = remember { FocusRequester() }
    val leagues = remember(s.region) { SportsCatalog.ordered(s) }
    LiveDialog(onDismiss = onDismiss, width = 620.dp) {
        LiveText(stringResource(R.string.iptv_sports_leagues_on_page), size = 20.sp, weight = FontWeight.Bold)
        LiveText(
            stringResource(R.string.iptv_sports_leagues_on_page_hint),
            color = NuvioTheme.colors.TextSecondary, size = 13.sp
        )
        Spacer(Modifier.height(10.dp))
        LazyColumn(Modifier.heightIn(max = 420.dp)) {
            items(leagues, key = { it.id }) { l ->
                val on = SportsCatalog.shown(l, s)
                LiveFocusRow(
                    modifier = (if (l == leagues.first()) Modifier.focusRequester(first) else Modifier).fillMaxWidth(),
                    onClick = { onToggle(l) }
                ) { focused ->
                    LiveText(if (on) "✓" else " ", color = focusedTextColor(focused), size = 16.sp, weight = FontWeight.Bold)
                    LiveText("${l.sport.icon}  ${l.name}", color = focusedTextColor(focused), size = 15.sp, modifier = Modifier.weight(1f))
                    LiveText(
                        if (l.guideOnly) stringResource(R.string.iptv_sports_from_your_guide) else stringResource(l.sport.labelRes),
                        color = if (focused) focusedTextColor(true) else NuvioTheme.colors.TextSecondary, size = 12.sp
                    )
                }
            }
        }
    }
    LaunchedEffect(Unit) { delay(80); runCatching { first.requestFocus() } }
}

/** Your channel groups (most channels first, sports-looking ones at the top); OK ticks one. */
@Composable
private fun GroupsDialog(viewModel: SportsViewModel, chosen: Set<String>, onToggle: (String) -> Unit, onDismiss: () -> Unit) {
    val first = remember { FocusRequester() }
    val groups = remember {
        viewModel.repo.channelsForPicker()
            .filter { it.group.isNotBlank() }
            .groupingBy { it.group }.eachCount()
            .entries
            .sortedWith(
                compareByDescending<Map.Entry<String, Int>> { it.key.contains("sport", ignoreCase = true) }
                    .thenBy { it.key.lowercase() }
            )
            .map { it.key to it.value }
    }
    LiveDialog(onDismiss = onDismiss, width = 620.dp) {
        LiveText(stringResource(R.string.sharing_f_live_sports_preferredgroups), size = 20.sp, weight = FontWeight.Bold)
        LiveText(
            stringResource(R.string.iptv_sports_preferred_groups_dialog_hint),
            color = NuvioTheme.colors.TextSecondary, size = 13.sp, maxLines = 3
        )
        Spacer(Modifier.height(10.dp))
        if (groups.isEmpty()) LiveText(stringResource(R.string.iptv_sports_no_groups_yet), color = NuvioTheme.colors.TextSecondary, size = 13.sp)
        LazyColumn(Modifier.heightIn(max = 420.dp)) {
            items(groups, key = { it.first }) { (g, n) ->
                val on = g.lowercase().trim() in chosen
                LiveFocusRow(
                    modifier = (if (g == groups.first().first) Modifier.focusRequester(first) else Modifier).fillMaxWidth(),
                    onClick = { onToggle(g) }
                ) { focused ->
                    LiveText(if (on) "✓" else " ", color = focusedTextColor(focused), size = 16.sp, weight = FontWeight.Bold)
                    LiveText(g, color = focusedTextColor(focused), size = 15.sp, modifier = Modifier.weight(1f))
                    LiveText("$n", color = if (focused) focusedTextColor(true) else NuvioTheme.colors.TextSecondary, size = 12.sp)
                }
            }
        }
    }
    LaunchedEffect(Unit) { delay(80); runCatching { first.requestFocus() } }
}

/** Your channel links, by kind; OK removes one. */
@Composable
private fun LinksDialog(s: SportsSettings, viewModel: SportsViewModel, onForgetAll: () -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val links = remember(s.networkChannels, s.teamChannels, s.leagueChannels, s.eventChannels) { viewModel.repo.channelLinks() }
    val requesters = remember(links) { links.map { FocusRequester() } }
    val forgetAll = remember { FocusRequester() }
    // Where focus goes after a removal (the row that took its place), or -1 on opening.
    var focusAt by remember { mutableStateOf(-1) }
    LiveDialog(onDismiss = onDismiss, width = 620.dp) {
        LiveText(stringResource(R.string.iptv_sports_channel_links_dialog), size = 20.sp, weight = FontWeight.Bold)
        LiveText(
            stringResource(R.string.iptv_sports_channel_links_dialog_hint),
            color = NuvioTheme.colors.TextSecondary, size = 13.sp, maxLines = 2
        )
        Spacer(Modifier.height(10.dp))
        if (links.isEmpty()) LiveText(
            stringResource(R.string.iptv_sports_no_links_yet),
            color = NuvioTheme.colors.TextSecondary, size = 13.sp, maxLines = 3
        )
        LazyColumn(Modifier.heightIn(max = 420.dp)) {
            links.forEachIndexed { i, l ->
                if (i == 0 || links[i - 1].kind != l.kind) item(key = "h:" + l.kind.name) {
                    LiveText(
                        stringResource(l.kind.headingRes).uppercase(), color = NuvioTheme.colors.TextSecondary, size = 11.sp, weight = FontWeight.Bold,
                        modifier = Modifier.padding(top = if (i == 0) 0.dp else 10.dp, bottom = 4.dp)
                    )
                }
                item(key = l.kind.name + ":" + l.key) {
                    LiveFocusRow(
                        modifier = Modifier.focusRequester(requesters[i]).fillMaxWidth(),
                        onClick = {
                            viewModel.repo.removeLink(l)
                            LiveTvNotice.show(context.getString(R.string.iptv_sports_link_removed, l.label))
                            focusAt = i
                        }
                    ) { focused ->
                        LiveText(l.label, color = focusedTextColor(focused), size = 15.sp, maxLines = 1, modifier = Modifier.weight(1f))
                        LiveText(
                            l.channelName ?: stringResource(R.string.iptv_sports_channel_gone),
                            color = if (focused) focusedTextColor(true) else NuvioTheme.colors.TextSecondary, size = 12.sp, maxLines = 1
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        MenuItem(stringResource(R.string.iptv_sports_forget_all_fixes), Modifier.focusRequester(forgetAll)) { onForgetAll() }
    }
    LaunchedEffect(links) {
        delay(80)
        val target = when {
            links.isEmpty() -> forgetAll
            focusAt < 0 -> requesters.first()
            else -> requesters[focusAt.coerceAtMost(links.size - 1)]
        }
        runCatching { target.requestFocus() }
    }
}

private fun SportsAutoplayMode.titleResource(): Int = when (this) {
    SportsAutoplayMode.OFF -> R.string.iptv_sports_autoplay_off
    SportsAutoplayMode.IMMEDIATE -> R.string.iptv_sports_autoplay_immediate
    SportsAutoplayMode.CHECK -> R.string.iptv_sports_autoplay_check
}
