package com.nuvio.tv.livetv.model

import com.nuvio.stalker.StalkerConfig
import com.nuvio.stalker.StalkerStreamRef
import kotlinx.coroutines.flow.update

/**
 * A user-added M3U playlist. Xtream Codes logins are stored as a playlist too; the
 * URL is built from the server, username and password when the source is refreshed.
 */
data class PlaylistSource(
    val id: String,
    val name: String,
    val url: String,
    val enabled: Boolean = true,
    val userAgent: String = "",
    /**
     * Found automatically: a media-player user agent this M3U link needed because it sent
     * a web page or video (not channels) to the app's default one. Used only while
     * [userAgent] is blank; "" = the default works.
     */
    val fallbackUserAgent: String = "",
    /** Also load the EPG URL advertised in the playlist header (url-tvg / x-tvg-url). */
    val useEmbeddedEpg: Boolean = true,
    val xtreamServer: String = "",
    val xtreamUsername: String = "",
    val xtreamPassword: String = "",
    val lastUpdatedMs: Long = 0L,
    val lastError: String? = null,
    val channelCount: Int = 0,
    /** Also import the provider's movies and series (On Demand): Xtream, Stalker and M3U links. */
    val importVod: Boolean = true,
    /** Xtream: import the live TV channels (off = On Demand only). */
    val importLive: Boolean = true,
    /**
     * Live stream format: "auto", "ts" or "m3u8". Xtream: "auto" follows what the account allows.
     * M3U links: "auto" keeps the playlist's own links; "ts"/"m3u8" switches links that can be
     * switched (Xtream-style ".../123.ts" links, and Dispatcharr's own stream links).
     */
    val streamFormat: String = "auto",
    /**
     * The server's time zone, used for catch-up times: as the server reports it, or worked out
     * (a fixed offset like "GMT+01:00") from the server's clock or its own guide. Per TV.
     */
    val serverTimezone: String = "",
    /**
     * The catch-up time zone picked for this playlist in its settings ("" = Automatic, which uses
     * [serverTimezone]). For providers whose time zone can't be found or is reported wrong.
     */
    val catchupTimezone: String = "",
    /**
     * Xtream: when catch-up as HLS (.m3u8) last failed on this provider while TS worked (0: HLS
     * fine). Set only after HLS failed on two different replays. For a day after, catch-up asks
     * for TS straight away (saves a failed try on every replay); then HLS is tried again.
     * Not used when [catchupFormat] is picked.
     */
    val catchupNoHlsSince: Long = 0L,
    /**
     * The kind of catch-up link picked for this playlist in its settings: "" = Automatic (the app
     * works it out), "hls" = always HLS first, "ts" = always TS. Picking one clears what the app
     * had worked out ([catchupNoHlsSince], the remembered link kind).
     */
    val catchupFormat: String = "",
    /**
     * Where channel logos come from: "playlist" (the playlist's own, the guide's when the
     * playlist has none) or "epg" (the guide's, the playlist's when the guide has none).
     */
    val logoSource: String = "playlist",
    /**
     * Found automatically: this playlist comes from a Dispatcharr server (its Xtream login says
     * so). Dispatcharr channels get longer to start before the app reconnects (see
     * [isDispatcharr]).
     */
    val dispatcharr: Boolean = false,
    /**
     * Minutes to move this playlist's own (built-in) guide by: later (+) or earlier (−), for a
     * guide that's out of step with what's playing. Applied when the guide is stored.
     */
    val guideShiftMinutes: Int = 0,
    /**
     * Minutes to move the time asked for in this playlist's catch-up (and catch-up saves): for
     * providers whose archive runs on a different clock than their guide.
     */
    val catchupShiftMinutes: Int = 0,
    /**
     * Guides switched off for this playlist in its Guides settings: an added guide's id, or
     * [builtInGuideKey] for another playlist's built-in guide. Everything not listed is on, so
     * new guides (and playlists saved before this existed) use every guide, like before.
     */
    val guidesOff: Set<String> = emptySet(),
    /** Explicit type survives a malformed portal configuration without treating it as M3U. */
    val sourceType: String = "",
    val stalkerConfig: StalkerConfig? = null,
    /**
     * M3U links: the Xtream login found in the playlist's own channel links
     * (".../live/user/pass/123.ts"), checked with the provider. For short links that don't show
     * the login themselves. Blank when none was found.
     */
    val linkServer: String = "",
    val linkUsername: String = "",
    val linkPassword: String = "",
    /** M3U links: the playlist also lists movies or episodes (found when it's read). */
    val vodInPlaylist: Boolean = false,
    /**
     * M3U links: the user picked whether to load movies and series (when adding the playlist or
     * in its settings), so finding them in the playlist later doesn't switch them back on.
     */
    val vodSwitchSet: Boolean = false,
    /** Optional curated live lineup. Null comes from older setups, while "" explicitly clears it. */
    val lineupM3uUrl: String? = null,
    /**
     * Add-on channel lists ([sourceType] "addon"): the list's type and id in the add-on (whose
     * address is [url]). The channels' links are asked from the add-on when one is tuned.
     */
    val addonType: String = "",
    val addonCatalog: String = "",
    /**
     * Add-on channel lists: their channels get listings from your guides by channel name (they
     * have no guide ids of their own). Switched off when the matches are wrong.
     */
    val guideNameMatch: Boolean = true,
    /** Ordered alternate addresses for this same Xtream login. Null = never set here (older apps leave it out), empty = cleared. */
    val xtreamBackupHosts: List<String>? = null,
    /** Import live channels and listings for Sports Hub, but omit them from normal Live TV. */
    val sportsOnly: Boolean = false
) {
    /** The user agent requests for this playlist go out with ("" = the app default). */
    val effectiveUserAgent: String get() = userAgent.ifBlank { fallbackUserAgent }
    val isStalker: Boolean get() = sourceType == "stalker" || stalkerConfig != null
    /** A channel list from an installed add-on (like CNCVerse Bridge), not a provider playlist. */
    val isAddon: Boolean get() = sourceType == ADDON_TYPE && !isStalker
    val isXtream: Boolean get() = !isStalker && !isAddon && xtreamServer.isNotBlank()
    val hasCatalog: Boolean get() = isXtream || isStalker

    /**
     * An M3U playlist that is really an Xtream login: the server, username and password, from
     * the link itself (".../get.php?username=a&password=b") or else from its channel links
     * ([linkServer]). Null for anything else.
     */
    val m3uLogin: Triple<String, String, String>? get() {
        if (isStalker || isXtream || isAddon) return null
        return loginInLink() ?: linkServer.takeIf { it.isNotBlank() && linkUsername.isNotBlank() }
            ?.let { Triple(it, linkUsername, linkPassword) }
    }

    /** The login in the playlist link itself (".../get.php?username=a&password=b"), if any. */
    fun loginInLink(): Triple<String, String, String>? {
        val link = tidyLink(url)
        val path = link.substringBefore('?').trimEnd('/')
        if (!path.endsWith("get.php", ignoreCase = true)) return null
        val login = credentialsFromLink(link) ?: return null
        val server = cleanXtreamServer(link)
        return if (server.isNotBlank()) Triple(server, login.first, login.second) else null
    }

    /**
     * Movies and series can be imported: an Xtream login, a Stalker portal, an M3U link with a
     * login in it, or an M3U playlist that lists movies or episodes itself.
     */
    val hasVod: Boolean get() = hasCatalog || m3uLogin != null || vodInPlaylist

    /**
     * This source set up so the Xtream helpers (movies and series, their links) work: an M3U
     * link with a login in it gets that login filled in. Live channels still come from the
     * M3U link; this copy is never saved.
     */
    fun withVodLogin(): PlaylistSource {
        val login = m3uLogin ?: return this
        return copy(
            xtreamServer = login.first, xtreamUsername = login.second, xtreamPassword = login.third,
            userAgent = effectiveUserAgent
        )
    }

    /**
     * This playlist comes from a Dispatcharr server: its Xtream login said so, or it's
     * Dispatcharr's own M3U link (".../output/m3u").
     */
    val isDispatcharr: Boolean get() =
        dispatcharr || (!isXtream && !isStalker && !isAddon && DISPATCHARR_M3U.containsMatchIn(tidyLink(url).substringBefore('?')))

    /** The time zone catch-up links are written in: the one picked in settings, else the server's. */
    val catchupZone: String get() = catchupTimezone.ifBlank { serverTimezone }

    /** Whether this source's live channels (and their guide) are loaded. */
    val liveEnabled: Boolean get() = enabled && (!hasCatalog || importLive)

    fun resolvedUrl(): String {
        if (isStalker) return ""
        if (!isXtream) return tidyLink(url)
        return "${xtreamBase()}/get.php?username=${enc(xtreamUsername)}&password=${enc(xtreamPassword)}&type=m3u_plus&output=ts"
    }

    /** A channel link from this M3U playlist in the chosen stream format (unchanged on Auto). */
    fun m3uStreamLink(link: String): String {
        if (hasCatalog || isAddon) return link
        return when (streamFormat) {
            "ts", "m3u8" -> streamLinkAs(link, streamFormat)
            else -> link
        }
    }

    fun xtreamEpgUrl(): String? {
        if (!isXtream) return null
        return "${xtreamBase()}/xmltv.php?username=${enc(xtreamUsername)}&password=${enc(xtreamPassword)}"
    }

    fun xtreamApiUrl(): String =
        "${xtreamBase()}/player_api.php?username=${enc(xtreamUsername)}&password=${enc(xtreamPassword)}"

    /** Just scheme://host:port, even if a full link (get.php?..., player_api.php, /c/) was pasted. */
    fun xtreamBase(): String = cleanXtreamServer(xtreamServer)

    private fun enc(s: String) = java.net.URLEncoder.encode(s.trim(), "UTF-8")

    companion object {
        /** [sourceType] of an add-on channel list. */
        const val ADDON_TYPE = "addon"

        /** How another playlist's built-in guide is named in [guidesOff]. */
        fun builtInGuideKey(playlistId: String) = "playlist:$playlistId"

        /**
         * A typed or pasted link made safe: dashes that only look like "-" (the longer dashes a
         * phone keyboard or a chat app swaps in, the non-breaking hyphen) become a real hyphen,
         * and invisible characters and spaces that came along with a paste are dropped.
         */
        fun tidyLink(raw: String): String = raw
            .replace(Regex("[\\u2010-\\u2015\\u2212\\uFE58\\uFE63\\uFF0D]"), "-")
            .replace(Regex("[\\u200B-\\u200D\\u2060\\uFEFF\\u00A0\\s]"), "")

        private val XTREAM_LIVE_LINK = Regex("""/(?:live/)?[^/]+/[^/]+/\d+\.(ts|m3u8)$""", RegexOption.IGNORE_CASE)
        private val DISPATCHARR_LINK = Regex("""/proxy/ts/stream/[^/]+/?$""", RegexOption.IGNORE_CASE)
        private val DISPATCHARR_M3U = Regex("""/output/m3u(/[^/]+)?/?$""", RegexOption.IGNORE_CASE)
        /** Any of Dispatcharr's own live stream links (TS or HLS proxy). */
        private val DISPATCHARR_STREAM = Regex("""/proxy/(ts/stream|hls)/""", RegexOption.IGNORE_CASE)

        /** A live link served by Dispatcharr's own stream proxy. */
        fun isDispatcharrLink(link: String): Boolean = DISPATCHARR_STREAM.containsMatchIn(link.substringBefore('?'))

        /** An Xtream login reply (user_info) from a Dispatcharr server ("Dispatcharr XC API"). */
        fun isDispatcharrReply(userInfo: org.json.JSONObject?): Boolean =
            userInfo?.optString("message")?.contains("Dispatcharr", ignoreCase = true) == true

        /**
         * A live link switched to TS ("ts") or HLS ("m3u8"). Dispatcharr links (and any link that
         * already says output_format=...) get output_format=mpegts / hls; Xtream-style links get
         * the matching ending. Anything else is left as it is.
         */
        fun streamLinkAs(link: String, format: String): String {
            val hls = format == "m3u8"
            val base = link.substringBefore('?')
            val query = link.substringAfter('?', "")
            val params = query.split('&').filter { it.isNotEmpty() }
            val hasFormat = params.any { it.substringBefore('=').equals("output_format", true) }
            if (hasFormat || DISPATCHARR_LINK.containsMatchIn(base)) {
                val kept = params.filterNot { it.substringBefore('=').equals("output_format", true) }
                return base + "?" + (kept + "output_format=${if (hls) "hls" else "mpegts"}").joinToString("&")
            }
            val m = XTREAM_LIVE_LINK.find(base) ?: return link
            val ext = m.groups[1]!!
            return base.replaceRange(ext.range, if (hls) "m3u8" else "ts") + link.substring(base.length)
        }

        /** A link that asks a server for HLS through a setting rather than its ending. */
        fun asksForHls(link: String): Boolean {
            val q = link.substringAfter('?', "").lowercase()
            return q.split('&').any { it == "output_format=hls" || it == "output_format=m3u8" }
        }

        fun cleanXtreamServer(raw: String): String {
            // Whatever dash-like character the keyboard typed (some show as blank on screen)
            // becomes a plain hyphen. Any other odd non-ASCII character in the server name too.
            val t = raw.trim()
            val schemeLen = Regex("^[a-zA-Z]+://").find(t)?.value?.length ?: 0
            val hostEnd = t.indexOf('/', schemeLen).let { if (it < 0) t.length else it }
            val hostPart = t.substring(schemeLen, hostEnd)
                .replace(Regex("[\\u200B-\\u200D\\u2060\\uFEFF\\u00A0\\s]"), "")
                .replace(Regex("[^\\x00-\\x7F]"), "-")
            val fixed = t.substring(0, schemeLen) + hostPart + t.substring(hostEnd)
            var s = tidyLink(fixed)
            if (s.isEmpty()) return s
            if (!s.startsWith("http://", true) && !s.startsWith("https://", true)) s = "http://$s"
            return runCatching {
                val u = java.net.URI(s)
                val host = u.host ?: return@runCatching s.trimEnd('/')
                val port = if (u.port > 0) ":${u.port}" else ""
                "${u.scheme.lowercase()}://$host$port${serverPath(u.rawPath.orEmpty())}"
            }.getOrDefault(s.trimEnd('/'))
        }

        /** Ends of a pasted link that aren't part of the server: an Xtream file (get.php, player_api.php…) or channel link, a portal's /c. */
        private val NOT_SERVER_PATH = Regex("""(/(live|movie|series|timeshift)/.*|/[^/]*\.php|/c)$""", RegexOption.IGNORE_CASE)

        /**
         * The folder part of a server address, kept like TiviMate does for providers whose
         * Xtream server sits under a path (http://host/iptv), without a pasted link's ending.
         */
        private fun serverPath(raw: String): String {
            var path = raw.trimEnd('/')
            while (true) {
                val m = NOT_SERVER_PATH.find(path) ?: break
                path = path.substring(0, m.range.first).trimEnd('/')
            }
            return path
        }

        /** Username / password from a pasted link like ".../get.php?username=a&password=b". */
        fun credentialsFromLink(raw: String): Pair<String, String>? {
            val query = raw.substringAfter('?', "")
            if (query.isEmpty()) return null
            val params = query.split('&').associate {
                val value = it.substringAfter('=', "")
                // A "%" that isn't an escape (a password can have one) is read as it is.
                it.substringBefore('=').lowercase() to
                    runCatching { java.net.URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)
            }
            val user = params["username"].orEmpty()
            val pass = params["password"].orEmpty()
            return if (user.isNotBlank() && pass.isNotBlank()) user to pass else null
        }
    }
}

