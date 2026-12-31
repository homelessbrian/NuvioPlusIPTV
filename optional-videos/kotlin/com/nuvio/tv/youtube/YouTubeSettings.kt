/*
 * Nuvio One by zoga2o3-ops, samde and contributors. Original source and history
 * https://github.com/zoga2o3-ops/Nuvio-One/blob/54951ad0aca957299fea1d38f13b76e08097ff60/app/src/main/java/com/nuvio/tv/youtube/YouTubeSettings.kt
 * Adapted for Nuvio + IPTV on 2026-12-16. See MEDIA_CREDITS.md.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.youtube

import android.content.Context
import com.nuvio.tv.R
import com.nuvio.tv.settings.sharing.MediaSharing
import com.nuvio.tv.settings.sharing.SharingRules

/** NuTube preferences follow the scope chosen for each setting in Profiles & Sync. */
object YouTubeSettings {
    private const val PREFS = "youtube_settings"
    private const val KEY_SPONSORBLOCK = "sponsorblock_enabled"
    private const val KEY_CATEGORIES = "sponsorblock_categories"
    private const val KEY_QUALITY = "preferred_height"
    private const val KEY_HIDDEN_TABS = "hidden_tabs"
    private const val KEY_AUTOPLAY = "autoplay_next"
    private const val KEY_HIDE_SHORTS = "hide_shorts"
    private const val KEY_HIDDEN_WORDS = "hidden_keywords"
    private const val KEY_HIDDEN_CHANNELS = "hidden_channels"
    private const val KEY_HIDDEN_VIDEOS = "hidden_videos"
    private const val KEY_LAST_TAB = "last_tab"
    private const val KEY_TAB_ORDER = "tab_order"
    private const val KEY_REMEMBER_TAB = "remember_last_tab"
    private const val KEY_SPEED = "playback_speed"
    private const val KEY_VOLUME_OFFSET_DB = "volume_offset_db"
    private const val KEY_SPONSOR_NOTICE = "sponsorblock_notice"
    private const val KEY_SPONSOR_ASK = "sponsorblock_ask"
    private const val KEY_DEARROW_TITLES = "dearrow_titles"
    private const val KEY_DEARROW_THUMBS = "dearrow_thumbnails"
    private const val KEY_HIDE_WATCHED = "hide_watched"
    private const val KEY_HIDE_UPCOMING = "hide_upcoming"
    private const val KEY_CODEC = "codec_preference"
    private const val KEY_COMPATIBILITY = "compatibility_mode"
    private const val KEY_AUTO_SUBTITLES = "auto_subtitles"
    private const val KEY_VIDEO_PREVIEWS = "video_previews"
    private const val KEY_CONTENT_REGION = "content_region"
    private const val KEY_POSTER_COLUMNS = "poster_columns"
    private const val KEY_SHOW_CLOCK = "show_clock"
    private const val KEY_CHAT_POSITION = "chat_position"
    private const val KEY_CHAT_SIZE = "chat_size"
    private const val KEY_CHAT_TEXT_COLOR = "chat_text_color"
    private const val KEY_CHAT_NAME_COLOR = "chat_name_color"
    private const val KEY_CHAT_BACKGROUND = "chat_background_opacity"
    private const val KEY_PINNED_PLAYLISTS = "pinned_playlists"
    private const val KEY_CONTINUE_WATCHING_HOME = "continue_watching_home"

    // Changes that Home listens to, so its YouTube row follows this page without a restart.
    private val _homeRowChanges = kotlinx.coroutines.flow.MutableStateFlow(0)
    val homeRowChanges: kotlinx.coroutines.flow.StateFlow<Int> = _homeRowChanges

    internal fun homeSettingsSlot(profile: Int, rules: SharingRules) =
        MediaSharing.slot(MediaSharing.NUTUBE, KEY_CONTINUE_WATCHING_HOME, profile, rules)

    /** Show the videos you started on the YouTube page in their own row on Home. */
    internal fun homeEnabled(context: Context, profile: Int) =
        MediaSharing.preferences(context, MediaSharing.NUTUBE, KEY_CONTINUE_WATCHING_HOME, profile)
            .getBoolean(KEY_CONTINUE_WATCHING_HOME, false)

