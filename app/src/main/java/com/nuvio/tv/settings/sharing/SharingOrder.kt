package com.nuvio.tv.settings.sharing

/**
 * How Profiles & Sync lists the settings: groups in the same order as the Settings menu, the big
 * mixed headings split into clearer ones, and rows that aren't real choices left out of the list
 * (they still follow their group's "All settings in this group" choice). Rows are sorted A–Z by
 * the screen, using the translated names.
 */
internal object SharingOrder {
    /** Same order as the Settings menu. */
    val categories: List<SharingCategory> = listOf(
        SharingCategory.PROFILES, SharingCategory.APPEARANCE, SharingCategory.HOME, SharingCategory.PLAYBACK,
        SharingCategory.REMOTE, SharingCategory.CHANNELS, SharingCategory.GUIDE, SharingCategory.RECORDINGS,
        SharingCategory.ON_DEMAND, SharingCategory.SPORTS, SharingCategory.MUSIC, SharingCategory.NUTUBE,
        SharingCategory.NETWORK, SharingCategory.SERVICES,
        SharingCategory.ADVANCED,
    )

    /** Remembered screen state, old copies of settings and test switches: not shown as rows. */
    private val hiddenKeys: Set<String> = setOf(
        "live/collapsed_playlists", "shared:multiview/collapsed_playlists", "live/panel_row_last",
        "profile:player_settings/next_episode_threshold_minutes_before_end",
        "profile:player_settings/next_episode_threshold_percent",
        "profile:player_settings/parallel_chunk_size_mb",
        "profile:player_settings/resize_mode",
        "profile:player_settings/enable_buffer_logs",
        "global:diagnostic_preferences/sync_code_features_enabled",
        "global:diagnostic_preferences/account_tab_enabled",
        // Nuvio removed this switch (1.2.0-beta.7); old backups still carry it.
        "shared:nuvio_tv_autosync/automatic_subtitle_sync_aggressive_mode",
        // Music's Wi-Fi-only download switch was removed (downloads use any connection).
        "media:music/wifi_only_downloads",
        // Old switches nothing reads any more, and classic-look settings the Modern Interface
        // replaced (kept stored so old backups still restore).
        "live/developer_tools", "live/compact_rows", "live/launcher_rows", "live/search_everything_catalog",
        "live/show_in_search", "live/solid_highlight", "live/start_on_live_tv", "live/home_row_above_cw",
        "live/guide_size", "live/guide_info_background",
        "live/guide_search_catalog", "live/guide_search_live", "live/guide_search_ondemand",
    )

    fun shown(field: SharingField): Boolean = field.id !in hiddenKeys

    fun fields(category: SharingCategory): List<SharingField> = SharingCatalog.fields.filter { it.category == category }

    /** The heading a setting is listed under. */
    fun section(field: SharingField): String = when (field.section) {
        CHANNELS -> channelSections[field.key] ?: CHANNELS
        BUFFERING -> bufferingSections[field.key] ?: BUFFERING
        PLAYER -> if (isAutoplay(field.key)) AUTOPLAY else PLAYER
        AUDIO_SUBS -> if (field.key in languageKeys) AUDIO_SUBS else SUBTITLE_LOOK
        else -> field.section
    }

    const val PLAYLISTS = "Playlists"
    const val BACKUPS = "Backup channels"
    const val LIST_LOOK = "Channel list look"
    const val PLAY_BAR = "Play bar & Quick Channels"
    const val SEARCH = "Search"
    const val START = "Start-up & switching channels"
    const val HOME_SCREEN = "TV home screen"
    const val AUDIO_OUT = "Audio output"
    const val VIDEO_HDR = "Video & HDR"
    const val AUTOPLAY = "Sources, autoplay & next episode"
    const val SUBTITLE_LOOK = "Subtitle look"

    private const val CHANNELS = "Channels, groups & favorites"
    private const val BUFFERING = "Buffering & device performance"
    private const val PLAYER = "Player preferences"
    private const val AUDIO_SUBS = "Audio & subtitles"

    private fun group(section: String, vararg keys: String) = keys.associateWith { section }

    private val channelSections: Map<String, String> =
        group(PLAYLISTS, "playlists", "playlist_refresh_hours", "hidden_playlists", "show_import_progress", "hide_stray_entries", "logo_sources_off", "collapsed_playlists") +
        group(BACKUPS, "auto_backup_channel", "backup_group_by", "backup_group_order", "backup_quality_order", "backup_source_order") +
        group(LIST_LOOK, "compact_rows", "mark_playing_channel", "panel_background", "picture_shapes", "show_channel_logos", "show_channel_names",
            "show_channel_numbers", "show_episode_numbers", "show_group_counts", "group_icons", "show_posters", "show_preview", "show_program_details",
            "show_program_times", "show_quality_badges", "small_header", "solid_highlight", "two_line_channel_names", "simple_live_tv",
            "overlay_mode", "overlay_keep_open", "overlay_show_details", "phone_channel_logos", "phone_channel_names", "phone_channel_numbers",
            "phone_ondemand_artwork_source") +
        group(PLAY_BAR, "banner_seconds", "bar_hidden", "panel_row", "panel_row_last", "panel_row_lists", "panel_row_opens", "show_playlist_in_info") +
        group(SEARCH, "browse_by_channel_name", "search_order", "search_results_view", "search_start_guide", "search_start_ondemand", "search_everything_catalog", "search_preview", "show_in_search") +
        group(START, "auto_play_last", "start_on_live_tv", "start_page", "open_group", "open_live_tv_tab", "zap_mode", "channel_surf", "reverse_zap", "black_while_changing",
            "fullscreen_on_select", "resume_in_preview") +
        group(HOME_SCREEN, "launcher_card_shape", "launcher_rows")

    private val bufferingSections: Map<String, String> =
        group(AUDIO_OUT, "audio_amplification_db", "audio_output_channels", "center_mix_level_db", "downmix_enabled", "downmix_lfe_level",
            "downmix_normalization_enabled", "force_optical_passthrough", "maintain_original_audio_on_downmix", "night_mode",
            "persist_audio_amplification", "skip_silence") +
        group(VIDEO_HDR, "dv7_handling_mode", "dv7_libdovi_mode_override", "experimental_dv5_to_dv81_enabled",
            "experimental_dv7_to_dv81_preserve_mapping_enabled", "map_dv7_to_hevc", "strip_hdr10plus_sei", "frame_rate_matching",
            "frame_rate_matching_mode", "resolution_matching_enabled", "zero_dovi_level5", "tunneled_surface_fill", "tunneling_enabled",
            "mpv_hardware_decode_mode", "android_libmpv_hardware_decoding_enabled", "android_libmpv_video_output", "decoder_priority") +
        group(AUTOPLAY, "stream_low_quality_groups", "stream_quality_rules", "stream_reuse_last_link_cache_hours", "preload_next_episode_sources")

    private fun isAutoplay(key: String) =
        key.startsWith("stream_") || key.startsWith("next_episode_") || key.startsWith("still_watching") || key.startsWith("post_play_")

    private val languageKeys: Set<String> = setOf(
        "preferred_audio_language", "secondary_preferred_audio_language", "subtitle_preferred_language", "subtitle_secondary_language",
        "preferred_subtitle_language", "secondary_preferred_subtitle_language", "subtitle_show_only_preferred_languages",
        "subtitle_use_forced_subtitles", "subtitle_strip_sdh", "subtitle_organization_mode", "external_player_forward_subtitles", "night_mode",
    )
}