/** A user-added XMLTV guide (plain or .gz). */
data class EpgSource(
    val id: String,
    val name: String,
    val url: String,
    val enabled: Boolean = true,
    val lastUpdatedMs: Long = 0L,
    val lastError: String? = null,
    val programCount: Int = 0,
    /** Minutes to move this guide's listings by: later (+) or earlier (−). Applied when the guide is stored. */
    val shiftMinutes: Int = 0,
    /** User agent typed in for this guide (some guide servers only answer IPTV apps). Blank: automatic. */
    val userAgent: String = "",
    /** With none typed in: the one that worked when the app's default was turned away (a media
     *  player's), remembered on this TV. Blank: the app's default. */
    val fallbackUserAgent: String = ""
)

data class CatchupInfo(
    val type: String,
    val source: String?,
    val days: Int,
    /** "catchup-correction" from the playlist: hours to shift catch-up times by (TiviMate style). */
    val correctionHours: Double = 0.0
)

data class LiveChannel(
    /** Stable key used for favorites, hidden channels and last-channel memory. */
    val key: String,
    val sourceId: String,
    val sourceName: String,
    val name: String,
    val tvgId: String?,
    val tvgName: String?,
    val logo: String?,
    /** Group id (unique across playlists) and its display title. */
    val groupId: String,
    val group: String,
    val number: Int,
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val catchup: CatchupInfo? = null,
    /** Protected (DRM) stream details from the playlist, e.g. MPEG-DASH with a license. */
    val drm: DrmInfo? = null,
    /** The playlist's "tvg-shift" for this channel, in minutes: moves its guide listings. */
    val tvgShiftMinutes: Int = 0,
    /** Numbered by the app (the playlist gave no number): changes with the playlists before it. */
    val autoNumber: Boolean = false,
    /** Resolve only when playback starts; never cache the temporary playback URL here. */
    val stalkerRef: StalkerStreamRef? = null,
    /**
     * The channel's other logo (the guide's when [logo] is the playlist's, or the other way
     * round), shown when [logo] can't be loaded. Only on channels as displayed.
     */
    val logoBackup: String? = null,
    /** Audio language declared by the playlist, if present. */
    val guideLanguage: String? = null
)

