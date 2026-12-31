package com.nuvio.tv.livetv.sync

import com.nuvio.tv.settings.sharing.AccountSwitches
import com.nuvio.tv.settings.sharing.SharingPolicy
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/** Groups of eligible settings controlled by Setup Sync. */
enum class SyncPart(val label: String, val description: String, val defaultOn: Boolean) {
    LOGINS("Playlists and logins", "Your IPTV links, usernames and passwords. Stored encrypted.", true),
    VPN("VPN profiles and protection", "VPN configurations, selected profile and automatic protection scope.", true),
    FAVORITES("Favorites and groups", "Favorite channels, hidden channels and group order.", true),
    HOME_ROWS("Home rows", "Live TV, Sports and On Demand rows you added to Home. Shared with your phone too.", true),
    SPORTS("Sports", "Followed teams and leagues, and your league list.", true),
    CALENDAR("Calendar", "Followed and hidden shows.", true),
    BEHAVIOR("Behavior and options", "Playback and seek preview settings, guide refresh, recording, sorting, search and Calendar. Compatible options are shared with your phone.", true),
    LOOK("Look and layout", "Themes, menu, card styles and other visual options, kept the same on your TVs. Turn off to keep each TV its own.", true)
}

/** Account switches take precedence over old device-local preferences.
 * The Setup Sync master switch remains local. Disabled values stay on each device. */
internal class SyncParts(private val store: SharedPreferences) {

    init {
        // Behavior and options became their own part: the first time, take the saved copy's values for it.
        if (!store.getBoolean(BEHAVIOR_SEEN, false)) {
            store.edit().putBoolean(BEHAVIOR_SEEN, true).putBoolean(FRESH + SyncPart.BEHAVIOR.name, true).apply()
        }
        // Home rows became their own part (they were in Look and layout). A TV that kept its look to
        // itself kept its rows to itself too: the first time, its rows are combined with the saved ones.
        if (!store.getBoolean(HOME_ROWS_SEEN, false)) {
            val lookWasOff = !store.getBoolean(KEY + SyncPart.LOOK.name, SyncPart.LOOK.defaultOn)
            store.edit().putBoolean(HOME_ROWS_SEEN, true).also {
                if (lookWasOff) it.putBoolean(FRESH + SyncPart.HOME_ROWS.name, true)
            }.apply()
        }
    }

    fun isOn(part: SyncPart): Boolean {
        AccountSwitches.part(SharingPolicy.current, part.name)?.let { return it }
        if (part == SyncPart.VPN && SharingPolicy.initialized) {
            val field = SharingPolicy.field("live", "vpn_profiles_v1") ?: return false
            return SharingPolicy.current.canSync(field, 1)
        }
        return store.getBoolean(KEY + part.name, part.defaultOn)
    }

    fun choose(part: SyncPart, on: Boolean) {
        val before = SharingPolicy.current
        SharingPolicy.saveNow(AccountSwitches.choosePart(before, part.name, on), before.revision)
    }

    fun isOff(part: SyncPart): Boolean = !isOn(part)

    fun enabled(): Set<SyncPart> = SyncPart.values().filter { isOn(it) }.toSet()

    /**
     * Turns a part on or off on this device. A part just turned on takes the saved copy's values
     * for what the copy has (see [freshen]), so this device doesn't overwrite what other devices
     * changed meanwhile.
     */
    fun set(part: SyncPart, on: Boolean) {
        if (isOn(part) == on) return
        store.edit().putBoolean(KEY + part.name, on).putBoolean(FRESH + part.name, on).apply()
    }

    private fun allOn() = SyncPart.values().all { isOn(it) }

    private fun keyIsOn(key: String): Boolean =
        !DeviceSettingsBackup.isRecordingOptimization(key) &&
            !key.startsWith(TvSharedSettingsSync.OTHER_PLATFORM) && (partOf(key)?.let { isOn(it) } ?: true)

    /** [data] without the parts that are off. */
    private fun json(data: JSONObject): kotlinx.serialization.json.JsonObject {
        // keep() normally carries disabled settings forward from the other device.
        // Exclude legacy encoder choices on both sides before that fallback can run.
        val portable = if (data.keys().asSequence().any(DeviceSettingsBackup::isRecordingOptimization)) {
            DeviceSettingsBackup.withoutRecordingOptimization(data)
        } else data
        return kotlinx.serialization.json.Json.parseToJsonElement(portable.toString()) as kotlinx.serialization.json.JsonObject
    }
    fun strip(data:JSONObject)=JSONObject(com.nuvio.tv.settings.sharing.SharingTransfer.live(json(data),legacy=::keyIsOn,strip=true).toString())
    fun keep(view:JSONObject,from:JSONObject)=JSONObject(com.nuvio.tv.settings.sharing.SharingTransfer.live(json(view),json(from),::keyIsOn).toString())
    fun freshen(local:JSONObject,remote:JSONObject)=keep(freshenLegacy(local,remote),local)