    fun continueWatchingOnHome(context: Context) =
        prefs(context, KEY_CONTINUE_WATCHING_HOME).getBoolean(KEY_CONTINUE_WATCHING_HOME, false)

    fun setContinueWatchingOnHome(context: Context, on: Boolean) {
        prefs(context, KEY_CONTINUE_WATCHING_HOME).edit().putBoolean(KEY_CONTINUE_WATCHING_HOME, on).apply()
        notifyHomeRowChanged()
    }

    internal fun notifyHomeRowChanged() {
        _homeRowChanges.value = _homeRowChanges.value + 1
    }

    fun videoPreviews(context: Context) = prefs(context, KEY_VIDEO_PREVIEWS).getBoolean(KEY_VIDEO_PREVIEWS, false)
    fun setVideoPreviews(context: Context, on: Boolean) = prefs(context, KEY_VIDEO_PREVIEWS).edit().putBoolean(KEY_VIDEO_PREVIEWS, on).apply()

    /** Subtitles come on by themselves, in your languages from Playback > Subtitles. Off until you turn it on. */
    fun autoSubtitles(context: Context) = prefs(context, KEY_AUTO_SUBTITLES).getBoolean(KEY_AUTO_SUBTITLES, false)
    fun setAutoSubtitles(context: Context, on: Boolean) = prefs(context, KEY_AUTO_SUBTITLES).edit().putBoolean(KEY_AUTO_SUBTITLES, on).apply()

    /** The country whose videos show in News and Live; blank follows the device region. */
    fun contentRegion(context: Context): String = prefs(context, KEY_CONTENT_REGION).getString(KEY_CONTENT_REGION, "") ?: ""
    fun setContentRegion(context: Context, region: String) =
        prefs(context, KEY_CONTENT_REGION).edit().putString(KEY_CONTENT_REGION, region.trim().uppercase()).apply()

    /** How many posters fit across a row in the YouTube grids (3 to 5). */
    fun posterColumns(context: Context): Int =
        prefs(context, KEY_POSTER_COLUMNS).getInt(KEY_POSTER_COLUMNS, 5).coerceIn(3, 5)
    fun setPosterColumns(context: Context, columns: Int) =
        prefs(context, KEY_POSTER_COLUMNS).edit().putInt(KEY_POSTER_COLUMNS, columns.coerceIn(3, 5)).apply()

    /** The time in the middle of the YouTube header. */
    fun showClock(context: Context) = prefs(context, KEY_SHOW_CLOCK).getBoolean(KEY_SHOW_CLOCK, true)
    fun setShowClock(context: Context, on: Boolean) =
        prefs(context, KEY_SHOW_CLOCK).edit().putBoolean(KEY_SHOW_CLOCK, on).apply()

    /** Where the live chat sits: top/center/bottom combined with start/center/end. */
    fun chatPosition(context: Context): String =
        prefs(context, KEY_CHAT_POSITION).getString(KEY_CHAT_POSITION, "center_end") ?: "center_end"
    fun setChatPosition(context: Context, value: String) =
        prefs(context, KEY_CHAT_POSITION).edit().putString(KEY_CHAT_POSITION, value).apply()

    /** small, medium or large. */
    fun chatSize(context: Context): String =
        prefs(context, KEY_CHAT_SIZE).getString(KEY_CHAT_SIZE, "medium") ?: "medium"
    fun setChatSize(context: Context, value: String) =
        prefs(context, KEY_CHAT_SIZE).edit().putString(KEY_CHAT_SIZE, value).apply()

    fun chatTextColor(context: Context): Int =
        prefs(context, KEY_CHAT_TEXT_COLOR).getInt(KEY_CHAT_TEXT_COLOR, 0xFFFFFFFF.toInt())
    fun setChatTextColor(context: Context, color: Int) =
        prefs(context, KEY_CHAT_TEXT_COLOR).edit().putInt(KEY_CHAT_TEXT_COLOR, color).apply()

    /** Names keep their own colour so they stay distinct from the message text. */
    fun chatNameColor(context: Context): Int =
        prefs(context, KEY_CHAT_NAME_COLOR).getInt(KEY_CHAT_NAME_COLOR, 0xFF9BB8FF.toInt())
    fun setChatNameColor(context: Context, color: Int) =
        prefs(context, KEY_CHAT_NAME_COLOR).edit().putInt(KEY_CHAT_NAME_COLOR, color).apply()