/**
 * DRM for a protected stream, as playlists describe it (Kodi / TiviMate "#KODIPROP" lines):
 * [scheme] is "clearkey", "widevine" or "playready"; [license] is a license-server URL, or for
 * ClearKey the keys themselves ("kid:key" pairs or a JSON key set).
 */
data class DrmInfo(
    val scheme: String,
    val license: String,
    val licenseHeaders: Map<String, String> = emptyMap(),
    /** "mpd", "hls"… when the playlist says what kind of stream it is. */
    val manifestType: String? = null
)

/** A guide display entry derived from a named event slot. Never written to the EPG store. */
enum class ChannelNameSchedule { KNOWN_END, ESTIMATED_END }

data class EpgProgram(
    val startMs: Long,
    val stopMs: Long,
    val title: String,
    val description: String? = null,
    val category: String? = null,
    val episode: String? = null,
    val icon: String? = null,
    /** Release year from the guide (XMLTV <date>, or "(1990)" in the title/description). */
    val year: Int? = null,
    /** Actors and directors from the guide's <credits>, when it has them. */
    val people: List<String> = emptyList(),
    /** Provider archive identifier, retained through guide storage and time shifts. */
    val providerProgramId: String? = null,
    /** Portal identity which issued the archive id; other guides can still provide the text. */
    val providerSourceIdentity: String? = null,
    val channelNameSchedule: ChannelNameSchedule? = null,
    /** Provider title preferred in the English event guide, including a usable untagged alternate. */
    val englishTitle: String? = null,
    /** XMLTV language tags or the offered titles' text ruled out every title for the English guide. */
    val onlyNonEnglishTitles: Boolean = false
) {
    fun isLive(nowMs: Long): Boolean = nowMs in startMs until stopMs
    fun progress(nowMs: Long): Float {
        val span = (stopMs - startMs).coerceAtLeast(1L)
        return ((nowMs - startMs).toFloat() / span).coerceIn(0f, 1f)
    }
}

/** Starts a description whose first line is the guide's sub-title (see [EpgProgram.subTitle]). */
const val SUB_TITLE_MARK = '\u2063'

/** The guide's sub-title (an episode's name, a game's match-up), when the guide has one. */
val EpgProgram.subTitle: String?
    get() {
        val d = description ?: return null
        if (d.isEmpty() || d[0] != SUB_TITLE_MARK) return null
        return d.substring(1).substringBefore('\n').trim().takeIf { it.isNotEmpty() }
    }

/** The description without its sub-title line (null when there's nothing else). */
val EpgProgram.descriptionText: String?
    get() = guideDescriptionText(description)

internal fun guideDescriptionText(description: String?): String? {
    if (description == null || !description.startsWith(SUB_TITLE_MARK)) return description
    return description.substringAfter('\n', "").trim().takeIf { it.isNotEmpty() }
}

/** "College Football : Texas at LSU", TiviMate style; just [title] when the sub-title adds nothing. */
fun guideTitleWithSub(title: String, sub: String?): String =
    if (sub.isNullOrBlank() || title.contains(sub, ignoreCase = true)) title else "$title : $sub"

enum class ZapMode { GROUP, ALL }

/** Which group Live TV opens on: the group you last watched in, Favorites, or the default group. */
enum class OpenGroup { LAST, FAVORITES, DEFAULT }

enum class ChannelSort { PLAYLIST, NUMBER, NAME }

data class CustomGroup(
    val id: String,
    val name: String,
    val channelKeys: List<String> = emptyList()
)

/** A provider account's details (Xtream user_info), when the provider gives them. */
data class PlaylistAccount(
    /** When the account runs out (0: never, or not given). */
    val expiresAtMs: Long = 0L,
    val status: String = "",
    val maxConnections: Int = 0,
    val activeConnections: Int = 0,
    val checkedAtMs: Long = 0L
) {
    /** Whole days left (0 on the last day), or null with no expiry date. */
    fun daysLeft(now: Long = System.currentTimeMillis()): Long? =
        if (expiresAtMs > 0) ((expiresAtMs - now) / 86_400_000L).coerceAtLeast(0) else null

    /** Seven days or less to go. */
    fun expiringSoon(now: Long = System.currentTimeMillis()): Boolean = (daysLeft(now) ?: Long.MAX_VALUE) <= 7

    /** "12 Mar 2027 (148 days)", "20 Oct 2026 (today)", or null. */
    fun expiryLabel(
        now: Long = System.currentTimeMillis(),
        locale: java.util.Locale = java.util.Locale.getDefault(),
        remainingLabel: (days: Long, expired: Boolean) -> String = { days, expired ->
            when {
                expired -> "expired"
                days == 0L -> "today"
                days == 1L -> "1 day"
                else -> "$days days"
            }
        }
    ): String? {
        val days = daysLeft(now) ?: return null
        val date = java.text.SimpleDateFormat("d MMM yyyy", locale).format(java.util.Date(expiresAtMs))
        return "$date (${remainingLabel(days, expiresAtMs <= now)})"
    }
}

/** The size and vertical position of subtitle text in the Live TV player. */
data class LiveSubtitleAppearance(
    val sizePercent: Int = 100,
    /** Positive values raise the text from its default position. */
    val verticalOffsetPercent: Int = 0
) {
    fun clamped(): LiveSubtitleAppearance = copy(
        sizePercent = sizePercent.coerceIn(SIZE_RANGE),
        verticalOffsetPercent = verticalOffsetPercent.coerceIn(VERTICAL_OFFSET_RANGE)
    )

    companion object {
        val SIZE_RANGE = 50..150
        val VERTICAL_OFFSET_RANGE = -10..40
        const val SIZE_STEP = 10
        const val VERTICAL_OFFSET_STEP = 5
    }
}

internal object GuideTimeSlots {
    const val AUTO = 0
    val choices = listOf(AUTO, 6, 5, 4, 3)

    fun normalize(value: Int): Int = if (value in choices) value else AUTO
}

/** How many channel rows fill the Modern Guide. */
internal object GuideRowCounts {
    const val AUTO = 0
    val choices = listOf(AUTO, 4, 5, 6, 7, 8, 9)

    fun normalize(value: Int): Int = if (value in choices) value else AUTO
}