    /** Keep unrelated phone settings intact. A stale badge copy alone can require one write. */
    fun cloudUploadIfChanged(merged: JSONObject, remoteView: JSONObject, remote: JSONObject): JSONObject? {
        val upload = if (merged.toString() == remoteView.toString()) remote else keep(merged, remote)
        return GuideBadgeSync.forMobile(merged, upload).takeUnless { it === remote }
    }

    private fun stripLegacy(data: JSONObject): JSONObject {
        if (allOn() && data.keys().asSequence().all(::keyIsOn)) return data
        val out = JSONObject()
        data.keys().forEach { k -> if (keyIsOn(k)) out.put(k, data.get(k)) }
        return out
    }

    /** [view] plus the entries of the parts that are off, taken from [from]. */
    private fun keepLegacy(view: JSONObject, from: JSONObject): JSONObject {
        if (allOn() && from.keys().asSequence().all(::keyIsOn) &&
            view.keys().asSequence().none(DeviceSettingsBackup::isRecordingOptimization)) return view
        val out = JSONObject()
        view.keys().forEach { k -> if (!DeviceSettingsBackup.isRecordingOptimization(k)) out.put(k, view.get(k)) }
        from.keys().forEach { k -> if (!DeviceSettingsBackup.isRecordingOptimization(k) && !keyIsOn(k)) out.put(k, from.get(k)) }
        return out
    }

    /**
     * [local] where the saved copy's value wins for parts switched on since the last sync (the
     * lists of playlists and guides are left alone: they combine source by source anyway).
     */
    private fun freshenLegacy(local: JSONObject, remote: JSONObject): JSONObject {
        val fresh = SyncPart.values().filter { isOn(it) && store.getBoolean(FRESH + it.name, false) }
        if (fresh.isEmpty() && local.keys().asSequence().none(DeviceSettingsBackup::isRecordingOptimization)) return local
        val out = JSONObject()
        local.keys().forEach { k ->
            if (DeviceSettingsBackup.isRecordingOptimization(k)) return@forEach
            val base = k.replace(PROFILE_SUFFIX, "")
            val takeSaved = base != "playlists" && base != "epg_sources" &&
                partOf(k)?.let { it in fresh } == true && remote.has(k)
            out.put(k, when {
                !takeSaved -> local.get(k)
                // Home rows: the saved rows, plus this device's own rows the saved copy doesn't have.
                base in HOME_ROWS_KEYS -> combinedRows(local.opt(k), remote.opt(k)) ?: remote.get(k)
                else -> remote.get(k)
            })
        }
        return out
    }

    /** Called after a sync round finished: the parts switched on are now part of the agreed copy. */
    fun clearFresh() {
        val edit = store.edit()
        SyncPart.values().forEach { if (store.getBoolean(FRESH + it.name, false)) edit.putBoolean(FRESH + it.name, false) }
        edit.apply()
    }

    /** Both stored row lists ({"t":"str","v":"[…]"}) as one: [remote]'s rows, then [local]'s other rows. */
    private fun combinedRows(local: Any?, remote: Any?): JSONObject? = runCatching {
        val l = JSONArray((local as JSONObject).getString("v"))
        val r = JSONArray((remote as JSONObject).getString("v"))
        val ids = (0 until r.length()).mapNotNull { r.optJSONObject(it)?.optString("id") }.toSet()
        var added = false
        for (i in 0 until l.length()) {
            val row = l.optJSONObject(i) ?: continue
            if (row.optString("id") !in ids) { r.put(row); added = true }
        }
        if (!added) null else JSONObject(remote.toString()).put("v", r.toString())
    }.getOrNull()