    /** 0 to 100: how much of the chat window's background is drawn. */
    fun chatBackgroundOpacity(context: Context): Int =
        prefs(context, KEY_CHAT_BACKGROUND).getInt(KEY_CHAT_BACKGROUND, 60)
    fun setChatBackgroundOpacity(context: Context, percent: Int) =
        prefs(context, KEY_CHAT_BACKGROUND).edit().putInt(KEY_CHAT_BACKGROUND, percent.coerceIn(0, 100)).apply()

    /** SponsorBlock's segment types and their names, in the order they're listed. */
    val sponsorCategories: List<Pair<String, Int>> = listOf(
        "sponsor" to R.string.nutube_set_cat_sponsor,
        "selfpromo" to R.string.nutube_set_cat_selfpromo,
        "interaction" to R.string.nutube_set_cat_interaction,
        "intro" to R.string.nutube_set_cat_intro,
        "outro" to R.string.nutube_set_cat_outro,
        "preview" to R.string.nutube_set_cat_preview,
        "music_offtopic" to R.string.nutube_set_cat_music,
        "filler" to R.string.nutube_set_cat_filler
    )

    private val defaultCategories = setOf("sponsor", "selfpromo", "interaction")

    /** The sizes you can set as a default; 0 is automatic. */
    val qualityChoices = listOf(0, 2160, 1440, 1080, 720, 480, 360)

    private fun prefs(context: Context, key: String): android.content.SharedPreferences {
        val profile = YouTubeAccountScopes.settingsProfile
            ?: return context.applicationContext.getSharedPreferences("${PREFS}_inactive", Context.MODE_PRIVATE)
        return MediaSharing.preferences(context.applicationContext, MediaSharing.NUTUBE, key, profile)
    }

    fun sponsorBlockEnabled(context: Context) = prefs(context, KEY_SPONSORBLOCK).getBoolean(KEY_SPONSORBLOCK, false)

    fun setSponsorBlockEnabled(context: Context, enabled: Boolean) {
        prefs(context, KEY_SPONSORBLOCK).edit().putBoolean(KEY_SPONSORBLOCK, enabled).apply()
    }

    fun sponsorCategoriesOn(context: Context): Set<String> =
        prefs(context, KEY_CATEGORIES).getStringSet(KEY_CATEGORIES, null)?.toSet() ?: defaultCategories

    fun setSponsorCategory(context: Context, category: String, on: Boolean) {
        val next = sponsorCategoriesOn(context).toMutableSet().apply { if (on) add(category) else remove(category) }
        prefs(context, KEY_CATEGORIES).edit().putStringSet(KEY_CATEGORIES, next).apply()
    }

    /** Names of the tabs you've turned off on the YouTube page. */
    fun hiddenTabs(context: Context): Set<String> {
        val saved = prefs(context, KEY_HIDDEN_TABS).getStringSet(KEY_HIDDEN_TABS, null)?.toSet() ?: emptySet()
        // The old Channels tab is part of Subscriptions now: if you kept Channels on, Subscriptions stays on.
        return if (YtTab.SUBSCRIPTIONS.name in saved && OLD_CHANNELS_TAB !in saved) saved - YtTab.SUBSCRIPTIONS.name else saved
    }

    /** The name the Channels tab was saved under before it became part of Subscriptions. */
    private const val OLD_CHANNELS_TAB = "CHANNELS"

    fun setTabVisible(context: Context, tab: YtTab, visible: Boolean) {
        // Hiding Subscriptions also hides the old Channels name, so the rule in [hiddenTabs] doesn't bring it back.
        val names = if (tab == YtTab.SUBSCRIPTIONS) listOf(tab.name, OLD_CHANNELS_TAB) else listOf(tab.name)
        val next = hiddenTabs(context).toMutableSet().apply { if (visible) removeAll(names) else addAll(names) }
        prefs(context, KEY_HIDDEN_TABS).edit().putStringSet(KEY_HIDDEN_TABS, next).apply()
    }