data class LiveTvSettings(
    val showInSidebar: Boolean = true,
    val showChannelNames: Boolean = true,
    /** Long channel names wrap onto a second line in the guide instead of being cut off. */
    val twoLineChannelNames: Boolean = false,
    val detailedGuideRows: Boolean = false,
    val showChannelNumbers: Boolean = true,
    /** A red outline around the channel you're watching, in the guide's channel list. */
    val markPlayingChannel: Boolean = true,
    val showChannelLogos: Boolean = true,
    val showPreview: Boolean = true,
    val keepLiveOnHome: Boolean = false,
    val previewHomeChannels: Boolean = false,
    val muteHomePreview: Boolean = false,
    val homePreviewMinutes: Int = 0,
    val showProgramDetails: Boolean = true,
    val showFavoritesGroup: Boolean = true,
    val showRecentGroup: Boolean = true,
    val compactRows: Boolean = false,
    /** Each show's start and end time under its title in the guide (taller rows). */
    val showProgramTimes: Boolean = false,
    /** Number of half-hour columns in the Modern Guide. Zero keeps automatic sizing. */
    val guideTimeSlots: Int = GuideTimeSlots.AUTO,
    /** Number of channel rows that fill the Modern Guide. Zero keeps the standard row height. */
    val guideRows: Int = GuideRowCounts.AUTO,
    val twoLineProgramTitles: Boolean = false,
    /** Episode numbers ("S2 E5") in the guide, show info and the player's banner. */
    val showEpisodeNumbers: Boolean = true,
    /** Guide Size: COMPACT, STANDARD, LARGE or XLARGE (blank = from the old Slimmer Rows switch). */
    val guideSize: String = "",
    /**
     * The old Guide Time Shift for every guide. No longer offered: on loading it's moved onto
     * each playlist's built-in guide and each guide source (see LiveTvPreferences.moveTimeShiftsToSources),
     * then set back to 0. Still read where listings are shown, so a value synced from an older
     * version until it's moved changes nothing.
     */
    val epgOffsetMinutes: Int = 0,
    val reverseZap: Boolean = false,
    val zapMode: ZapMode = ZapMode.GROUP,
    val autoPlayLastChannel: Boolean = false,
    val rememberLastGroup: Boolean = true,
    /** Which group Live TV opens on. [rememberLastGroup] is kept equal to [OpenGroup.LAST] for older builds. */
    val openGroup: OpenGroup = OpenGroup.LAST,
    val openFullscreenOnSelect: Boolean = false,
    val infoBannerSeconds: Int = 5,
    val playlistRefreshHours: Int = 24,
    val epgRefreshHours: Int = 12,
    val epgPastHours: Int = 24,
    val epgFutureDays: Int = 3,
    val use24HourClock: Boolean = false,
    val autoReconnect: Boolean = true,
    /** A channel that won't play: switch to another channel by the same name (from another group or playlist). */
    val autoBackupChannel: Boolean = true,
    /**
     * Leaves out stray playlist entries: in a playlist whose links say what each entry is
     * (/live/, /movie/, /series/), an entry with no such marker that's named like an episode
     * ("S02 E02"). Those turned up as one-item Live TV groups.
     */
    val hideStrayEntries: Boolean = true,
    /** Catch-up replays saved to the device while they play, for instant skipping. */
    val catchupCache: Boolean = true,
    val channelSort: ChannelSort = ChannelSort.PLAYLIST,
    /** Fill the focused cell with the accent color instead of outlining it. */
    val solidHighlight: Boolean = false,
    /** Show matching channels and programs in Nuvio's search. */
    val showInSearch: Boolean = true,
    /**
     * What search shows when opened from the guide, and from On Demand. Search opened from
     * anywhere else (Home, the side menu) always shows everything.
     */
    val guideSearchLive: Boolean = true,
    val guideSearchCatalog: Boolean = false,
    val guideSearchOnDemand: Boolean = false,
    val onDemandSearchLive: Boolean = false,
    val onDemandSearchCatalog: Boolean = false,
    val onDemandSearchOnDemand: Boolean = true,
    val showAllChannelsGroup: Boolean = true,
    /** When Live TV opens, start the last channel in the preview window and highlight it. */
    val resumeLastInPreview: Boolean = true,
    /** Show how many channels each group has in the guide's group list. */
    val showGroupCounts: Boolean = true,
    /** Modern Interface: the flag or icon in front of each group in the group list. */
    val groupIcons: Boolean = true,
    /** Modern Interface: the tab Live TV opens on: "guide", "channels" or "last" (the one used last on this TV). */
    val openLiveTvTab: String = "guide",
    /** The Download button on a movie's page (off so nobody starts a download by accident). */
    val showDownloadButton: Boolean = true,
    /** Smaller info panel and preview at the top of the guide, so more channels fit. */
    val smallHeader: Boolean = false,
    /** Full-screen picture size, using Nuvio's own modes (Fit, Crop, Stretch, Cinema Zoom, …). */
    val aspectMode: String = "ORIGINAL",
    /** Show one preferred feed per station in the guide and channel overlay. */
    val groupDuplicateChannels: Boolean = false,
    /** Guide Channel filters (kept until cleared): language code ("" = all), unlabeled feeds too, and provider listings. */
    val guideFilterLanguage: String = "",
    val guideFilterIncludeUnknown: Boolean = true,
    val guideFilterListings: String = "ALL",
    /** Number channels 1, 2, 3… in the order they appear in each group (TiviMate's override). */
    val sequentialNumbers: Boolean = false,
    /** Left while watching opens overlay mode; off: Left returns to the guide's group list. */
    val overlayMode: Boolean = true,
    /** Overlay mode: OK on another channel switches to it and keeps the list open (OK on the playing one closes it). */
    val overlayKeepOpen: Boolean = false,
    /** Overlay mode: the highlighted channel's upcoming shows and show details beside the list. Off: only on Right. */
    val overlayShowDetails: Boolean = true,
    /** Open Live TV instead of Nuvio's home screen when the app starts (older setting). */
    val startOnLiveTv: Boolean = false,
    /** The page Nuvio opens on: HOME, LIVE_TV, ON_DEMAND, SEARCH, LIBRARY or DISCOVER. */
    val startPage: String = "",
    /**
     * The page the app opens on: HOME, LIVE_TV, ON_DEMAND or SPORTS. A new setting (not
     * [startPage], an older one that was taken out), so nobody starts somewhere they didn't pick.
     */
    val openOn: String = "HOME",
    /** The shape of the cards in the launcher's home-screen rows: WIDE, TALL or SQUARE. */
    val launcherCardShape: String = "WIDE",
    /** Change Logo's sources turned off, by key ("playlists", "guides", "tv-logos", "iptv-org", "tmdb"), comma-separated. */
    val logoSourcesOff: String = "",
    /** Xtream catch-up: ask for HLS (.m3u8) first, which gives replays a length for seeking. */
    val catchupPreferHls: Boolean = true,
    /**
     * The old Catch-Up Time Shift for every playlist. No longer offered: moved onto each playlist
     * on loading (see LiveTvPreferences.moveTimeShiftsToSources), then set back to 0.
     */
    val catchupShiftMinutes: Int = 0,
    /** Parental controls: a 4-digit PIN; empty = parental controls off. */
    val parentalPin: String = "",
    /** With a PIN set, lock adult groups and categories automatically. */
    val lockAdultContent: Boolean = true,
    /** With a PIN set, playlist logins and backups need the PIN. Off by default. */
    val lockLogins: Boolean = false,
    /** Small 4K / FHD / HD / SD badges next to channels you've watched. */
    val showQualityBadges: Boolean = true,
    /** The frame rate ("50 FPS") next to the picture size on the info bar. */
    val showFrameRate: Boolean = true,
    /**
     * Switch the TV's refresh rate to match the video (auto frame rate), as Nuvio's own player
     * setting: "OFF", "START" (switch when playback starts) or "START_STOP" (and put it back after).
     */
    val frameRateMode: String = "OFF",
    /** Show On Demand in Nuvio's side menu (when there's something to show). */
    val onDemandInSidebar: Boolean = true,
    /**
     * On Demand at all: its page, Search results and the stream list. Off the menu only
     * ([onDemandInSidebar] false) keeps the rest. Missing on older setups: on, so an old "off" becomes
     * "Off the menu only".
     */
    val onDemandEnabled: Boolean = true,
    /** Recordings in the side menu (once anything is recorded or set to record). */
    val recordingsInSidebar: Boolean = true,
    /**
     * The side menu's order (Settings → Menu & Features): page ids, comma separated ("search,library,
     * calendar,livetv,sports,ondemand,discover"). Home stays first and Settings last. Empty = the usual order.
     */
    val sideMenuOrder: String = "",
    /** Pages taken off the side menu (ids as above; Live TV, Sports and On Demand use their own switches). */
    val sideMenuHidden: String = "",
    /** Calendar in the side menu even before any show's bell is rung. */
    val calendarInMenu: Boolean = false,
    /** Side menu: the thin line above the first Live TV page. */
    val videosEnabled: Boolean = false,
    val musicEnabled: Boolean = false,
    val musicWhileBrowsing: Boolean = true,
    /** Music keeps playing after you leave the app for the TV home screen. */
    val musicBackgroundPlay: Boolean = false,
    val sideMenuLine: Boolean = true,
    /** Side menu: draw everything a little smaller when the pages don't fit, instead of scrolling. */
    val sideMenuFit: Boolean = true,
    /** Calendar: your shows' next episodes in Home's Upcoming row. */
    val calendarUpcomingRow: Boolean = true,
    /** Calendar: a "new episode" card in Continue Watching for shows you rang the bell on. */
    val calendarNewEpisodeCards: Boolean = true,
    /** Calendar: hide titles and pictures of episodes you haven't reached yet. */
    val calendarHideSpoilers: Boolean = true,
    /** Calendar: the country for Airing Today and movie release dates (two letters). */
    val calendarCountry: String = "US",
    /** Calendar: Airing Today leaves out news, talk and sports shows. */
    val calendarSkipNewsTalk: Boolean = true,
    /** Calendar: games for the teams you follow in Sports. */
    val calendarSports: Boolean = true,
    /** Calendar: opens in "LIST" or "MONTH" view. */
    val calendarView: String = "LIST",
    /** OK on an episode that's in your Live TV guide: "LIVE" (Live TV options) or "PAGE" (the show page). */
    val calendarOkAction: String = "LIVE",
    /** Recently aired: only what you haven't watched. */
    val calendarHideWatched: Boolean = false,
    /** Offer "Watch On Demand" in Nuvio's stream list for movies and episodes. */
    val onDemandInStreams: Boolean = true,
    /** Where the On Demand tab sits in the stream list: FIRST, AFTER_FIRST (the first addon) or LAST. */
    val onDemandStreamsPosition: String = "LAST",
    /** Auto-play may pick your provider's copy (only when its tab is first). */
    val onDemandAutoPlay: Boolean = false,
    /** Play on a title opened from On Demand goes straight to your provider's copy (no source list). */
    val onDemandPlayDirect: Boolean = false,
    /** The order of Nuvio's search results: "live", "ondemand" and "catalog", comma separated. */
    val searchOrder: String = "live,ondemand,catalog",
    /** OK on a channel in search plays it behind the results first (OK again: full screen). */
    val searchPreview: Boolean = true,
    /** How Live TV results look in search: "posters" (the original row), "cards" (wide cards in a grid) or "list". */
    val searchResultsView: String = "cards",
    /**
     * Modern Interface search: the tab it opens on when started from the guide / from On Demand:
     * "everything", "live", "ondemand" or "catalog". Empty = follow the old per-place switches above.
     */
    val searchStartGuide: String = "",
    val searchStartOnDemand: String = "",
    /** Modern Interface search: whether "Everything" also includes Nuvio's movies and shows ("on", "off", or "auto" = follow the old switch). */
    val searchEverythingCatalog: String = "auto",
    /** On Demand posters from your own addons (off = the provider's images only). */
    val onDemandAddonPosters: Boolean = true,
    /** Several playlists: list each playlist's groups under a foldable heading. */
    val groupPlaylistHeadings: Boolean = true,
    /** Channel name editor (TiviMate style): prefixes/suffixes to remove, comma-separated. */
    val nameRemovals: String = "",
    /** Also take those prefixes/suffixes off group names (off by default). */
    val cleanGroupNames: Boolean = false,
    /** Take the country identifier ("NL", "US", "UK") off individual channel names automatically. */
    val cleanChannelNames: Boolean = false,
    /** Apply the same cleanup words to provider movie and series group labels. */
    val cleanVodGroupNames: Boolean = false,
    /** Hidden developer tools (Test poster lookup). Turned on with a secret word. */
    val developerTools: Boolean = false,
    /** Satellite-box style: picking a group lands on the channel names (OK plays, Right opens the schedule). */
    val browseByChannelName: Boolean = false,
    /** Show which playlist the highlighted channel comes from in the info panel. */
    val showPlaylistInInfo: Boolean = true,
    /** The vertical line marking the current time in the guide. */
    val showNowLine: Boolean = true,
    /** Modern Interface: the flat charcoal look (neutral grays, rounder cards) in the guide and the Sports hub. */
    val modernInterface: Boolean = false,
    /** Modern Interface motion: "smooth" (focus scale and fades), "light" (fades only) or "off". */
    val modernMotion: String = "smooth",
    /** Modern Interface: the glow from each team's colour on the match cards. */
    val modernCardGradient: Boolean = true,
    /** Modern Interface full screen info bar: "fade", "panel" or "full". */
    val modernFullBar: String = "fade",
    /** Modern Interface: a country flag before each channel category that names a country. */
    val modernFlags: Boolean = true,
    /** Modern Interface size for Live TV and Sports: "compact", "default", "large" or "xlarge". */
    val modernSize: String = "default",
    /** Send Dolby / DTS audio untouched to the TV or speaker (off: the app decodes it). */
    val audioPassthrough: Boolean = true,
    /** Show posters for what's on; off: just the channel logo (no poster lookups at all). */
    val showPosters: Boolean = true,
    /** On Demand: show each title once, even when the provider lists several copies. */
    val vodMergeDuplicates: Boolean = true,
    /** On Demand: leave out movies and series made in another language than English (TMDB's original language, or the provider's own language labels). */
    val vodHideNonEnglish: Boolean = false,
    /** Home rows from a playlist's group or category are named with the playlist ("UK: Entertainment - HBStrong"). */
    val homeRowPlaylistNames: Boolean = true,
    /** On Demand: how categories are sorted unless you picked one for that category (VodSort name). */
    val vodDefaultSort: String = "DEFAULT",
    /** Recordings: where new ones are saved ("" = this device, else a storage volume's id). */
    val recordingStorage: String = "",
    /** Recordings: when storage runs low, "STOP" (stop recording) or "DELETE_OLDEST". */
    val recordingSpaceRule: String = "STOP",
    /** Recordings: finished ones older than this many days are deleted by themselves (0 = never). */
    val recordingKeepDays: Int = 0,
    val showCommercialSkip: Boolean = false,
    val detectCommercials: Boolean = false,
    val autoSkipCommercials: Boolean = false,
    /** Finished recordings: OFF, or hardware HEVC compression while this app is idle. */
    val recordingOptimization: String = "OFF",
    /** Recordings start this many minutes before the show and keep going this many after. */
    val recordPreMinutes: Int = 2,
    val recordPostMinutes: Int = 5,
    // ---- Live TV row on Nuvio's home screen
    /** Show the Live TV row on the home screen at all. */
    val homeRowEnabled: Boolean = true,
    /** Nuvio profiles (by id) that have the Live TV home row turned off; on for every other profile. */
    val homeRowHiddenProfiles: Set<Int> = emptySet(),
    /** Above (true) or below (false) Continue watching. */
    val homeRowAboveContinueWatching: Boolean = false,
    /** What it shows: "favorites", "recent", or a group id (e.g. one of your own groups). */
    val homeRowSource: String = "favorites",
    /** Row title; empty = "Live TV". */
    val homeRowTitle: String = "",
    /** "yours" (as in the guide), "number" or "ending" (ending soonest first). */
    val homeRowSort: String = "yours",
    /** How many channels (0 = all). */
    val homeRowLimit: Int = 20,
    /** Leave out channels showing only "Programming" / no information. */
    val homeRowHidePlaceholders: Boolean = true,
    /** OK opens the guide on the channel instead of playing it full screen. */
    val homeRowOpensGuide: Boolean = false,
    /** A "Next: 9:00 The News" line on each card. */
    val homeRowShowNext: Boolean = false,
    /** Compact cards: logo and show name only. */
    val homeRowCompact: Boolean = false,
    /** Live TV buffer: "none" (the least the player can run on), "small" (fast channel changes), "normal", "large", "xlarge". */
    val bufferSize: String = "normal",
    /** Build a local live-playback cushion with gentle, pitch-preserving speed adjustment. */
    val adaptiveLiveBufferEnabled: Boolean = false,
    /** Group list order: "custom" (yours, from Reorder groups), "playlist" or "name" (A–Z). */
    val groupSort: String = "custom",
    /** Pause and rewind live TV (channels without catch-up): record while paused. */
    val timeshiftEnabled: Boolean = true,
    /** How much to keep, in minutes. */
    val timeshiftMinutes: Int = 10,
    /** Rewind anytime: a rolling buffer of the channel you watch full screen (not only after pausing). */
    val rewindAlways: Boolean = false,
    /** Turn closed captions on automatically when a channel has them. */
    val captionsByDefault: Boolean = false,
    val subtitleAppearance: LiveSubtitleAppearance = LiveSubtitleAppearance(),
    /** On-screen clock while watching: "always", "panel" (only with the info panel) or "never". */
    val clockMode: String = "panel",
    /** Corner for the always-on clock: "top_left", "top_right", "bottom_left", "bottom_right". */
    val clockPosition: String = "top_right",
    /** "small", "medium" or "large". */
    val clockSize: String = "medium",
    /** How solid the always-on clock is, in percent. */
    val clockOpacity: Int = 70,
    /** A soft dark pill behind the always-on clock. */
    val clockBackground: Boolean = true,
    /** How dark the info panel's background is: "standard", "darker" or "solid". */
    val panelBackground: String = "darker",
    /** How dark the info panel above the guide and the guide's bars are (the play bar has its own, [panelBackground]). */
    val guideInfoBackground: String = "darker",
    /** The backdrop behind the guide, Sports hub and On Demand: "auto" (match the theme, the default), "onyx", or an app icon color: "original", "arctic", "emerald", "rose", "copper", "graphite". */
    val guideBackdrop: String = "auto",
    /** The row of recently watched channels at the bottom of the full info panel (OK). */
    val recentInPanel: Boolean = true,
    /**
     * The Channel Row under the full play bar: "OFF" hides it; anything else shows it. (Older
     * builds also used "RECENT" / "FAVORITES" for which list it showed; see [PanelRowLists].)
     */
    val panelRow: String = "RECENT",
    /** The Channel Row's lists, one per line, in order: "1|id" (on) or "0|id" (off). Empty = from [panelRow]. */
    val panelRowLists: String = "",
    /** The Channel Row's list used last, so it opens there again. */
    val panelRowLast: String = "",
    /** Which list the Channel Row opens on: "last" (the one used last) or "first". */
    val panelRowOpens: String = "last",
    /** Headings in the Backups list and a game's channels: "SOURCE" (playlist / add-on), "QUALITY" or "NONE". See [BackupOrder]. */
    val backupGroupBy: String = "SOURCE",
    /** Playlists (ids) and add-ons ("addon|name"), one per line, in the order chosen. Empty: the app's order. */
    val backupSourceOrder: String = "",
    /** Qualities ("4K,FHD,HD,SD,?"), in the order chosen. Empty: best first. */
    val backupQualityOrder: String = "",
    /** Preferred channel groups ("playlistId<TAB>group name"), one per line, best first. Empty: none. */
    val backupGroupOrder: String = "",
    /** OK opens Recent Channels from fullscreen live playback. */
    val simpleLiveTv: Boolean = false,
    /** Channel surfing: Up / Down show other channels on the info bar; OK switches. */
    val channelSurf: Boolean = false,
    /** Parts of the full-screen bar switched off (⚙ → Play bar layout), comma separated. */
    val barHidden: String = "",
    /** Parts of the guide's info panel that are switched off (see GuideInfoPart), comma separated. */
    val guideInfoHidden: String = "",
    /** Rows on the launcher home screen: "sports", "favorites", "recent" (comma separated; empty = none). */
    val launcherRows: String = "",
    /** Passive progress banners for playlist, TV guide and On Demand imports. */
    val showImportProgress: Boolean = true,
    /** Visibility only, independent of the Favorites group and catch-up playback. */
    val showGuideFavoriteBadge: Boolean = true,
    val showGuideCatchupBadge: Boolean = true,
)

