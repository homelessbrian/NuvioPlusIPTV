/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.tv.settings.sharing

import android.content.Context
import android.content.SharedPreferences
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.float
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Only persistent choices. The music file also contains a local download owner ID. */
internal object MediaSharing {
    const val MUSIC = "media:music"
    const val NUTUBE = "media:nutube"

    fun owns(owner: String) = owner == MUSIC || owner == NUTUBE

    private fun field(
        owner: String, key: String, label: String, section: String, type: String, performance: Boolean = false
    ) = SharingField(
        owner, key, label, if (owner == MUSIC) SharingCategory.MUSIC else SharingCategory.NUTUBE,
        section, profiled = true, performance = performance, valueType = type
    )

    val fields = listOf(
        field(MUSIC, "audio_quality", "Audio quality", "Audio and playback", "str"),
        field(MUSIC, "autoplay", "Autoplay", "Audio and playback", "b"),
        field(MUSIC, "skip_silence", "Skip silence", "Audio and playback", "b"),
        field(MUSIC, "playback_speed", "Playback speed", "Audio and playback", "f"),
        field(MUSIC, "fade_seconds", "Track transition", "Audio and playback", "i"),
        field(MUSIC, "equalizer_preset", "Equalizer", "Audio and playback", "str", performance = true),
        field(MUSIC, "prefer_addon_sources", "Prefer add-on sources", "Audio and playback", "b"),
        field(MUSIC, "download_quality", "Download quality", "Downloads", "str"),
        field(MUSIC, "wifi_only_downloads", "Wi-Fi only", "Downloads", "b"),
        field(NUTUBE, "preferred_height", "Preferred quality", "Video playback", "i", performance = true),
        field(NUTUBE, "autoplay_next", "Autoplay next video", "Video playback", "b"),
        field(NUTUBE, "playback_speed", "Playback speed", "Video playback", "f"),
        field(NUTUBE, "volume_offset_db", "Volume adjustment", "Video playback", "i", performance = true),
        field(NUTUBE, "codec_preference", "Video codec", "Video playback", "str", performance = true),
        field(NUTUBE, "compatibility_mode", "Compatibility mode", "Video playback", "str", performance = true),
        field(NUTUBE, "auto_subtitles", "Automatic subtitles", "Video playback", "b"),
        field(NUTUBE, "hide_shorts", "Hide Shorts", "Feed and layout", "b"),
        field(NUTUBE, "hidden_keywords", "Hidden keywords", "Feed and layout", "s"),
        field(NUTUBE, "hidden_channels", "Hidden channels", "Feed and layout", "s"),
        field(NUTUBE, "hide_watched", "Hide watched videos", "Feed and layout", "b"),
        field(NUTUBE, "hide_upcoming", "Hide upcoming videos", "Feed and layout", "b"),
        field(NUTUBE, "video_previews", "Video previews", "Feed and layout", "b", performance = true),
        field(NUTUBE, "content_region", "Content region", "Feed and layout", "str"),
        field(NUTUBE, "poster_columns", "Poster columns", "Feed and layout", "i"),
        field(NUTUBE, "show_clock", "Show clock", "Feed and layout", "b"),
        field(NUTUBE, "pinned_playlists", "Pinned playlists", "Feed and layout", "s"),
        field(NUTUBE, "continue_watching_home", "Continue Watching on Home", "Feed and layout", "b"),
        field(NUTUBE, "dearrow_titles", "DeArrow titles", "Feed and layout", "b"),
        field(NUTUBE, "dearrow_thumbnails", "DeArrow thumbnails", "Feed and layout", "b"),
        field(NUTUBE, "hidden_tabs", "Hidden tabs", "Tabs", "s"),
        field(NUTUBE, "tab_order", "Tab order", "Tabs", "str"),
        field(NUTUBE, "remember_last_tab", "Remember last tab", "Tabs", "b"),
        field(NUTUBE, "sponsorblock_enabled", "Enable SponsorBlock", "SponsorBlock", "b"),
        field(NUTUBE, "sponsorblock_categories", "Categories to skip", "SponsorBlock", "s"),
        field(NUTUBE, "sponsorblock_notice", "Show skip notice", "SponsorBlock", "b"),
        field(NUTUBE, "sponsorblock_ask", "Ask before skipping", "SponsorBlock", "b"),
        field(NUTUBE, "chat_position", "Position", "Live chat", "str"),
        field(NUTUBE, "chat_size", "Size", "Live chat", "str"),
        field(NUTUBE, "chat_text_color", "Message color", "Live chat", "i"),
        field(NUTUBE, "chat_name_color", "Name color", "Live chat", "i"),
        field(NUTUBE, "chat_background_opacity", "Background opacity", "Live chat", "i"),
    ).filter { it.owner != NUTUBE || com.nuvio.tv.mediaextras.VIDEOS_AVAILABLE }

    /** Profile IDs start at 1. Slot 0 is the shared copy and participates in account cleanup. */
    fun file(owner: String, slot: Int): String = when (owner) {
        MUSIC -> "nuvio_music_settings_p$slot"
        NUTUBE -> "youtube_settings_$slot"
        else -> error("Unknown media settings owner")
    }

    fun slot(owner: String, key: String, profile: Int, rules: SharingRules): Int {
        require(profile != 0)
        if (profile < 0) return profile // Keep temporary profiles isolated.
        val field = SharingCatalog.byId["$owner/$key"] ?: return profile
        return if (rules.scope(field, profile) == SharingScope.ALL_PROFILES) 0 else profile
    }

    fun store(context: Context, owner: String, slot: Int): SharedPreferences =
        context.getSharedPreferences(file(owner, slot), Context.MODE_PRIVATE)

    fun preferences(context: Context, owner: String, key: String, profile: Int): SharedPreferences =
        store(context, owner, slot(owner, key, profile, SharingPolicy.current))

    fun validate(field: SharingField, value: JsonElement) {
        if (field.key == "playback_speed") {
            val speed = value.jsonObject.getValue("v").jsonPrimitive.float
            require(speed in (if (field.owner == MUSIC) 0.5f..2f else 0.25f..2f)) { "Invalid playback speed" }
        }
    }
}