    /** Every tab in the order you've set. Tabs added in a later version go on the end. */
    fun tabOrder(context: Context): List<YtTab> {
        val saved = prefs(context, KEY_TAB_ORDER).getString(KEY_TAB_ORDER, null)
            ?.split(',')
            ?.mapNotNull { name -> YtTab.entries.firstOrNull { it.name == name } }
            .orEmpty()
            .distinct()
        return saved + YtTab.entries.filter { it !in saved }
    }

    fun setTabOrder(context: Context, order: List<YtTab>) =
        prefs(context, KEY_TAB_ORDER).edit().putString(KEY_TAB_ORDER, order.joinToString(",") { it.name }).apply()

    /** The tabs to show, in your order. There is always at least one. */
    fun visibleTabs(context: Context): List<YtTab> {
        val hidden = hiddenTabs(context)
        return tabOrder(context).filter { it.name !in hidden }.ifEmpty { listOf(YtTab.HOME) }
    }

    /** The tab you were last on, if it's still switched on; otherwise the first one. */
    fun lastTab(context: Context): YtTab {
        val visible = visibleTabs(context)
        if (!rememberLastTab(context)) return visible.first()
        val saved = prefs(context, KEY_LAST_TAB).getString(KEY_LAST_TAB, null)
            ?.let { if (it == OLD_CHANNELS_TAB) YtTab.SUBSCRIPTIONS.name else it }
        return visible.firstOrNull { it.name == saved } ?: visible.first()
    }

    /** Open on the tab you were last on; off means the first tab each time. */
    fun rememberLastTab(context: Context) = prefs(context, KEY_REMEMBER_TAB).getBoolean(KEY_REMEMBER_TAB, true)
    fun setRememberLastTab(context: Context, on: Boolean) = prefs(context, KEY_REMEMBER_TAB).edit().putBoolean(KEY_REMEMBER_TAB, on).apply()

    /** The playback speed you last picked on a YouTube video, used to start the next one. */
    fun playbackSpeed(context: Context) = prefs(context, KEY_SPEED).getFloat(KEY_SPEED, 1f)
    fun setPlaybackSpeed(context: Context, speed: Float) = prefs(context, KEY_SPEED).edit().putFloat(KEY_SPEED, speed).apply()

    /** How much louder or quieter NuTube sounds than the rest of the app, in dB. */
    val volumeOffsetChoices = listOf(0, -3, -6, -9, -12, 3, 6)

    fun volumeOffsetDb(context: Context): Int =
        prefs(context, KEY_VOLUME_OFFSET_DB).getInt(KEY_VOLUME_OFFSET_DB, 0).coerceIn(-12, 6)

    fun setVolumeOffsetDb(context: Context, db: Int) =
        prefs(context, KEY_VOLUME_OFFSET_DB).edit().putInt(KEY_VOLUME_OFFSET_DB, db.coerceIn(-12, 6)).apply()

    fun volumeOffsetLabel(db: Int): String = when {
        db > 0 -> "+$db dB"
        else -> "$db dB"
    }

    fun setLastTab(context: Context, tab: YtTab) = prefs(context, KEY_LAST_TAB).edit().putString(KEY_LAST_TAB, tab.name).apply()

    /** Ask before skipping a SponsorBlock segment, instead of skipping it straight away. */
    fun sponsorAsk(context: Context) = prefs(context, KEY_SPONSOR_ASK).getBoolean(KEY_SPONSOR_ASK, false)
    fun setSponsorAsk(context: Context, on: Boolean) = prefs(context, KEY_SPONSOR_ASK).edit().putBoolean(KEY_SPONSOR_ASK, on).apply()

    /** Whether skipping a SponsorBlock segment shows a short notice. */
    fun sponsorNotice(context: Context) = prefs(context, KEY_SPONSOR_NOTICE).getBoolean(KEY_SPONSOR_NOTICE, true)
    fun setSponsorNotice(context: Context, on: Boolean) = prefs(context, KEY_SPONSOR_NOTICE).edit().putBoolean(KEY_SPONSOR_NOTICE, on).apply()