data class LiveUserState(
    val hiddenChannels: Set<String> = emptySet(),
    val hiddenGroups: Set<String> = emptySet(),
    val favorites: List<String> = emptyList(),
    val recent: List<String> = emptyList(),
    /** Recently watched channel key -> the group it was last opened from (your own group, Favorites…). */
    val recentGroups: Map<String, String> = emptyMap(),
    val lastChannelKey: String? = null,
    val previousChannelKey: String? = null,
    val lastGroupId: String? = null,
    val channelNames: Map<String, String> = emptyMap(),
    /** Channel key -> the logo picked with "Change Logo" (an address). */
    val channelLogos: Map<String, String> = emptyMap(),
    val channelNumbers: Map<String, Int> = emptyMap(),
    val groupNames: Map<String, String> = emptyMap(),
    val groupOrder: List<String> = emptyList(),
    val customGroups: List<CustomGroup> = emptyList(),
    /** Channel key -> EPG assigned by hand from the long-press menu. */
    val epgOverrides: Map<String, EpgAssignment> = emptyMap(),
    /** Group id -> channel keys in the order you set with "Reorder channels". */
    val channelOrder: Map<String, List<String>> = emptyMap(),
    /** Group id -> channels copied into it from other groups ("Copy channel"). */
    val channelCopies: Map<String, List<String>> = emptyMap(),
    /** Groups (and On Demand categories, prefixed "vod:") that need the parental PIN. */
    val lockedGroups: Set<String> = emptySet(),
    /** Groups you starred ("Add to favorite groups"): listed first, above every playlist. */
    val favoriteGroups: Set<String> = emptySet(),
    /** Favorites / your own groups arranged by hand: they keep that order even with Name or Number sort. */
    val ownOrderLists: Set<String> = emptySet(),
    /** Shows you asked to be reminded about. */
    val reminders: List<Reminder> = emptyList(),
    /** Channel key -> picture quality seen when it last played ("4K", "FHD", "HD", "SD"). */
    val channelQuality: Map<String, String> = emptyMap(),
    /** Channel key -> the audio track you picked there ("language|label|channels"). */
    val channelAudio: Map<String, String> = emptyMap(),
    /** Channel key -> your caption choice there: "off", "on|cc" (closed captions) or "on|sub|<label>". */
    val channelCaptions: Map<String, String> = emptyMap(),
    /** On Demand categories you hid ("movie:<playlist>:<category>" / "series:…"). */
    val vodHiddenCategories: Set<String> = emptySet(),
    /** On Demand page: your order of the provider's groups (category uids), and your names for them. */
    val vodGroupOrder: List<String> = emptyList(),
    val vodGroupNames: Map<String, String> = emptyMap(),
    /** On Demand: the sort you picked for a category (category uid -> VodSort name). */
    val vodSorts: Map<String, String> = emptyMap(),
    /** On Demand: the one playlist picked at the top of the page (null = every playlist). */
    val vodPlaylist: String? = null,
    /** On Demand: Tidy View (Trending rows, Genres and Directors collections) instead of the provider's groups. */
    val vodTidy: Boolean = false,
    /** On Demand Tidy View: parts switched off ("part:trend", "part:genres"…) and hidden genres / directors (folder ids). */
    val vodTidyHidden: Set<String> = emptySet(),
    /** On Demand titles taken off Home's On Demand rows (their uids); Continue Watching keeps its own list. */
    val vodHiddenHome: Set<String> = emptySet(),
    /** Playlists this profile doesn't show (their ids): no channels, On Demand or Sports from them. */
    val hiddenPlaylists: Set<String> = emptySet()
) {
    /** An On Demand category (uid "movie:<playlist>:<category>") hidden here, on its own or with its playlist. */
    fun hidesVodCategory(uid: String): Boolean =
        uid in vodHiddenCategories || (hiddenPlaylists.isNotEmpty() && uid.split(':').getOrNull(1) in hiddenPlaylists)

    /** A channel from a playlist this profile doesn't show. */
    fun hidesPlaylistOf(channel: LiveChannel): Boolean =
        hiddenPlaylists.isNotEmpty() && channel.sourceId in hiddenPlaylists
}