    companion object {
        private const val KEY = "sync_part_"
        private const val FRESH = "sync_part_fresh_"
        private const val BEHAVIOR_SEEN = "sync_part_behavior_seen"
        private const val HOME_ROWS_SEEN = "sync_part_home_rows_seen"
        private val PROFILE_SUFFIX = Regex("""_p\d+$""")

        private val LOGIN_KEYS = setOf("playlists", "epg_sources", "playlist_accounts", "epg_overrides", "network_folder", "usenet_sources_v1")
        private val FAVORITE_KEYS = setOf(
            "favorites", "hidden_channels", "hidden_groups", "hidden_playlists", "channel_names", "channel_logos", "channel_numbers",
            "group_names", "group_order", "custom_groups", "channel_order", "channel_copies", "channel_audio",
            "picture_shapes", "locked_groups", "favorite_groups", "own_order_lists", "name_removals", "reminders",
            "vod_hidden_categories", "vod_group_order", "vod_group_names", "vod_playlist", "vod_tidy", "vod_tidy_hidden", "vod_hidden_home", "title_match_fixes", "recording_watched"
        )
        private val SPORTS_KEYS = setOf("sports", "sports_mine")
        /** The Home rows and the "add the playlist's name" choice for them. */
        private val HOME_ROWS_KEYS = setOf("home_live_rows", "home_row_playlist_names")
        private val CALENDAR_KEYS = setOf(
            "calendar_follows", "calendar_hidden_shows", "calendar_channel_picks", "calendar_plans", "calendar_country"
        )

        /** Options that act the same on any device (not how the app looks), so phones sync them too. */
        private val BEHAVIOR_KEYS = setOf(
            "playlist_refresh_hours", "epg_refresh_hours", "epg_future_days", "epg_past_hours", "epg_offset_minutes",
            "record_pre_minutes", "record_post_minutes", "recording_space_rule", "recording_keep_days", "show_commercial_skip", "auto_skip_commercials", "record_series_keep", "reminder_lead_minutes",
            "catchup_prefer_hls", "catchup_cache", "catchup_shift_minutes", "timeshift_enabled", "timeshift_minutes",
            "auto_reconnect", "auto_backup_channel", "hide_stray_entries", "captions_by_default",
            "channel_sort", "group_sort", "group_duplicate_channels", "guide_filter_language", "guide_filter_include_unknown", "guide_filter_listings", "vod_default_sort", "vod_sorts", "vod_merge_duplicates", "vod_hide_non_english",
            "calendar_hide_spoilers", "calendar_hide_watched", "calendar_skip_news_talk", "calendar_sports", "calendar_new_episode_cards",
            "guide_search_catalog", "guide_search_live", "guide_search_ondemand",
            "vod_search_catalog", "vod_search_live", "vod_search_ondemand", "search_order", "logo_sources_off",
            "clean_group_names", "clean_vod_group_names", "browse_by_channel_name",
            "clock_24h", "show_favorites_group", "show_recent_group", "show_all_group",
            "group_playlist_headings", "show_episode_numbers", "show_in_search",
            "on_demand_enabled", "on_demand_auto_play", "on_demand_addon_posters", "on_demand_streams_position",
            "on_demand_in_streams", "on_demand_play_direct",
            "backup_group_by", "backup_source_order", "backup_quality_order", "backup_group_order",
            "subtitle_sync_enabled", "subtitle_sync_aggressive_mode", "subtitle_sync_tolerance_ms",
            "subtitle_sync_audio_fallback_enabled", "subtitle_sync_audio_sampling_mode"
        )

        /** Always synced, whatever is switched off: the parental lock and the profile set-up markers. */
        private val ALWAYS_KEYS = setOf("parental_pin", "lock_adult_content", "lock_logins", "profile_seeded", "profile_menu_seeded", "profile_match_groups")

        /** Which portable part a key belongs to; device-local compression has no sync category. */
        fun partOf(key: String): SyncPart? {
            val base = key.replace(PROFILE_SUFFIX, "")
            return when {
                DeviceSettingsBackup.isRecordingOptimization(key) -> null
                base == AccountSwitches.KEY -> null
                base == "vpn_profiles_v1" -> SyncPart.VPN
                base in ALWAYS_KEYS -> null
                base in LOGIN_KEYS -> SyncPart.LOGINS
                base in FAVORITE_KEYS -> SyncPart.FAVORITES
                base in HOME_ROWS_KEYS -> SyncPart.HOME_ROWS
                base in SPORTS_KEYS -> SyncPart.SPORTS
                base in CALENDAR_KEYS -> SyncPart.CALENDAR
                TvSharedSettingsSync.lookSetting(key) -> SyncPart.LOOK
                TvSharedSettingsSync.isFamily(key) -> SyncPart.BEHAVIOR
                base in BEHAVIOR_KEYS -> SyncPart.BEHAVIOR
                else -> SyncPart.LOOK
            }
        }
    }
}