    /** DeArrow: community titles and thumbnails in place of clickbait. */
    fun deArrowTitles(context: Context) = prefs(context, KEY_DEARROW_TITLES).getBoolean(KEY_DEARROW_TITLES, true)
    fun deArrowThumbnails(context: Context) = prefs(context, KEY_DEARROW_THUMBS).getBoolean(KEY_DEARROW_THUMBS, true)
    fun setDeArrowTitles(context: Context, on: Boolean) = prefs(context, KEY_DEARROW_TITLES).edit().putBoolean(KEY_DEARROW_TITLES, on).apply()
    fun setDeArrowThumbnails(context: Context, on: Boolean) = prefs(context, KEY_DEARROW_THUMBS).edit().putBoolean(KEY_DEARROW_THUMBS, on).apply()

    /** Words that keep a video off the page when they're in its title or channel name. Lower case. */
    fun hiddenKeywords(context: Context): List<String> =
        (prefs(context, KEY_HIDDEN_WORDS).getStringSet(KEY_HIDDEN_WORDS, null) ?: emptySet()).sorted()

    fun addHiddenKeyword(context: Context, word: String) {
        val clean = word.trim().lowercase()
        if (clean.isBlank()) return
        prefs(context, KEY_HIDDEN_WORDS).edit().putStringSet(KEY_HIDDEN_WORDS, (hiddenKeywords(context) + clean).toSet()).apply()
    }

    fun removeHiddenKeyword(context: Context, word: String) {
        prefs(context, KEY_HIDDEN_WORDS).edit().putStringSet(KEY_HIDDEN_WORDS, (hiddenKeywords(context) - word).toSet()).apply()
    }