/** "Remind me" on an upcoming show. */
data class Reminder(
    val channelKey: String,
    val channelName: String,
    val title: String,
    val startMs: Long
)

/** A channel's guide, picked by hand: which EPG source, and which channel inside it. */
data class EpgAssignment(val sourceId: String, val xmltvId: String) {
    /** "Unassign" in Assign EPG: the channel gets no guide at all (not even an automatic match). */
    val isNone: Boolean get() = sourceId == NONE

    /**
     * "Automatic" on a copied channel whose original is unassigned: matched automatically, instead of following the
     * original. No guide has this id, so where it isn't known it counts as a pick from a guide that is gone, which is
     * matched automatically too.
     */
    val isAutomatic: Boolean get() = sourceId == AUTOMATIC

    companion object {
        const val NONE = "__none__"
        const val AUTOMATIC = "__auto__"
        val None = EpgAssignment(NONE, "none")
        val Automatic = EpgAssignment(AUTOMATIC, "auto")

        /** What to save for [key] so that it is matched automatically (null: nothing saved for it). */
        fun automaticFor(key: String, picks: Map<String, EpgAssignment>): EpgAssignment? =
            Automatic.takeIf { ChannelPlacement.isPlacement(key) && picks[ChannelPlacement.baseKeyOf(key)]?.isNone == true }

        /** The Unassign / Automatic button in Assign EPG: what to save for [key], which follows its original until it has a pick of its own. */
        fun toggleUnassigned(key: String, picks: Map<String, EpgAssignment>): EpgAssignment? {
            val shown = picks[key] ?: picks[ChannelPlacement.baseKeyOf(key)]
            return if (shown?.isNone == true) automaticFor(key, picks) else None
        }
    }
}

/** One loaded EPG source and its channel list, for the "Change EPG" picker. */
data class EpgSourceChannels(
    val sourceId: String,
    val name: String,
    /** Short label shown under each channel in the picker, e.g. "github.com". */
    val label: String,
    val channels: List<EpgChannelEntry>,
    /** Guide channel ids already feeding a playlist channel (matched or assigned). */
    val usedIds: Set<String> = emptySet(),
    /** The playlists this guide is switched on for (null = every playlist). */
    val playlistIds: Set<String>? = null
)

data class EpgChannelEntry(
    val id: String,
    val names: List<String>,
    val icon: String?
) {
    val displayName: String get() = names.firstOrNull() ?: id
}

/** A row in the TiviMate-style group panel. */
/**
 * The provider's own group order (Xtream logins list their categories in the order the provider
 * set). Group id -> place; groups it doesn't name keep the order their channels come in.
 */
object PlaylistGroupOrder {
    private val state = kotlinx.coroutines.flow.MutableStateFlow<Map<String, Int>>(emptyMap())
    val changes: kotlinx.coroutines.flow.StateFlow<Map<String, Int>> = state
    var ranks: Map<String, Int>
        get() = state.value
        set(value) { state.value = value }
}

data class ChannelGroup(
    val id: String,
    val title: String,
    val count: Int,
    val special: Boolean = false,
    /** The playlist a playlist group comes from (null for special and your own groups). */
    val sourceId: String? = null,
    /** Needs the parental PIN (and its channels are kept out of other lists). */
    val locked: Boolean = false,
    /** Starred as a favorite group: listed first, above the playlist headings. */
    val favorite: Boolean = false
) {
    /** The playlist heading it's listed under (null: at the top, with your own and favorite groups). */
    val section: String? get() = if (favorite) null else sourceId

    companion object {
        const val ALL = "__all__"
        const val FAVORITES = "__fav__"
        const val RECENT = "__recent__"
        const val SEARCH = "__search__"
        const val CUSTOM_PREFIX = "custom:"
    }
}


/** One list in the play bar's Channel Row: Recently watched, Favorites, or one of your groups. */
data class PanelRowList(val id: String, val on: Boolean)

/** Reading and writing [LiveTvSettings.panelRowLists]. */
object PanelRowLists {
    const val RECENT = ChannelGroup.RECENT
    const val FAVORITES = ChannelGroup.FAVORITES

    /** Every list, on or off, in order. Recently watched and Favorites are always there. */
    fun parse(s: LiveTvSettings): List<PanelRowList> {
        if (s.panelRowLists.isBlank()) {
            // Before lists could be picked: the one list the old setting chose.
            return if (s.panelRow == "FAVORITES") listOf(PanelRowList(FAVORITES, true), PanelRowList(RECENT, false))
            else listOf(PanelRowList(RECENT, true), PanelRowList(FAVORITES, false))
        }
        val out = s.panelRowLists.split('\n').mapNotNull { line ->
            val bar = line.indexOf('|')
            if (bar < 1 || bar == line.lastIndex) null else PanelRowList(line.substring(bar + 1), line.substring(0, bar) == "1")
        }.distinctBy { it.id }.toMutableList()
        if (out.none { it.id == RECENT }) out += PanelRowList(RECENT, false)
        if (out.none { it.id == FAVORITES }) out += PanelRowList(FAVORITES, false)
        return out
    }

