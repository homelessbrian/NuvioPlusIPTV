package com.nuvio.tv.ui.screens.settings

import androidx.annotation.StringRes
import com.nuvio.tv.R
import com.nuvio.vpn.android.R as VpnR

/** Entries point to existing settings rows and reuse their labels and descriptions. */
internal fun settingsSearchCatalogue(
    categories: Map<SettingsCategory, String>,
    essentialMode: Boolean,
    string: (Int) -> String,
): List<SettingsSearchResult> = buildList {
    categories.forEach { (category, title) ->
        add(SettingsSearchResult(category, title, ""))
    }

    fun group(
        category: SettingsCategory,
        section: String? = null,
        label: String? = null,
        livePage: LiveTvPage? = null,
        items: SettingsSearchGroup.() -> Unit,
    ) {
        val categoryTitle = categories[category] ?: return
        val destination = SettingsSearchDestination(category, section, livePage)
        // Under "Live TV & extras" a result says which category and heading it is in.
        val path = if (category in EXTRAS_PAGES) {
            extrasPlace(EXTRAS_GROUPS, category, destination, 0)?.let { (heading, index) ->
                listOf(
                    // A category with no headings would only repeat the result's own name.
                    if (heading.pages.size > 1) string(heading.title) else string(R.string.extras_title),
                    if (heading.pages.size > 1) string(heading.pages[index].title) else string(heading.title),
                )
            }
        } else null
        val breadcrumb = (path ?: listOfNotNull(categoryTitle, label)).distinct().joinToString(" › ")
        SettingsSearchGroup(destination, breadcrumb, string) { add(it) }.items()
    }

    fun live(category: SettingsCategory, page: LiveTvPage, key: String, items: SettingsSearchGroup.() -> Unit) =
        group(category, key, page.tab.takeIf { it != 0 }?.let(string), page, items)

    fun playback(section: PlaybackSection, items: SettingsSearchGroup.() -> Unit) =
        group(SettingsCategory.PLAYBACK, section.name, string(section.title), items = items)

    fun layout(section: LayoutSection, items: SettingsSearchGroup.() -> Unit) =
        group(SettingsCategory.LAYOUT, section.name, string(section.title), items = items)

    // Profiles & Sync: each section opens when a result in it is picked.
    group(SettingsCategory.SHARING, SharingSections.PROFILES, string(R.string.sharing_section_profiles)) {
        row(R.string.profile_manage_button, R.string.sharing_manage_profiles_summary)
        row(R.string.sharing_copy_title, R.string.sharing_copy_row_summary)
    }
    group(SettingsCategory.SHARING, SharingSections.SYNC, string(R.string.sharing_group_sync)) {
        row(R.string.iptv_settings_turn_on, R.string.iptv_settings_save_this_tv_s_setup_and_keep_every)
        row(R.string.iptv_settings_sync_now, R.string.iptv_settings_changes_also_sync_by_themselves_a_few_seconds)
        row(R.string.iptv_settings_restore_earlier_copy, R.string.iptv_settings_go_back_to_the_copy_saved_before_the)
        row(R.string.iptv_settings_import_from_google_drive_2, R.string.iptv_settings_bring_your_google_drive_backup_over_to_this)
        row(R.string.iptv_settings_turn_off_setup_sync, R.string.iptv_settings_stop_syncing_on_this_tv_the_saved_copy)
        row(R.string.iptv_settings_delete_saved_setup, R.string.iptv_settings_remove_the_saved_copy_and_stop_syncing)
    }
    group(SettingsCategory.SHARING, SharingSections.BACKUPS, string(R.string.sharing_section_backups)) {
        row(R.string.iptv_backup_save_on_tv, R.string.iptv_backup_save_on_tv_description)
        row(R.string.iptv_backup_restore_on_tv, R.string.iptv_backup_restore_on_tv_description)
        row(R.string.iptv_backup_with_phone, R.string.iptv_backup_with_phone_description)
    }
    group(SettingsCategory.SHARING, SharingSections.SYNC, string(R.string.sharing_group_sync)) {
        row(R.string.sharing_other_title, R.string.sharing_other_summary)
    }
    live(SettingsCategory.LIVE_TV, LiveTvPage.MAIN, "sources") {
        row(R.string.iptv_settings_add_from_your_phone, R.string.iptv_settings_scan_a_qr_code_then_paste_your_playlist)
        row(R.string.iptv_settings_add_m3u_playlist, R.string.iptv_settings_a_channel_list_from_the_m3u_link_your)
        row(R.string.iptv_settings_add_xtream_codes_login, R.string.iptv_settings_sign_in_with_the_server_username_and_password)
        row(R.string.iptv_settings_add_stalker_ministra_portal, R.string.iptv_settings_use_the_portal_url_and_mac_address_supplied)
        row(R.string.iptv_addon_add_title, R.string.iptv_addon_add_subtitle)
        row(R.string.iptv_settings_add_epg_source, R.string.iptv_settings_extra_tv_listings_from_an_xmltv_link_ending)
        row(R.string.iptv_settings_update_everything_now, R.string.iptv_settings_downloads_the_latest_channels_and_listings_instead_of)
        row(R.string.iptv_settings_check_playlists_for_updates_every, R.string.iptv_settings_how_often_channel_lists_are_downloaded_again_from)
        row(R.string.iptv_settings_check_guides_for_updates_every, R.string.iptv_settings_how_often_tv_listings_are_downloaded_again)
        row(R.string.iptv_settings_show_update_banners, R.string.iptv_settings_show_playlist_epg_and_on_demand_update_progress)
    }
    live(SettingsCategory.LIVE_TV, LiveTvPage.MAIN, "channels") {
        row(R.string.iptv_settings_channel_name_cleanup, R.string.iptv_settings_words_to_take_off_the_start_or_end)
        row(R.string.iptv_settings_also_clean_group_names, R.string.iptv_settings_take_the_same_words_off_group_names_too)
        row(R.string.iptv_settings_hide_stray_entries, R.string.iptv_settings_hide_stray_entries_desc)
        row(R.string.iptv_settings_hidden_channels, R.string.iptv_settings_channels_you_hid_select_one_to_show_it)
        row(R.string.iptv_settings_hidden_groups, R.string.iptv_settings_groups_you_hid_select_one_to_show_it)
        row(R.string.iptv_settings_my_groups, R.string.iptv_settings_groups_you_created_select_one_to_delete_it)
    }
    live(SettingsCategory.LIVE_TV, LiveTvPage.MAIN, "groups") {
        row(R.string.iptv_settings_show_favorites, R.string.iptv_settings_the_group_of_channels_you_ve_marked_as)
        row(R.string.iptv_settings_show_recently_watched, R.string.iptv_settings_the_group_of_channels_you_watched_last)
        row(R.string.iptv_settings_show_all_channels, R.string.iptv_settings_the_group_with_every_channel_in_it)
        row(R.string.iptv_settings_group_by_playlist, R.string.iptv_settings_with_more_than_one_playlist_each_playlist_s)
        row(R.string.iptv_settings_show_channel_counts, R.string.iptv_settings_the_number_of_channels_next_to_each_group)
        row(R.string.mui_set_group_icons, R.string.mui_set_group_icons_summary)
        row(R.string.iptv_settings_group_order, R.string.iptv_settings_how_the_group_list_is_sorted_your_order)
        row(R.string.iptv_group_duplicate_channels, R.string.iptv_group_duplicate_channels_hint)
        row(R.string.iptv_settings_channel_order, R.string.iptv_settings_how_channels_are_sorted_in_every_group_favorites)
        row(R.string.iptv_settings_number_channels_1_2_3_in_each_group, R.string.iptv_settings_replaces_the_playlist_s_numbers_with_each_channel)
    }
    live(SettingsCategory.ON_DEMAND, LiveTvPage.ON_DEMAND, "on_demand") {
        row(R.string.iptv_settings_update_movies_series_now)
        row(R.string.iptv_settings_default_sort_order, R.string.iptv_settings_how_each_group_is_sorted_unless_you_pick)
        row(R.string.iptv_settings_merge_duplicates, R.string.iptv_settings_shows_each_movie_or_series_once_even_when)
        row(R.string.iptv_settings_hide_non_english_titles, R.string.iptv_settings_hide_non_english_titles_sub)
        row(R.string.iptv_settings_play_straight_from_my_provider, R.string.iptv_settings_play_on_a_title_opened_from_on_demand)
        row(R.string.iptv_settings_use_posters_from_my_addons, R.string.iptv_settings_your_addons_posters_where_they_have_the_title)
    }
    live(SettingsCategory.LIVE_TV, LiveTvPage.GUIDE, "layout") {
        row(R.string.iptv_settings_show_info_panel, R.string.iptv_settings_the_panel_with_the_highlighted_show_s_poster)
        row(R.string.iptv_settings_show_preview_window, R.string.iptv_settings_the_small_video_of_the_highlighted_channel_in)
        row(R.string.iptv_settings_modern_size, R.string.iptv_settings_modern_size_summary)
        row(R.string.iptv_settings_modern_full_bar, R.string.iptv_settings_modern_full_bar_summary)
        row(R.string.iptv_settings_modern_flags, R.string.iptv_settings_modern_flags_summary)
        row(R.string.iptv_settings_smaller_info_panel_preview, R.string.iptv_settings_shrinks_the_top_of_the_guide_to_about)
        row(R.string.iptv_settings_show_posters, R.string.iptv_settings_posters_for_what_s_on_from_your_addons)
        row(R.string.iptv_settings_show_playlist_name_in_info_panel, R.string.iptv_settings_which_playlist_the_highlighted_channel_comes_from)
        row(R.string.iptv_settings_show_channel_name_logo, R.string.iptv_settings_the_channel_line_at_the_top_of_the)
        row(R.string.iptv_settings_show_live_catch_up_tags, R.string.iptv_settings_the_small_tags_beside_the_channel_name)
        row(R.string.iptv_settings_show_title, R.string.iptv_settings_the_big_show_title)
        row(R.string.iptv_settings_show_start_end_time, R.string.iptv_settings_like_8_00_pm_9_00_pm)
        row(R.string.iptv_settings_show_time_left, R.string.iptv_settings_like_25_min_left)
        row(R.string.iptv_settings_show_category, R.string.iptv_settings_like_drama_or_sports)
        row(R.string.iptv_settings_show_progress_bar, R.string.iptv_settings_how_far_into_the_show_you_are)
        row(R.string.iptv_settings_show_description, R.string.iptv_settings_the_text_about_the_show)
        row(R.string.iptv_settings_show_channel_names, R.string.iptv_settings_off_just_numbers_and_logos_which_leaves_more)
        row(R.string.iptv_settings_two_line_channel_names, R.string.iptv_settings_two_line_channel_names_desc)
        row(R.string.iptv_settings_detailed_guide_rows, R.string.iptv_settings_detailed_guide_rows_desc)
        row(R.string.iptv_settings_show_channel_numbers, R.string.iptv_settings_the_number_in_front_of_each_channel)
        row(R.string.iptv_settings_show_channel_logos, R.string.iptv_settings_the_logo_in_front_of_each_channel_name)
        row(R.string.mui_guide_favorite_badge)
        row(R.string.mui_guide_catchup_badge)
        row(R.string.mui_disp_artwork, R.string.mui_disp_artwork_note)
        row(R.string.mui_disp_time_slots)
        row(R.string.mui_disp_rows)
        row(R.string.mui_disp_two_line_program_titles, R.string.mui_disp_two_line_program_titles_note)
        row(R.string.iptv_settings_outline_the_playing_channel, R.string.iptv_settings_a_red_outline_around_the_channel_you_re)
        row(R.string.iptv_settings_show_times_in_the_guide, R.string.iptv_settings_each_show_s_start_and_end_time_under)
        row(R.string.iptv_settings_show_episode_numbers, R.string.iptv_settings_episode_numbers_like_s2_e5_after_show_titles)
        row(R.string.iptv_settings_show_the_now_line, R.string.iptv_settings_the_line_that_marks_the_current_time_across)
        row(R.string.iptv_settings_quality_badges, R.string.iptv_settings_4k_fhd_hd_or_sd_next_to_channels)
        row(R.string.iptv_settings_frame_rate_on_the_info_bar, R.string.iptv_settings_shows_how_smooth_the_channel_is_25_30)
    }
    live(SettingsCategory.LIVE_TV, LiveTvPage.PLAYBACK, "watching") {
        row(R.string.iptv_settings_simple_live_tv, R.string.iptv_settings_simple_live_tv_description)
        row(R.string.iptv_settings_ok_opens_full_screen, R.string.iptv_settings_ok_on_a_show_goes_straight_to_full)
        row(R.string.choice_name_overlay_details, R.string.iptv_settings_the_highlighted_channel_s_upcoming_shows_and_what, was = R.string.iptv_settings_overlay_show_schedule_and_details_beside_the_list)
        row(R.string.choice_name_browse_names, R.string.iptv_settings_picking_a_group_lands_on_the_channel_names, was = R.string.iptv_settings_land_on_channel_names_like_a_cable_box)
        row(R.string.choice_name_overlay, R.string.iptv_settings_left_while_watching_shows_channels_and_schedules_over, was = R.string.iptv_settings_overlay_mode)
        row(R.string.iptv_settings_channel_up_down_moves_within, R.string.iptv_settings_which_channels_up_and_down_or_ch_and)
        row(R.string.iptv_settings_channel_surfing_browse_before_switching, R.string.iptv_settings_up_down_and_ch_ch_show_what_s)
        row(R.string.iptv_settings_reverse_channel_up_down, R.string.iptv_settings_up_goes_to_the_previous_channel_instead_of)
        row(R.string.iptv_settings_quick_channels, R.string.iptv_settings_shortcuts_under_the_play_bar_press_ok_while)
        row(R.string.choice_name_backup_order, R.string.iptv_backup_order_row_subtitle, was = R.string.iptv_backup_order_title)
        row(R.string.iptv_settings_play_bar_background, R.string.iptv_settings_how_dark_the_play_bar_is_standard_or)
        row(R.string.iptv_settings_info_bar_stays_for, R.string.iptv_settings_how_long_the_show_info_stays_on_screen)
    }
    live(SettingsCategory.LIVE_TV, LiveTvPage.PLAYBACK, "picture") {
        row(R.string.iptv_settings_captions_on_by_default, R.string.iptv_settings_turns_captions_on_when_a_channel_has_them)
        row(R.string.iptv_audio_sync_settings, R.string.iptv_audio_sync_settings_hint)
        row(R.string.iptv_settings_audio_passthrough, R.string.iptv_settings_sends_dolby_audio_untouched_to_your_tv_or)
        row(R.string.iptv_settings_match_frame_rate, R.string.iptv_settings_switches_the_tv_to_the_video_s_frame)
        row(R.string.iptv_settings_pause_and_rewind_live_tv, R.string.iptv_settings_on_channels_without_catch_up_pausing_records_the)
        row(R.string.iptv_settings_faster_catch_up_skipping, R.string.iptv_settings_saves_a_replay_to_the_device_while_you)
        row(R.string.iptv_settings_prefer_hls_for_catch_up, R.string.iptv_settings_asks_xtream_providers_for_replays_in_hls_m3u8)
        row(R.string.iptv_settings_buffer_size, R.string.iptv_settings_larger_rides_out_a_slow_connection_or_provider)
        row(R.string.iptv_settings_adaptive_live_buffer, R.string.iptv_settings_adaptive_live_buffer_description)
        row(R.string.iptv_settings_reconnect_automatically, R.string.iptv_settings_tries_the_stream_again_by_itself_if_it)
        row(R.string.iptv_settings_switch_to_a_backup_channel, R.string.iptv_settings_backup_channel_description)
    }
    live(SettingsCategory.LIVE_TV, LiveTvPage.PLAYBACK, "opens") {
        row(R.string.choice_name_start_group, R.string.iptv_settings_open_live_tv_on_summary, was = R.string.iptv_settings_open_live_tv_on)
        row(R.string.choice_name_start_page, R.string.mui_set_open_tab_summary, was = R.string.mui_set_open_tab)
        row(R.string.iptv_settings_play_last_channel_in_the_preview, R.string.iptv_settings_opening_live_tv_starts_the_channel_you_watched)
        row(R.string.iptv_settings_start_in_full_screen, R.string.iptv_settings_the_first_time_you_open_live_tv_after)
    }
    live(SettingsCategory.LIVE_TV, LiveTvPage.PLAYBACK, "home_preview") {
        row(R.string.home_live_keep, R.string.home_live_keep_hint)
        row(R.string.home_live_rows, R.string.home_live_rows_hint)
        row(R.string.home_live_mute, R.string.home_live_mute_hint)
        row(R.string.home_live_timeout, R.string.home_live_timeout_hint)
    }
    live(SettingsCategory.LIVE_TV, LiveTvPage.PLAYBACK, "clock") {
        row(R.string.iptv_settings_show_clock, R.string.iptv_settings_a_clock_in_the_corner_while_you_watch)
        row(R.string.iptv_settings_24_hour_clock, R.string.iptv_settings_times_like_20_30_instead_of_8_30)
    }
    live(SettingsCategory.ON_DEMAND, LiveTvPage.ON_DEMAND, "on_demand_more") {
        row(R.string.iptv_settings_clean_vod_group_names, R.string.iptv_settings_clean_vod_group_names_description)
        row(R.string.iptv_settings_on_demand_in_streams, R.string.iptv_settings_your_provider_s_copy_offered_with_your_addon)
        row(R.string.iptv_settings_on_demand_tab_position, R.string.iptv_settings_where_its_tab_goes_in_the_stream_list)
        row(R.string.iptv_settings_let_auto_play_pick_on_demand, R.string.iptv_settings_only_when_its_tab_is_first_and_auto)
    }
    live(SettingsCategory.LIVE_TV, LiveTvPage.GUIDE, "listings") {
        row(R.string.iptv_settings_days_ahead, R.string.iptv_settings_how_far_into_the_future_the_guide_keeps)
        row(R.string.iptv_settings_past_shows_kept, R.string.iptv_settings_how_far_back_the_guide_keeps_shows_for)
    }
    live(SettingsCategory.LIVE_TV, LiveTvPage.INTEGRATION, "nuvio") {
        row(R.string.iptv_settings_card_shape, R.string.iptv_settings_match_your_launcher_s_row_wide_for_google)
        row(R.string.iptv_settings_live_tv_row_on_the_home_screen, R.string.iptv_settings_for_this_profile_tucked_above_your_top_row)
        row(R.string.iptv_settings_hide_channels_with_no_listings, R.string.iptv_settings_leaves_out_channels_showing_only_programming_or_no)
    }
    live(SettingsCategory.LIVE_TV, LiveTvPage.INTEGRATION, "search_streams") {
        row(R.string.iptv_settings_preview_channels_behind_search, R.string.iptv_settings_ok_on_a_channel_plays_it_behind_the)
    }
    group(SettingsCategory.ON_DEMAND, "sources") {
        row(R.string.stream_sort_sources, R.string.stream_sort_sources_sub)
        row(R.string.quality_low_groups_title, R.string.quality_low_groups_subtitle)
        row(R.string.quality_trusted_groups_title, R.string.quality_trusted_groups_subtitle)
        row(R.string.debrid_stream_size_range_title, R.string.debrid_stream_size_range_subtitle)
        row(R.string.quality_rules_reset_title, R.string.quality_rules_reset_subtitle)
    }
    group(SettingsCategory.ON_DEMAND, "seek_thumbnails") {
        row(R.string.iptv_thumbs_title, R.string.iptv_thumbs_subtitle)
        row(R.string.iptv_thumbs_include_4k, R.string.iptv_thumbs_include_4k_desc)
        row(R.string.iptv_thumbs_when_to_make)
        row(R.string.iptv_thumbs_storage_limit, R.string.iptv_thumbs_storage_limit_desc)
        row(R.string.iptv_thumbs_clear, R.string.iptv_thumbs_clear_desc)
    }
    group(SettingsCategory.ON_DEMAND, "watch_stats") {
        row(R.string.watch_stats_title, R.string.watch_stats_entry_detail)
    }
    live(SettingsCategory.LIVE_TV, LiveTvPage.MAIN, "tv_setup") {
        row(R.string.tv_setup_apply_title)
        row(R.string.playback_buffer_adaptive, R.string.playback_buffer_adaptive_sub)
    }
    live(SettingsCategory.LIVE_TV, LiveTvPage.MAIN, "webhooks") {
        row(R.string.webhook_title, R.string.webhook_local)
    }
    live(SettingsCategory.LIVE_TV, LiveTvPage.MAIN, "parental") {
        row(R.string.extras_parental, R.string.iptv_settings_locked_groups_and_categories_need_the_pin_to)
    }
    live(SettingsCategory.LIVE_TV, LiveTvPage.GUIDE, "reminders") {
        row(R.string.iptv_settings_upcoming_reminders, R.string.iptv_settings_set_from_a_show_s_info_in_the)
    }
    live(SettingsCategory.LIVE_TV, LiveTvPage.RECORDINGS, "recordings") {
        row(R.string.iptv_settings_save_recordings_to)
        row(R.string.iptv_settings_network_folder, R.string.iptv_settings_network_folder_row_subtitle)
        row(R.string.iptv_settings_skip_commercials, R.string.iptv_settings_skip_commercials_summary)
        row(R.string.iptv_dvr_detect, R.string.iptv_dvr_detect_summary)
        row(R.string.iptv_dvr_auto_skip, R.string.iptv_dvr_auto_skip_summary)
        row(R.string.iptv_settings_start_recording_early, R.string.iptv_settings_starts_this_long_before_the_show_in_case)
        row(R.string.iptv_settings_keep_recording_after, R.string.iptv_settings_keeps_going_this_long_after_the_show_in)
        row(R.string.iptv_settings_when_storage_runs_low)
        row(R.string.iptv_recording_optimization, R.string.iptv_recording_optimization_note)
    }
    live(SettingsCategory.LIVE_TV, LiveTvPage.MAIN, "connection") {
        row(R.string.iptv_settings_dns, R.string.iptv_settings_dns_subtitle)
    }
    live(SettingsCategory.LIVE_TV, LiveTvPage.MAIN, "help") {
        row(R.string.iptv_settings_crash_report, R.string.iptv_settings_the_last_time_the_app_crashed_froze_or)
        row(R.string.iptv_settings_start_up_report, R.string.iptv_settings_what_live_tv_did_while_loading_this_time)
    }
    group(SettingsCategory.TRACKING) {
        row(
            "Public Trakt comments (no login)",
            "Show read-only Trakt comments on Details pages without connecting a Trakt account."
        )
        row(
            "TMDB reviews",
            "Show TMDB reviews alongside Trakt comments (changes header to just Comments)."
        )
        row(
            "Trakt Client ID (1-slot multi-device)",
            "Paste your own Trakt Client ID so your TV, Desktop, and other devices share 1 connected app slot on Trakt."
        )
    }
    group(SettingsCategory.APPEARANCE) {
        row(R.string.appearance_amoled_mode, R.string.appearance_amoled_mode_subtitle)
        row(R.string.appearance_app_icon_and_banner, R.string.appearance_app_icon_and_banner_subtitle)
        row("Focus Zoom", "Zoom focused cards with a soft shadow instead of a colored focus ring.")
        row("Focus Zoom strength", "Choose Subtle, Medium, or Bold zoom for focused cards.")
        row("Ambient glow", "Show a soft color glow behind featured banners and hero art.")
        row("Liquid Glass UI", "Use translucent glass panels with crisp highlights across menus and player overlays.")
        row("Theme-colored profile ring", "Use each profile's theme color for its ring. Turn off for a plain white ring.")
        row("Show star & PRIMARY on main profile", "Show the gold star badge and PRIMARY label on your main profile.")
        row(R.string.appearance_font, R.string.appearance_font_subtitle)
        row(R.string.appearance_language, R.string.appearance_language_subtitle)
    }
    group(SettingsCategory.VPN) {
        row(VpnR.string.vpn_wireguard_title, VpnR.string.vpn_wireguard_detail)
        row(VpnR.string.vpn_openvpn_title, VpnR.string.vpn_openvpn_detail)
        row(VpnR.string.vpn_scope_title)
        row(VpnR.string.vpn_apply_title)
        row(VpnR.string.vpn_allow_lan, VpnR.string.vpn_allow_lan_detail)
        row(R.string.iptv_vpn_trailers_outside, R.string.iptv_vpn_trailers_outside_detail)
    }
    group(SettingsCategory.SPORTS, "teams") {
        row(R.string.iptv_sports_teams_leagues_follow)
        row(R.string.iptv_sports_arrange_my_sports, R.string.iptv_sports_arrange_my_sports_hint)
        row(R.string.choice_name_leagues_from, R.string.iptv_sports_your_region_hint, was = R.string.iptv_sports_your_region)
    }
    group(SettingsCategory.SPORTS, "watching") {
        row(R.string.iptv_sports_channel_checks, R.string.iptv_sports_channel_checks_hint)
        row(R.string.sports_hub_hide_scores, R.string.iptv_sports_hide_scores_hint)
        row(R.string.iptv_sports_score_info_bar, R.string.iptv_sports_score_info_bar_hint)
        row(R.string.iptv_sports_pinned_scoreboards, R.string.iptv_sports_pinned_scoreboards_hint)
        row(R.string.iptv_sports_goal_popups, R.string.iptv_sports_goal_popups_hint)
        row(R.string.choice_name_simple_cards, R.string.iptv_sports_plain_rows_hint, was = R.string.iptv_sports_plain_rows)
        row(R.string.iptv_sports_spread, R.string.iptv_sports_spread_hint)
        row(R.string.iptv_sports_video_window, R.string.iptv_sports_video_window_hint)
        row(R.string.iptv_sports_only_my_channels, R.string.iptv_sports_only_my_channels_hint)
        row(R.string.iptv_sports_best_channel_first, R.string.iptv_sports_best_channel_first_hint)
    }
    group(SettingsCategory.SPORTS, "reminders") {
        row(R.string.iptv_sports_remind_my_teams, R.string.iptv_sports_remind_my_teams_hint)
        row(R.string.iptv_sports_auto_switch_game, R.string.iptv_sports_auto_switch_game_hint)
        row(R.string.iptv_sports_scoring_alerts, R.string.iptv_sports_scoring_alerts_hint)
    }
    group(SettingsCategory.SPORTS, "channels") {
        row(R.string.iptv_sports_find_channels_again, R.string.iptv_sports_find_channels_again_hint)
        row(R.string.iptv_sports_channels_from_title)
        row(R.string.iptv_sports_preferred_groups)
        row(R.string.iptv_sports_your_channel_links, R.string.iptv_sports_your_channel_links_hint)
        row(R.string.iptv_sports_forget_fixes, R.string.iptv_sports_forget_fixes_hint)
    }
    group(SettingsCategory.SPORTS, "replays") {
        row(R.string.iptv_sports_show_highlights, R.string.iptv_sports_show_highlights_hint)
        row(R.string.iptv_sports_show_condensed, R.string.iptv_sports_show_condensed_hint)
    }
    group(SettingsCategory.DOWNLOADS) {
        row(R.string.dls_movies, R.string.dls_movies_hint)
        if (com.nuvio.tv.mediaextras.VIDEOS_AVAILABLE) row(R.string.dls_videos, R.string.dls_videos_hint)
        row(R.string.dl_music_tab, R.string.dls_music_hint)
        if (com.nuvio.tv.mediaextras.VIDEOS_AVAILABLE) row(R.string.dls_video_quality, R.string.dls_video_quality_hint)
        row(R.string.dls_song_quality, R.string.dls_song_quality_hint)
        row(R.string.dls_drive, R.string.dls_drive_hint)
        row(R.string.dls_show_button, R.string.dls_show_button_hint)
    }
    group(SettingsCategory.MUSIC) {
        row(R.string.media_music_enabled, R.string.media_music_hint)
        row(R.string.media_music_while_browsing, R.string.media_browse_hint)
        row(R.string.media_music_background_play, R.string.media_music_background_play_hint)
        row(R.string.music_settings_audio_quality)
        row(R.string.music_settings_sleep_timer, R.string.music_settings_pauses_after)
        row(R.string.music_settings_equalizer)
        row(R.string.music_settings_download_quality)
        row(R.string.music_integrations_title, R.string.music_integrations_subtitle)
    }
    if (com.nuvio.tv.mediaextras.VIDEOS_AVAILABLE) group(SettingsCategory.NUTUBE) {
        row(R.string.media_videos_enabled, R.string.media_videos_hint)
        row(R.string.nutube_sign_in, R.string.nutube_set_sign_in_sub)
        row(R.string.nutube_set_quality, R.string.nutube_set_quality_sub)
        row(R.string.nutube_set_hide_shorts, R.string.nutube_set_hide_shorts_sub)
    }
    group(SettingsCategory.SIDE_MENU) {
        row(R.string.iptv_settings_open_the_app_on, R.string.iptv_settings_open_the_app_on_subtitle)
        row("Floating top bar navigation", "Show the floating pill bar at the top instead of the left sidebar")
        row("Match top bar to theme", "Apply the selected app theme colors to the floating top bar, avatar ring, and clock")
        if (com.nuvio.tv.mediaextras.VIDEOS_AVAILABLE) row(R.string.media_videos_enabled, R.string.media_videos_hint)
        row(R.string.media_music_enabled, R.string.media_music_hint)
        row(R.string.iptv_settings_line_above_live_tv, R.string.iptv_settings_line_above_live_tv_subtitle)
        row(R.string.iptv_settings_shrink_the_menu_to_fit, R.string.iptv_settings_shrink_the_menu_to_fit_subtitle)
    }
    group(SettingsCategory.CALENDAR) {
        row(R.string.iptv_settings_new_episode_cards, R.string.iptv_settings_new_episode_cards_subtitle)
        row(R.string.iptv_settings_your_shows_in_upcoming_row, R.string.iptv_settings_your_shows_in_upcoming_row_subtitle)
        row(R.string.iptv_settings_games_for_teams_you_follow, R.string.iptv_settings_games_for_teams_you_follow_subtitle)
        row(R.string.iptv_settings_hide_spoilers, R.string.iptv_settings_hide_spoilers_subtitle)
        row(R.string.iptv_settings_opens_in, R.string.iptv_settings_opens_in_subtitle)
        row(R.string.iptv_settings_picking_an_episode_in_your_guide, R.string.iptv_settings_picking_an_episode_subtitle)
        row(R.string.iptv_settings_saved_channels, R.string.iptv_settings_saved_channels_subtitle)
        row(R.string.iptv_settings_your_country, R.string.iptv_settings_your_country_subtitle)
        row(R.string.iptv_settings_airing_today_leave_out_news, R.string.iptv_settings_also_sports_and_panel_shows)
    }
    if (essentialMode) {
        group(SettingsCategory.PLAYBACK) {
            row(R.string.essential_stream_selection, R.string.essential_stream_selection_subtitle)
            row(R.string.essential_autoplay_next_episode, R.string.essential_autoplay_next_episode_subtitle)
            row(R.string.autoplay_post_play_recommendations, R.string.autoplay_post_play_recommendations_sub)
            row(R.string.essential_p2p_streams, R.string.essential_p2p_streams_subtitle)
            row(R.string.essential_subtitle_language, R.string.essential_subtitle_language_subtitle)
            row(R.string.sub_use_forced_subtitles, R.string.sub_use_forced_subtitles_desc)
            row(R.string.essential_audio_language, R.string.essential_audio_language_subtitle)
            row(R.string.audio_decoder_priority, R.string.audio_decoder_controls)
        }
    } else {
        playback(PlaybackSection.PLAYER) {
            row(R.string.playback_default_player)
            row(R.string.playback_internal_player_engine)
            row(R.string.playback_auto_switch_internal_player_on_error)
            row(R.string.playback_release_decoder_on_background, R.string.playback_release_decoder_on_background_sub)
            row(R.string.playback_external_forward_subtitles, R.string.playback_external_forward_subtitles_sub)
            row(R.string.playback_external_send_skip_segments, R.string.playback_external_send_skip_segments_sub)
        }
        playback(PlaybackSection.SKIP_SEGMENTS) {
            row(R.string.playback_skip_intro, R.string.playback_skip_intro_sub)
            row(R.string.playback_recognize_openings, R.string.playback_recognize_openings_sub)
            row(R.string.playback_share_openings, R.string.playback_share_openings_sub)
        }
        playback(PlaybackSection.PLAYER_INTERFACE) {
            row(R.string.playback_loading_overlay, R.string.playback_loading_overlay_sub)
            row(R.string.playback_show_loading_status, R.string.playback_show_loading_status_sub)
            row(R.string.playback_pause_overlay, R.string.playback_pause_overlay_sub)
            row(R.string.playback_osd_clock, R.string.playback_show_clock_sub)
            row(R.string.playback_parental_guide, R.string.playback_parental_guide_sub)
            row(R.string.playback_exo_chapters_title, R.string.playback_exo_chapters_sub)
            row(R.string.playback_chapter_title_title, R.string.playback_chapter_title_sub)
        }
        playback(PlaybackSection.AUDIO) {
            row(R.string.audio_preferred_lang)
            row(R.string.sub_secondary_lang)
            row(R.string.audio_skip_silence, R.string.audio_skip_silence_sub)
            row(R.string.audio_night_mode, R.string.audio_night_mode_sub)
            row(R.string.audio_remember_delay_per_device, R.string.audio_remember_delay_per_device_sub)
            row(R.string.audio_decoder_priority)
            row(R.string.audio_enable_downmix_title, R.string.audio_enable_downmix_subtitle)
            row(R.string.audio_number_of_channels)
            row(R.string.audio_tunneled, R.string.audio_tunneled_sub)
            row(R.string.audio_force_optical_passthrough, R.string.audio_force_optical_passthrough_sub)
        }
        playback(PlaybackSection.SUBTITLES) {
            row(R.string.sub_preferred_lang)
            row(R.string.sub_secondary_lang)
            row(R.string.sub_use_forced_subtitles, R.string.sub_use_forced_subtitles_desc)
            row(R.string.sub_show_only_preferred_languages)
            row(R.string.sub_strip_sdh, R.string.sub_strip_sdh_desc)
            row(R.string.sub_appearance, R.string.sub_appearance_desc)
            row(R.string.sub_hdr_style, R.string.sub_hdr_style_sub)
            row(R.string.sub_hdr_dim_player_controls, R.string.sub_hdr_dim_player_controls_sub)
            row(R.string.sub_libass, R.string.sub_libass_sub)
        }
        playback(PlaybackSection.VIDEO) {
            row(R.string.playback_afr_mode)
            row(R.string.playback_resolution_matching)
            row(R.string.dv7_handling_title)
            row(R.string.audio_dv5_to_dv81_title, R.string.audio_dv5_to_dv81_sub)
            row(R.string.audio_zero_dovi_l5_title, R.string.audio_zero_dovi_l5_sub)
            row(R.string.audio_strip_hdr10plus_title, R.string.audio_strip_hdr10plus_sub)
            row(R.string.playback_true_black_letterbox, R.string.playback_true_black_letterbox_sub)
            row(R.string.audio_mpv_hwdec_title)
            row(R.string.audio_mpv_hi10p_gnext_sw_title, R.string.audio_mpv_hi10p_gnext_sw_subtitle)
        }
        playback(PlaybackSection.BUFFER_NETWORK) {
            row(R.string.playback_net_nuvio_performance_mode, R.string.playback_net_nuvio_performance_mode_sub)
            row(R.string.playback_buffer_custom, R.string.playback_buffer_custom_sub)
            row(R.string.playback_net_custom, R.string.playback_net_custom_sub)
        }
        playback(PlaybackSection.STREAM_SELECTION) {
            row(R.string.autoplay_stream_selection)
            row(R.string.autoplay_regex_title)
            row(R.string.autoplay_fallback_next_source)
            row(R.string.autoplay_scope)
            row(R.string.autoplay_preload_next_episode, R.string.autoplay_preload_next_episode_sub)
            row(R.string.autoplay_reuse_last_link, R.string.autoplay_reuse_last_link_sub)
        }
        playback(PlaybackSection.UP_NEXT) {
            row(R.string.autoplay_next_episode, R.string.autoplay_next_episode_sub)
            row(R.string.autoplay_next_episode_fallback, R.string.autoplay_next_episode_fallback_sub)
            row(R.string.autoplay_threshold_mode)
            row(R.string.still_watching_setting_title, R.string.still_watching_setting_sub)
            row(R.string.autoplay_prefer_binge_group, R.string.autoplay_prefer_binge_group_sub)
            row(R.string.autoplay_reuse_binge_group, R.string.autoplay_reuse_binge_group_sub)
            row(R.string.autoplay_post_play_recommendations, R.string.autoplay_post_play_recommendations_sub)
        }
    }
    if (!essentialMode) layout(LayoutSection.HOME_LAYOUT) {
            row(R.string.layout_fullscreen_hero_backdrop, R.string.layout_fullscreen_hero_backdrop_sub)
            row(R.string.layout_background_mode, R.string.layout_background_mode_sub)
            row(R.string.layout_classic_focus_gradient, R.string.layout_classic_focus_gradient_sub)
            row(R.string.layout_show_hero, R.string.layout_show_hero_sub)
            row("Hero Banner on Home", "Show the featured banner at the top of Home.")
            row("Hero Banners in Collections", "Show the featured banner inside collection pages.")
            row("Hero Banner style", "Choose Clean (rounded card) or Full bleed (edge-to-edge).")
            row("Home Hero Banner sources", "Pick 1, 2, or more catalog rows to feed the Home Hero Banner.")
            row("Shuffle Home Hero Banner", "Shuffle once each time you open the app.")
            row("Collections Hero Banner sources", "Pick 1, 2, or more catalog tabs to feed Collection Hero Banners.")
            row("Shuffle Collections Hero Banner", "Shuffle once each time you open the app.")
    }
    if (!essentialMode) layout(LayoutSection.HOME_CONTENT) {
            row(R.string.layout_poster_labels, R.string.layout_modern_poster_labels_sub)
            row(R.string.layout_addon_name, R.string.layout_addon_name_sub)
            row(R.string.layout_catalog_type, R.string.layout_catalog_type_sub)
            row(R.string.layout_hide_unreleased, R.string.layout_hide_unreleased_sub)
            row(R.string.layout_overall_ratings)
            row(R.string.layout_hero_description_auto_scroll, R.string.layout_hero_description_auto_scroll_sub)
    }
    if (!essentialMode) layout(LayoutSection.SIDEBAR) {
            row("Top Bar navigation", "Show the floating pill bar at the top instead of the left sidebar.")
            row("Match top bar to theme", "Apply the selected app theme colors to the floating top bar.")
            row(R.string.layout_modern_sidebar, R.string.layout_modern_sidebar_sub)
            row(R.string.layout_modern_sidebar_blur, R.string.layout_modern_sidebar_blur_sub)
            row(R.string.layout_hide_floating_pill, R.string.layout_hide_floating_pill_sub)
            row(R.string.layout_collapse_sidebar, R.string.layout_collapse_sidebar_sub)
    }
    if (!essentialMode) layout(LayoutSection.CONTINUE_WATCHING) {
            row(R.string.layout_cw_enabled, R.string.layout_cw_enabled_sub)
            row(R.string.layout_next_up_furthest_episode, R.string.layout_next_up_furthest_episode_sub)
            row(R.string.layout_show_unaired_next_up, R.string.layout_show_unaired_next_up_sub)
            row(R.string.layout_cw_click_action, R.string.layout_cw_click_action_sub)
            row(R.string.layout_cw_sort_mode, R.string.layout_cw_sort_mode_sub)
    }
    if (!essentialMode) layout(LayoutSection.POSTER_CARD) {
            row(R.string.layout_landscape_posters, R.string.layout_landscape_posters_sub)
            row(R.string.layout_always_show_landscape_clearlogo, R.string.layout_always_show_landscape_clearlogo_sub)
    }
    if (!essentialMode) layout(LayoutSection.DETAIL_PAGE) {
            row(R.string.layout_background_mode, R.string.layout_background_mode_sub)
            row(R.string.layout_episode_options_overlay, R.string.layout_episode_options_overlay_sub)
            row(R.string.random_episode_title, R.string.layout_random_episode_sub)
            row(R.string.layout_season_posters, R.string.layout_season_posters_sub)
            row(R.string.layout_blur_unwatched, R.string.layout_blur_unwatched_sub)
            row(R.string.layout_episode_ratings, R.string.layout_episode_ratings_sub)
            row(R.string.audio_autoplay_trailers, R.string.audio_autoplay_trailers_sub)
            row(R.string.layout_trailer_play_in_background, R.string.layout_trailer_play_in_background_sub)
            row(R.string.layout_trailer_pause_on_scroll, R.string.layout_trailer_pause_on_scroll_sub)
            row(R.string.layout_trailer_4k, R.string.layout_trailer_4k_sub)
            row(R.string.layout_trailer_subtitles, R.string.layout_trailer_subtitles_sub)
            row(R.string.layout_trailer_button, R.string.layout_trailer_button_sub)
            row(R.string.layout_prefer_external_meta, R.string.layout_prefer_external_meta_sub)
            row(R.string.layout_show_full_release_date, R.string.layout_show_full_release_date_sub)
            row("Arrange details sections", "Reorder or hide Episodes, Cast & Related, Comments, Show/Movie Details, and Networks.")
            row("Show / Movie Details", "Status, Release Info, Runtime, Certification, Origin Country, Original Language")
    }
    if (!essentialMode) layout(LayoutSection.STREAMS) {
            row(R.string.settings_stream_size_badges_title, R.string.settings_stream_size_badges_description)
            row(R.string.settings_stream_badge_position_title)
            row(R.string.settings_stream_badge_urls_title)
            row(R.string.settings_stream_badges_in_player_title, R.string.settings_stream_badges_in_player_description)
            row(R.string.settings_stream_player_badges_title)
            row(R.string.settings_stream_addon_logo_title, R.string.settings_stream_addon_logo_description)
    }
}.distinctBy { Triple(it.category, it.title, it.destination) }

private class SettingsSearchGroup(
    private val destination: SettingsSearchDestination,
    private val breadcrumb: String,
    private val string: (Int) -> String,
    private val add: (SettingsSearchResult) -> Unit,
) {
    /** [was] is the row's earlier name, which search still finds. */
    fun row(@StringRes title: Int, @StringRes description: Int? = null, @StringRes was: Int? = null) =
        row(string(title), description?.let(string).orEmpty(), was?.let(string).orEmpty())

    fun row(title: String, description: String = "", was: String = "") {
        add(SettingsSearchResult(destination.category, title, breadcrumb, description, destination, was))
    }
}