    /** Channels you've hidden, as (id, name). */
    fun hiddenChannels(context: Context): List<Pair<String, String>> =
        (prefs(context, KEY_HIDDEN_CHANNELS).getStringSet(KEY_HIDDEN_CHANNELS, null) ?: emptySet())
            .mapNotNull { entry -> entry.split('|', limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] } }
            .sortedBy { it.second.lowercase() }

    /** Videos you said you're not interested in, newest last. */
    fun hiddenVideos(context: Context): List<String> =
        prefs(context, KEY_HIDDEN_VIDEOS).getString(KEY_HIDDEN_VIDEOS, null).orEmpty().split(' ').filter { it.isNotBlank() }

    fun hideVideo(context: Context, id: String) {
        val kept = (hiddenVideos(context) - id + id).takeLast(1_000)
        prefs(context, KEY_HIDDEN_VIDEOS).edit().putString(KEY_HIDDEN_VIDEOS, kept.joinToString(" ")).apply()
    }

    fun hideChannel(context: Context, id: String, name: String) {
        val kept = hiddenChannels(context).filter { it.first != id } + (id to name)
        prefs(context, KEY_HIDDEN_CHANNELS).edit().putStringSet(KEY_HIDDEN_CHANNELS, kept.map { "${it.first}|${it.second}" }.toSet()).apply()
    }

    fun unhideChannel(context: Context, id: String) {
        val kept = hiddenChannels(context).filter { it.first != id }
        prefs(context, KEY_HIDDEN_CHANNELS).edit().putStringSet(KEY_HIDDEN_CHANNELS, kept.map { "${it.first}|${it.second}" }.toSet()).apply()
    }

    /** Playlists you've pinned to the top of the YouTube page, as id to title. */
    fun pinnedPlaylists(context: Context): List<Pair<String, String>> =
        (prefs(context, KEY_PINNED_PLAYLISTS).getStringSet(KEY_PINNED_PLAYLISTS, null) ?: emptySet())
            .mapNotNull { entry ->
                entry.split('|', limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] }
            }
            .sortedBy { it.second.lowercase() }

    fun pinPlaylist(context: Context, id: String, title: String) {
        val kept = pinnedPlaylists(context).filter { it.first != id } + (id to title)
        prefs(context, KEY_PINNED_PLAYLISTS).edit()
            .putStringSet(KEY_PINNED_PLAYLISTS, kept.map { "${it.first}|${it.second}" }.toSet())
            .apply()
    }

    fun unpinPlaylist(context: Context, id: String) {
        val kept = pinnedPlaylists(context).filter { it.first != id }
        prefs(context, KEY_PINNED_PLAYLISTS).edit()
            .putStringSet(KEY_PINNED_PLAYLISTS, kept.map { "${it.first}|${it.second}" }.toSet())
            .apply()
    }

    /** Feed filters. Upcoming premieres can't be played yet, so they're hidden unless you say otherwise. */
    fun hideShorts(context: Context) = prefs(context, KEY_HIDE_SHORTS).getBoolean(KEY_HIDE_SHORTS, false)
    fun hideWatched(context: Context) = prefs(context, KEY_HIDE_WATCHED).getBoolean(KEY_HIDE_WATCHED, false)
    fun hideUpcoming(context: Context) = prefs(context, KEY_HIDE_UPCOMING).getBoolean(KEY_HIDE_UPCOMING, true)

    fun setHideShorts(context: Context, on: Boolean) = prefs(context, KEY_HIDE_SHORTS).edit().putBoolean(KEY_HIDE_SHORTS, on).apply()
    fun setHideWatched(context: Context, on: Boolean) = prefs(context, KEY_HIDE_WATCHED).edit().putBoolean(KEY_HIDE_WATCHED, on).apply()
    fun setHideUpcoming(context: Context, on: Boolean) = prefs(context, KEY_HIDE_UPCOMING).edit().putBoolean(KEY_HIDE_UPCOMING, on).apply()

    /** Play the next video when one ends. */
    fun autoplayNext(context: Context) = prefs(context, KEY_AUTOPLAY).getBoolean(KEY_AUTOPLAY, true)

    fun setAutoplayNext(context: Context, on: Boolean) {
        prefs(context, KEY_AUTOPLAY).edit().putBoolean(KEY_AUTOPLAY, on).apply()
    }

    /** Which video format to prefer when YouTube offers the same size in several. */
    val codecChoices = listOf("auto", "avc", "vp9", "av1")

    fun codecPreference(context: Context): String =
        prefs(context, KEY_CODEC).getString(KEY_CODEC, "auto")?.takeIf { it in codecChoices } ?: "auto"

    fun setCodecPreference(context: Context, codec: String) {
        prefs(context, KEY_CODEC).edit().putString(KEY_CODEC, codec).apply()
    }

    fun codecLabel(context: Context, codec: String) = when (codec) {
        "avc" -> context.getString(R.string.nutube_set_codec_avc)
        "vp9" -> "VP9"
        "av1" -> "AV1"
        else -> context.getString(R.string.nutube_set_auto)
    }

    /** Video MIME types in the order to try them. Auto leaves AV1 for last: few boxes decode it well. */
    fun codecMimeOrder(context: Context): List<String> {
        val vp9 = "video/x-vnd.on2.vp9"
        val avc = "video/avc"
        val av1 = "video/av01"
        return when (codecPreference(context)) {
            "avc" -> listOf(avc, vp9, av1)
            "vp9" -> listOf(vp9, avc, av1)
            "av1" -> listOf(av1, vp9, avc)
            else -> if (compatibilityActive(context)) listOf(avc, vp9, av1) else listOf(vp9, avc, av1)
        }
    }

    /** The video height to start at; 0 lets the player choose. */
    fun preferredHeight(context: Context) = prefs(context, KEY_QUALITY).getInt(KEY_QUALITY, 0)

    fun setPreferredHeight(context: Context, height: Int) {
        prefs(context, KEY_QUALITY).edit().putInt(KEY_QUALITY, height).apply()
    }

    fun qualityLabel(context: Context, height: Int) = if (height <= 0) context.getString(R.string.nutube_set_auto) else "${height}p"

    /**
     * The order the settings row cycles through. On a device using compatibility, the safe
     * capped size comes first; the higher sizes stay available but are a deliberate later choice.
     */
    fun qualityCycle(context: Context): List<Int> {
        if (!compatibilityActive(context)) return qualityChoices
        val cap = compatibilityMaxHeight(context)
        val lower = qualityChoices.filter { it in 1 until cap }.sortedDescending()
        val higher = qualityChoices.filter { it > cap }.sorted()
        return listOf(0, cap) + lower + higher
    }

    // ------------------------------------------------------------ device compatibility

    /** Auto lets the detected device profile decide; On and Off force it. */
    fun compatibilityMode(context: Context): String =
        prefs(context, KEY_COMPATIBILITY).getString(KEY_COMPATIBILITY, COMPATIBILITY_AUTO)
            ?.takeIf { it in setOf(COMPATIBILITY_AUTO, COMPATIBILITY_ON, COMPATIBILITY_OFF) }
            ?: COMPATIBILITY_AUTO

    fun setCompatibilityMode(context: Context, mode: String) {
        val safe = mode.takeIf { it in setOf(COMPATIBILITY_AUTO, COMPATIBILITY_ON, COMPATIBILITY_OFF) }
            ?: COMPATIBILITY_AUTO
        prefs(context, KEY_COMPATIBILITY).edit().putString(KEY_COMPATIBILITY, safe).apply()
    }

    fun compatibilityActive(context: Context): Boolean = when (compatibilityMode(context)) {
        COMPATIBILITY_ON -> true
        COMPATIBILITY_OFF -> false
        else -> YouTubeCompatibility.deviceProfile(context).needsCompatibility
    }

    fun compatibilityMaxHeight(context: Context): Int =
        YouTubeCompatibility.deviceProfile(context).compatibilityHeight

    fun compatibilityLabel(context: Context, mode: String = compatibilityMode(context)): String = when (mode) {
        COMPATIBILITY_ON -> context.getString(R.string.nutube_set_on)
        COMPATIBILITY_OFF -> context.getString(R.string.nutube_set_off)
        else -> if (compatibilityActive(context)) context.getString(R.string.nutube_set_auto_height, compatibilityMaxHeight(context))
            else context.getString(R.string.nutube_set_auto)
    }

    fun compatibilityDescription(context: Context, mode: String = compatibilityMode(context)): String = when (mode) {
        COMPATIBILITY_ON ->
            context.getString(R.string.nutube_set_compat_on_sub)
        COMPATIBILITY_OFF ->
            context.getString(R.string.nutube_set_compat_off_sub)
        else -> {
            val profile = YouTubeCompatibility.deviceProfile(context)
            if (profile.needsCompatibility) {
                context.getString(R.string.nutube_set_compat_device_sub, profile.compatibilityHeight, profile.reason(context))
            } else {
                context.getString(R.string.nutube_set_compat_best_sub)
            }
        }
    }

    /**
     * The size the player should start at. An explicit choice always wins; Auto follows the
     * compatibility profile.
     */
    fun effectivePreferredHeight(context: Context): Int {
        val saved = preferredHeight(context)
        val mode = compatibilityMode(context)
        // A size the viewer picked explicitly always wins. The compatibility cap only decides
        // what "Auto" means for this device, unless compatibility is forced on.
        if (saved > 0) {
            return if (mode == COMPATIBILITY_ON && saved > compatibilityMaxHeight(context)) {
                compatibilityMaxHeight(context)
            } else {
                saved
            }
        }
        return if (mode == COMPATIBILITY_ON || (mode == COMPATIBILITY_AUTO && compatibilityActive(context))) {
            compatibilityMaxHeight(context)
        } else {
            0
        }
    }

    /**
     * Picking a size above the compatibility cap is an explicit request for the full quality
     * path, so compatibility is switched off for this device from then on.
     */
    fun onUserSelectedQuality(context: Context, height: Int) {
        if (height == 0) {
            if (compatibilityMode(context) == COMPATIBILITY_OFF) setCompatibilityMode(context, COMPATIBILITY_AUTO)
            return
        }
        if (height > compatibilityMaxHeight(context) && compatibilityActive(context)) {
            setCompatibilityMode(context, COMPATIBILITY_OFF)
        }
    }

    /** Choosing VP9/AV1 explicitly also means the user wants the full codec path. */
    fun onUserSelectedCodec(context: Context, codec: String) {
        when (codec) {
            "vp9", "av1" -> if (compatibilityActive(context)) {
                setCompatibilityMode(context, COMPATIBILITY_OFF)
            }
            "auto" -> if (compatibilityMode(context) == COMPATIBILITY_OFF) {
                setCompatibilityMode(context, COMPATIBILITY_AUTO)
            }
        }
    }

    private const val COMPATIBILITY_AUTO = "auto"
    private const val COMPATIBILITY_ON = "on"
    private const val COMPATIBILITY_OFF = "off"
}