    fun encode(lists: List<PanelRowList>): String =
        lists.joinToString("\n") { (if (it.on) "1|" else "0|") + it.id }

    fun shown(s: LiveTvSettings): Boolean = s.panelRow != "OFF"

    /** The row on or off, keeping its lists as they are. */
    fun setShown(s: LiveTvSettings, on: Boolean): LiveTvSettings =
        s.copy(panelRow = if (on) "RECENT" else "OFF", panelRowLists = encode(parse(s)))

    fun withLists(s: LiveTvSettings, lists: List<PanelRowList>): LiveTvSettings =
        s.copy(panelRowLists = encode(lists))
}

/** The start page, including the older "Open Live TV when Nuvio starts" switch. */
val LiveTvSettings.effectiveStartPage: String
    get() = startPage.ifBlank { if (startOnLiveTv) "LIVE_TV" else "HOME" }


/**
 * Channel name editor, TiviMate style: removes each listed prefix or suffix (like "USA", "US:",
 * "24/7", "FHD") from the start or end of channel names, along with the separator next to it
 * (":", "|", "-", "/", brackets or spaces). Matching ignores case; the text must be a whole word
 * or symbol group, so "US" never cuts the start of "USA Network".
 */
object ChannelNameEditor {

    fun terms(raw: String): List<String> =
        raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinct().sortedByDescending { it.length }

    /** The prefix / suffix / suffix-check patterns for one term, built once and reused. */
    private class Compiled(val prefix: Regex, val suffix: Regex, val suffixCheck: Regex)

    @Volatile private var compiledFor: List<String> = emptyList()
    @Volatile private var compiled: List<Compiled> = emptyList()
    @Volatile private var lowerFor: List<String> = emptyList()
    @Volatile private var lowerTerms: List<String> = emptyList()

    private fun lowered(terms: List<String>): List<String> {
        if (terms == lowerFor) return lowerTerms
        val l = terms.map { it.lowercase() }
        lowerTerms = l
        lowerFor = terms
        return l
    }

    /**
     * Whether any term sits at the very start or end of the name (ignoring brackets and spaces),
     * the only places it can be removed from. Simply containing a term isn't enough: "us" is in
     * "Music" and "Discovery", "hd" and "sd" in plenty of words, which sent nearly every channel
     * through all the patterns and made channel lists with these terms slow to load.
     */
    private fun atEdge(lower: String, terms: List<String>): Boolean {
        // Providers wrap names in all sorts of symbols ("US ➤ ESPN", "★ UK | Sky", "|US| ESPN"),
        // so look past any leading or trailing symbols, not just brackets.
        val start = lower.trimStart { !it.isLetterOrDigit() }
        val end = lower.trimEnd { !it.isLetterOrDigit() }
        val rawStart = lower.trimStart()
        val rawEnd = lower.trimEnd()
        return terms.any { t ->
            start.startsWith(t) || end.endsWith(t) || rawStart.startsWith(t) || rawEnd.endsWith(t)
        }
    }

    private fun compile(terms: List<String>): List<Compiled> {
        if (terms == compiledFor) return compiled
        val list = terms.map { t ->
            val q = Regex.escape(t)
            val opts = setOf(RegexOption.IGNORE_CASE)
            // A plain ASCII word or number must stand alone ("HD" is not the end of "XHD", "4K"
            // is not the start of "4KIDS"). Tags written in special letters (ᴴᴰ) can be stuck on.
            val ascii = t.all { it.code < 128 && it.isLetterOrDigit() }
            val before = if (ascii) """(?<![\p{L}\p{N}])""" else ""
            val after = if (ascii) """(?![\p{L}\p{N}])""" else ""
            // Prefix: "USA: ESPN", "[USA] ESPN", "|US| ESPN", "USA - ESPN", "US ➤ ESPN". A plain
            // word needs a symbol after it (closing bracket, colon, bar, arrow...), so "USA"
            // never eats "USA Network".
            val prefix = if (t.all { it.isLetter() }) {
                Regex(
                    """^[^\p{L}\p{N}]*$q\s*[^\p{L}\p{N}\s(\[{<][^\p{L}\p{N}(\[{<]*""",
                    opts
                )
            } else {
                Regex("""^[^\p{L}\p{N}]*$q$after[^\p{L}\p{N}(\[{<]*""", opts)
            }
            // Suffix: "ESPN HD", "ESPN (US)", "ESPN | FHD", "ESPN 24/7", "ESPN ➤ US"
            Compiled(
                prefix,
                Regex("""[^\p{L}\p{N}+&)\]}]*$before$q[^\p{L}\p{N}]*$""", opts),
                Regex("""$before$q[^\p{L}\p{N}]*$""", opts)
            )
        }
        compiled = list
        compiledFor = terms
        return list
    }

    /**
     * Terms a playlist uses as a prefix with just a space after it ("USA ESPN", "USA CNN"): five
     * or more of its channels start that way. Then the space alone counts as the separator.
     * Otherwise it doesn't, so a lone "USA Network" keeps its name.
     */
    fun spacePrefixes(names: Collection<String>, terms: List<String>): Set<String> {
        val words = terms.filter { t -> t.all { it.isLetter() } }.map { it.lowercase() }
        if (words.isEmpty()) return emptySet()
        val counts = HashMap<String, Int>()
        for (n in names) {
            val l = n.trimStart { !it.isLetterOrDigit() }.lowercase()
            for (w in words) {
                if (l.length > w.length + 1 && l[w.length] == ' ' && l.startsWith(w)) {
                    counts[w] = (counts[w] ?: 0) + 1
                }
            }
        }
        return counts.filterValues { it >= 5 }.keys
    }

    fun clean(name: String, terms: List<String>, spacePrefixes: Set<String> = emptySet()): String {
        if (terms.isEmpty()) return name
        var start = name.trim()
        // A playlist-wide "USA " prefix: off once ("USA USA Network" keeps "USA Network").
        if (spacePrefixes.isNotEmpty()) {
            val body = start.trimStart { !it.isLetterOrDigit() }
            val l = body.lowercase()
            spacePrefixes.firstOrNull { l.startsWith("$it ") }?.let { w ->
                val rest = body.substring(w.length).trim()
                if (rest.isNotBlank()) start = rest
            }
        }
        // Fast path: most names have none of the terms at either end, so skip the patterns.
        val lowerTerms = lowered(terms)
        if (!atEdge(start.lowercase(), lowerTerms)) return start
        val patterns = compile(terms)
        var out = start
        var changed = true
        var guard = 0
        while (changed && guard++ < 6) {
            // Nothing left at either end to remove: done.
            if (guard > 1 && !atEdge(out.lowercase(), lowerTerms)) break
            changed = false
            for (c in patterns) {
                val p = c.prefix.replace(out, "").trim()
                if (p != out && p.isNotBlank()) { out = p; changed = true }
                if (c.suffixCheck.containsMatchIn(out)) {
                    val sfx = c.suffix.replace(out, "").trim()
                    if (sfx != out && sfx.isNotBlank()) { out = sfx; changed = true }
                }
            }
        }
        return out
    }


    // ---------------------------------------------------------------- automatic cleanup

    /**
     * Automatic channel name cleanup: takes the country or language label a provider puts at the start
     * or the end of a name off ("NL: Ziggo Sport", "|UK| Sky Sports", "ESPN (US)", "ESPN US HD") and
     * leaves everything else alone. See [ChannelNameCleaner] for the rules and what it never touches.
     */
    fun autoClean(name: String): String = ChannelNameCleaner.clean(name)

    /** Common ones, for "Add common prefixes and suffixes". */
    const val COMMON = "USA, US, UK, CA, AU, 24/7, FHD, HD, SD, UHD, 4K, HEVC, RAW, VIP, ᴴᴰ, ᵁᴴᴰ, ᶠᴴᴰ"
}


/**
 * Hidden developer tools (Test poster lookup, Remote button tester). Turned on with the secret
 * word and kept only in memory, so they switch off again the next time the app starts.
 */
object DeveloperTools {
    val enabled = kotlinx.coroutines.flow.MutableStateFlow(false)
    fun toggle() { enabled.value = !enabled.value }
}


/**
 * What Live TV did while loading, with timings, for the hidden "Live TV start-up report"
 * (developer tools): shows whether the saved channel list and guide were used, and why not.
 */
object LiveTvLoadReport {
    /** Which Live TV kit this app was built from: changed with every kit, so a report shows the exact build. */
    const val KIT_STAMP = "2026-12-31 17:03"

    /** The first line of every report: kit and app version, so it's clear which build wrote it. */
    val buildLine: String
        get() = "Build: kit $KIT_STAMP · app ${com.nuvio.tv.BuildConfig.VERSION_NAME} (${com.nuvio.tv.BuildConfig.VERSION_CODE})"

    private val startedAt = System.currentTimeMillis()
    val lines = kotlinx.coroutines.flow.MutableStateFlow<List<String>>(emptyList())

    /** One summary line for each of the last few videos with seek thumbnails; never pushed out by [lines]. */
    val thumbnails = kotlinx.coroutines.flow.MutableStateFlow<Map<Int, String>>(emptyMap())

    fun keepThumbnailLine(video: Int, text: String) {
        val line = redactReportText("Seek thumbnails: $text")
        thumbnails.update { old -> (old + (video to line)).entries.sortedBy { it.key }.takeLast(3).associate { it.key to it.value } }
    }

    fun thumbnailLines(): List<String> = thumbnails.value.values.toList()

    fun add(text: String) {
        val t = (System.currentTimeMillis() - startedAt) / 100 / 10.0
        val safe = redactReportText(text)
        lines.update { (it + "+${t}s  $safe").takeLast(160) }
        // Also in the system log, so the timings can be read off the box (adb logcat -s LiveTvReport).
        runCatching { android.util.Log.i("LiveTvReport", "+${t}s  $safe") }
    }

    /** How the last opening of Live TV went. At the top of every report, since the lines themselves roll off. */
    @Volatile private var lastOpening: String? = null

    /** Notes how Live TV opened (see [lastOpening]). */
    fun opened(text: String) {
        lastOpening = text
        add(text)
    }

    /** The device, for the top of the short report. */
    val deviceLine: String
        get() = "Android ${android.os.Build.VERSION.RELEASE} · ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}"

    /**
     * The report cut down to fit one Discord message (2,000 characters) without losing what
     * matters: lines that repeat are kept once with how many times ("×12"), problems and
     * timings always stay, and routine lines go first (oldest first) when it's still too long.
     */
    fun shortText(limit: Int = 1_900): String = ReportShortener.shorten(
        header = (listOf("kit $KIT_STAMP · ${com.nuvio.tv.BuildConfig.VERSION_NAME} (${com.nuvio.tv.BuildConfig.VERSION_CODE}) · $deviceLine") +
            settingsLines() + listOfNotNull(lastOpening) + thumbnailLines()).joinToString("\n"),
        lines = lines.value,
        limit = limit
    )

    /** The whole report, as it's opened from a phone: build, the settings lines, then every line. */
    fun fullText(): String = (listOf(buildLine) + settingsLines() + listOfNotNull(lastOpening) + thumbnailLines() + lines.value).joinToString("\n")

    /**
     * Reads the settings that decide what's shown (profile, playlists, On Demand view), set up by
     * LiveTvPreferences. Read fresh for every copy, since the oldest report lines roll off.
     */
    @Volatile var settingsSource: (suspend () -> List<String>)? = null

    /** [settingsSource] now (blocks briefly: call off the main thread). */
    fun settingsLines(): List<String> {
        val source = settingsSource ?: return emptyList()
        return runCatching {
            kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) {
                kotlinx.coroutines.withTimeoutOrNull(2_000) { source() }
            }
        }.getOrNull() ?: listOf("Settings: couldn't be read")
    }

    /** The settings lines, worded the same as the phone app's. */
    fun describeSettings(
        profile: String,
        playlists: List<PlaylistSource>,
        user: LiveUserState,
        settings: LiveTvSettings,
    ): List<String> {
        fun onOff(on: Boolean) = if (on) "on" else "off"
        val playlistLine = if (playlists.isEmpty()) "Playlists: none" else "Playlists: " + playlists.joinToString(" | ") { p ->
            val parts = buildList {
                add(if (p.enabled) "on" else "off")
                if (p.liveEnabled && p.sportsOnly) add("Sports Hub only")
                if (p.id in user.hiddenPlaylists) add("HIDDEN on this profile")
                add(if (p.importLive) "live on" else "live off")
                add(if (p.importVod) "movies & series on" else "movies & series off")
            }
            "\"${p.name}\": " + parts.joinToString(", ")
        }
        val picked = user.vodPlaylist
        val pickedText = when (picked) {
            null -> "all playlists"
            else -> playlists.firstOrNull { it.id == picked }?.name?.let { "\"$it\"" } ?: "a playlist that's gone (shows all)"
        }
        val onDemandLine = "On Demand view: Tidy View ${onOff(user.vodTidy)} · Hide Non-English Titles ${onOff(settings.vodHideNonEnglish)}" +
            " · playlist picker: $pickedText · hidden groups: ${user.vodHiddenCategories.size}"
        return listOf("Profile: $profile", playlistLine, onDemandLine)
    }
}

/** Shortens reports for pasting (see [LiveTvLoadReport.shortText]). */
object ReportShortener {
    private val TIME = Regex("""^\+(\d+(?:\.\d)?)s\s+""")
    private val NUMBERS = Regex("""\d+(?:[.,]\d+)*""")
    private val SAMPLE_READERS = Regex("""\bR\d+\{""")
    private val LOOKUP_TIMINGS = Regex("""\b\d+ms\b|(?<=add-on search #)\d+""")
    private val PROBLEM = Regex(
        """(?i)\b(fail|failed|couldn'?t|could not|error|timed? ?out|refused|won'?t|denied|missing|out of date|froze|crash|exception|not found|invalid|unreachable|no space|expired|expires|blocked|http [45]\d\d|\b[45]\d\d\b)"""
    )
    private val TIMING = Regex("""(?i)(\bin \d+(?:\.\d+)? ?(?:s|ms|min)\b|finished|ready|stored|searched|waited|read and set aside|took)""")
    private val NOISE = listOf(
        "Launcher rows:", "Sync: other TV's setup is the same", "display already at", "Assign EPG lists:"
    )

    private class Line(val index: Int, val time: String, val text: String, val priority: Int, var count: Int = 1)

    fun shorten(header: String, lines: List<String>, limit: Int): String {
        // Parse, and keep each repeated line once (its last time), with how often it came.
        val byKey = LinkedHashMap<String, Line>()
        val lastVideo = lines.indexOfLast { "NuTube: " in it }
        lines.forEachIndexed { i, raw ->
            val m = TIME.find(raw)
            val secs = m?.groupValues?.get(1)?.toDoubleOrNull()
            val time = when {
                secs == null -> ""
                secs < 10 -> "%.1fs".format(java.util.Locale.US, secs)
                else -> "${secs.toLong()}s"
            }
            var text = if (m != null) raw.substring(m.value.length) else raw
            val vpnWait = text.startsWith("VPN: vpn_verification_wait:")
            val video = text.startsWith("NuTube: ")
            val cap = when {
                video -> 400
                text.startsWith("Multiview sample:") || text.startsWith("VPN: vpn_traffic:") || vpnWait -> 700
                else -> 220
            }
            if (text.length > cap) text = text.take(cap - 3) + "..."
            val sourceLookup = text.startsWith("Source lookup (")
            val prio = when {
                sourceLookup && text.contains("On Demand only:") -> 0
                video && i == lastVideo -> 0
                vpnWait || PROBLEM.containsMatchIn(text) -> 0
                NOISE.any { text.contains(it) } -> 3
                TIMING.containsMatchIn(text) -> 1
                else -> 2
            }
            val readerIds = if (text.startsWith("Multiview sample:")) SAMPLE_READERS.findAll(text).joinToString(",") { it.value } else ""
            // Compare consecutive episodes without collapsing their numbers or different HTTP errors.
            val key = when {
                video -> text // Resolutions, decoder names and HDR types can differ only by digits.
                sourceLookup -> LOOKUP_TIMINGS.replace(text, "#")
                else -> readerIds + NUMBERS.replace(text, "#")
            }
            val prev = byKey.remove(key)
            byKey[key] = Line(i, time, text, prio, (prev?.count ?: 0) + 1)
        }
        val kept = byKey.values.sortedBy { it.index }.toMutableList()
        fun render(list: List<Line>, dropped: Int): String = buildString {
            append(header)
            list.forEach { l ->
                append('\n')
                if (l.time.isNotEmpty()) append(l.time).append(' ')
                append(l.text)
                if (l.count > 1) append(" (×").append(l.count).append(')')
            }
            if (dropped > 0) append("\n(").append(dropped).append(" routine lines left out; the full report is on the same page)")
        }
        var dropped = 0
        var out = render(kept, 0)
        // Too long: routine lines go first, then plain ones, then timings (oldest first each time).
        while (out.length > limit && kept.size > 1) {
            val victim = kept.filter { it.priority > 0 }.maxWithOrNull(compareBy<Line>({ it.priority }, { -it.index }))
                ?: kept.first()
            kept.remove(victim)
            dropped++
            out = render(kept, dropped)
        }
        return if (out.length > limit) out.take(limit - 3) + "..." else out
    }
}

/** Guide Size, with the old "Slimmer Rows" switch standing in until a size is picked. */
val LiveTvSettings.effectiveGuideSize: String
    get() = guideSize.ifBlank { if (compactRows) "COMPACT" else "STANDARD" }

/** Match Frame Rate is on (either way). */
val LiveTvSettings.matchFrameRate: Boolean get() = frameRateMode != "OFF"
