package com.nuvio.tv.livetv.home

import com.nuvio.tv.livetv.inAppLanguage
import android.content.Context
import android.graphics.Bitmap
import androidx.annotation.StringRes
import android.graphics.Canvas
import androidx.compose.ui.graphics.toArgb
import android.net.Uri
import androidx.navigation.NavController
import androidx.tvprovider.media.tv.PreviewChannel
import androidx.tvprovider.media.tv.PreviewChannelHelper
import androidx.tvprovider.media.tv.PreviewProgram
import androidx.tvprovider.media.tv.TvContractCompat
import com.nuvio.tv.R
import com.nuvio.tv.livetv.model.ChannelPlacement
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.LiveTvLoadReport
import com.nuvio.tv.livetv.parental.ParentalControls
import com.nuvio.tv.livetv.mui.CardStyle
import com.nuvio.tv.livetv.mui.companion
import com.nuvio.tv.livetv.mui.faceFacts
import com.nuvio.tv.livetv.mui.officialLeagueColor
import com.nuvio.tv.livetv.mui.teamPaint
import com.nuvio.tv.livetv.sports.League
import com.nuvio.tv.livetv.sports.Sport
import com.nuvio.tv.livetv.sports.GameState
import com.nuvio.tv.livetv.sports.SportsCatalog
import com.nuvio.tv.livetv.sports.SportsFeeds
import com.nuvio.tv.livetv.sports.SportsEntryPoint
import com.nuvio.tv.livetv.sports.SportsLaunch
import com.nuvio.tv.livetv.sports.openLiveTvFullscreen
import com.nuvio.tv.livetv.startup.LiveTvStartupEntryPoint
import com.nuvio.tv.ui.navigation.Screen
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import com.nuvio.tv.livetv.model.EpgProgram
import com.nuvio.tv.livetv.sports.SportsEvent

/**
 * Rows on the launcher's home screen (Google TV, Projectivy, Monet…): Live now in Sports,
 * Favorites and Recently watched channels. Each is switched on in Settings → Live TV; pressing
 * an item opens that channel (or game) in Live TV.
 */
object LiveTvLauncherRows {
    const val ROW_SPORTS = "sports"
    const val ROW_FAVORITES = "favorites"
    const val ROW_RECENT = "recent"

    private const val PREFS = "live_tv_launcher_rows"
    private const val MAX_ITEMS = 24
    private const val ACTION_REFRESH = "com.nuvio.tv.livetv.LAUNCHER_ROWS"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()

    fun parse(raw: String): Set<String> = raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    fun join(set: Set<String>): String = set.sorted().joinToString(",")

    @StringRes
    private fun title(row: String): Int = when (row) {
        ROW_SPORTS -> R.string.home_rows_sports_live_title
        ROW_FAVORITES -> R.string.home_rows_favorites_title
        else -> R.string.home_rows_recent_title
    }

    /** Brings the rows up to date, in the background. Safe to call often. */
    fun refresh(context: Context, afterMs: Long = 0L) {
        val app = context.applicationContext
        scope.launch {
            if (afterMs > 0) kotlinx.coroutines.delay(afterMs)
            refreshNow(app)
        }
    }

    /** Brings the rows up to date now (one at a time), and sets when to do it next. */
    suspend fun refreshNow(context: Context) {
        lock.withLock {
            runCatching { doRefresh(context.applicationContext) }
                .onFailure { LiveTvLoadReport.add("Launcher rows: failed: ${it.javaClass.simpleName} ${it.message}") }
        }
    }

    private const val CARD_COLOR = "card_color"

    /** The theme's card colour, kept for updates while the app isn't open. */
    internal fun keepCardColor(context: Context, color: Int) {
        val store = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (store.getInt(CARD_COLOR, 0) != color) store.edit().putInt(CARD_COLOR, color).apply()
    }

    /** The theme's card colour as it was last on screen, for cards drawn in the background. */
    internal fun keptCardColor(context: Context): Int = cardColor(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE))

    private fun cardColor(store: android.content.SharedPreferences): Int = store.getInt(CARD_COLOR, 0).takeIf { it != 0 } ?: 0xFF242424.toInt()

    @Volatile private var noTvProviderReported = false

    /** A channel as a row shows it, kept so the rows can be updated without loading every channel. */
    private class Src(val key: String, val name: String, val logo: String?, val groupId: String?, val group: String?)

    /**
     * Whether a channel may be shown on the home screen. Anyone can see the rows, so a locked
     * group stays off them even after its PIN has been entered in the app. A channel kept without
     * its group (by an earlier version) waits for the channel list while a PIN is set.
     */
    internal fun allowedOnHomeScreen(
        name: String,
        groupId: String?,
        group: String?,
        settings: com.nuvio.tv.livetv.model.LiveTvSettings,
        lockedGroups: Set<String>
    ): Boolean {
        if (!ParentalControls.enabled(settings)) return true
        if (groupId == null || group == null) return false
        return !ParentalControls.needsPin(groupId, group, settings, lockedGroups) &&
            !(settings.lockAdultContent && ParentalControls.isAdult(name))
    }

    /**
     * A favorite can be saved for a copy of a channel in another group: the card is the channel
     * itself. A copy that is hidden, or sits in a hidden or locked group, stays off the rows.
     */
    internal fun savedKeys(keys: List<String>, shown: (String) -> Boolean): List<String> =
        keys.filter { !ChannelPlacement.isPlacement(it) || shown(it) }.map(ChannelPlacement::baseKeyOf).distinct()

    internal fun shownSpot(
        key: String,
        settings: com.nuvio.tv.livetv.model.LiveTvSettings,
        lockedGroups: Set<String>,
        hiddenChannels: Set<String>,
        hiddenGroups: Set<String>,
        groupName: (String) -> String?
    ): Boolean {
        val group = ChannelPlacement.groupOf(key) ?: return key !in hiddenChannels
        return key !in hiddenChannels && group !in hiddenGroups &&
            !ParentalControls.needsPin(group, groupName(group).orEmpty(), settings, lockedGroups)
    }

    private class Item(
        val title: String,
        val text: String?,
        val spec: CardSpec,
        val link: String,
        val id: String,
        val startMs: Long? = null,
        val stopMs: Long? = null
    )

    private suspend fun doRefresh(context: Context) {
        // Phones and tablets (and some boxes) have no home-screen channel service: nothing to do
        // there, said once instead of an error per row every time.
        val hasTvProvider = runCatching {
            context.packageManager.resolveContentProvider("android.media.tv", 0) != null
        }.getOrDefault(false)
        if (!hasTvProvider) {
            if (!noTvProviderReported) {
                noTvProviderReported = true
                LiveTvLoadReport.add("Launcher rows: this device has no home-screen channels (not Android TV / Google TV); skipped")
            }
            return
        }
        val entry = EntryPointAccessors.fromApplication(context, LiveTvStartupEntryPoint::class.java)
        val prefs = entry.liveTvPreferences()
        // An update with the app closed starts a new process, where the profile in use reads as
        // the first one until it has been looked up: favourites, hidden channels and locks are per profile.
        prefs.activeProfileReady.first { it }
        val settings = prefs.settings.first()
        val shape = CardShape.of(settings.launcherCardShape)
        // The three rows are always on offer: the launcher's own settings decide which to show.
        val wanted = listOf(ROW_SPORTS, ROW_FAVORITES, ROW_RECENT)
        val store = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val helper = PreviewChannelHelper(context)
        LauncherImages.tidy(context)

        // The channels: the app's own list when it's loaded (with your renames), otherwise the
        // copy kept from last time (an update while the app isn't open).
        val channels = entry.channelStore().displayChannels.value
        val user = prefs.userState.first()
        fun allowed(ch: LiveChannel) = allowedOnHomeScreen(ch.name, ch.groupId, ch.group, settings, user.lockedGroups)
        fun visible(ch: LiveChannel) = ch.key !in user.hiddenChannels && ch.groupId !in user.hiddenGroups && !user.hidesPlaylistOf(ch) && allowed(ch)
        val kept = readKept(store)
        fun spot(key: String) = shownSpot(
            key, settings, user.lockedGroups, user.hiddenChannels, user.hiddenGroups,
            groupName = { id -> user.customGroups.firstOrNull { it.id == id }?.name ?: channels.firstOrNull { it.groupId == id }?.group }
        )
        val sources: Map<String, Src> = if (channels.isNotEmpty()) {
            val byKey = channels.associateBy { it.key }
            savedKeys(user.favorites + user.recent, ::spot).mapNotNull { byKey[it] }.filter(::visible)
                .associate { it.key to Src(it.key, it.name, it.logo, it.groupId, it.group) }
                .also { writeKept(store, it.values) }
        } else kept.filterValues { allowedOnHomeScreen(it.name, it.groupId, it.group, settings, user.lockedGroups) }
        if (sources.isEmpty() && channels.isEmpty() && kept.isEmpty()) {
            // Nothing known yet (first start): make sure the rows exist, but leave them alone.
            LiveTvLoadReport.add("Launcher rows: no channels loaded yet, rows made without refreshing")
            for (row in wanted) publish(context, helper, store, row, emptyList(), shape, onlyMake = true)
            return
        }

        // What's on: straight from the stored guide, for just these channels.
        val now = System.currentTimeMillis()
        val shift = settings.epgOffsetMinutes * 60_000L
        val listings: Map<String, List<EpgProgram>> = runCatching {
            entry.epgDatabase().range(now - shift, now - shift + 1, channels = sources.keys)
        }.getOrDefault(emptyMap())
        fun nowOn(key: String): EpgProgram? = listings[key]
            ?.firstOrNull { it.isLive(now - shift) }
            ?.let { p -> if (shift == 0L) p else p.copy(startMs = p.startMs + shift, stopMs = p.stopMs + shift) }
        val recording = runCatching { entry.liveTvRecorder().recordings.value.filter { it.isRecording }.mapTo(HashSet()) { ChannelPlacement.baseKeyOf(it.channelKey) } }
            .getOrDefault(emptySet<String>())
        val timeFmt = java.text.SimpleDateFormat(if (settings.use24HourClock) "HH:mm" else "h:mm a", java.util.Locale.getDefault())

        // Sports (when its scores are loaded): live games, and which channels show them.
        val sportsEntry = EntryPointAccessors.fromApplication(context, SportsEntryPoint::class.java)
        val sports = sportsEntry.sportsRepository()
        val known = sports.known.value
        val matches = sports.matches.value.mapValues { entry -> entry.value.filter { allowed(it.channel) } }
        val liveGames = known.filter { it.state == GameState.LIVE && matches[it.id]?.isNotEmpty() == true }
        val gameOnChannel = HashMap<String, SportsEvent>()
        liveGames.forEach { ev -> matches[ev.id].orEmpty().filter { it.sure }.forEach { m -> gameOnChannel.putIfAbsent(m.channel.key, ev) } }

        // The design and the theme's card colour the Sports page uses.
        val sportsSettings = com.nuvio.tv.livetv.sports.SportsSettings.fromJson(prefs.sportsSettingsJson.first())
        val look = GameLook(CardStyle.of(sportsSettings.cardDesign), cardColor(store), 0.12f)
        suspend fun team(side: com.nuvio.tv.livetv.sports.Side, color: androidx.compose.ui.graphics.Color) = CardSpec.Team(
            name = side.team.name.ifBlank { side.team.fullName }, abbr = side.team.abbr, color = color.toArgb(), logo = side.team.logo
        )
        // No score, clock or lap: launchers refresh too rarely for those to stay right. Only what
        // stays true for the whole game: the league and when it started.
        fun started(ev: SportsEvent): String? =
            if (ev.hasTime && ev.startMs <= now) context.inAppLanguage().getString(R.string.home_rows_started_at, timeFmt.format(java.util.Date(ev.startMs))) else null
        fun statusLine(ev: SportsEvent, league: League?): String? = listOfNotNull(
            league?.short?.takeIf { it.isNotBlank() } ?: league?.name,
            // A tall card has no room for it.
            started(ev).takeIf { shape != CardShape.TALL }
        ).joinToString("  ·  ").ifBlank { null }
        suspend fun gameSpec(ev: SportsEvent, channelName: String?): CardSpec {
            val league = SportsCatalog.league(ev.leagueId)
            val sport = league?.sport ?: Sport.OTHER
            val sides = ev.ordered(sport)
            val official = officialLeagueColor(league)
            // Who leads or won a fight changes too, so scores count as hidden here.
            val event = faceFacts(context, ev, league, sides, hideScores = true).event
            if (event != null) return CardSpec.Event(
                channelName, sport, official.toArgb(), event.league, event.leagueShort, event.title,
                // A race's lap doesn't stay right: only what holds all day.
                event.detail, emptyList(), event.first, statusLine(ev, league), listOf(Tags.live(context)), look
            )
            val tennis = sport == Sport.TENNIS
            return CardSpec.Game(
                channelName, team(sides[0], if (tennis) official else teamPaint(sides[0].team)),
                team(sides[1], if (tennis) companion(official) else teamPaint(sides[1].team)),
                statusLine(ev, league), listOf(Tags.live(context)), look
            )
        }

        suspend fun channelItem(src: Src): Item {
            val link = "nuvio://livetv/channel/" + Uri.encode(src.key)
            val rec = src.key in recording
            // A game the Sports hub knows is on here: the matchup card.
            gameOnChannel[src.key]?.let { ev ->
                return Item(ev.title, src.name, gameSpec(ev, src.name), link, "c:" + src.key)
            }
            val p = nowOn(src.key)
            val text = p?.let { LauncherText.forShow(it, src.name) }
            if (p == null || text == null) {
                val tags = if (rec) listOf(Tags.REC) else emptyList()
                return Item(src.name, null, CardSpec.Channel(src.logo, src.name, tags), link, "c:" + src.key)
            }
            val tags = buildList {
                add(Tags.live(context))
                if (text.isNew) add(Tags.new(context))
                if (rec) add(Tags.REC)
            }
            // "Until 10:05 PM": right for the whole show (unlike "minutes left").
            val time = context.inAppLanguage().getString(R.string.home_rows_until, timeFmt.format(java.util.Date(p.stopMs)))
            return Item(
                title = text.title,
                text = listOf(src.name, time).joinToString("  ·  "),
                spec = CardSpec.Show(src.logo, src.name, text.title, text.detail, time, tags),
                link = link,
                id = "c:" + src.key,
                startMs = p.startMs,
                stopMs = p.stopMs
            )
        }

        var nextChange = Long.MAX_VALUE
        var sportsLive = false
        for (row in wanted) {
            val items: List<Item>? = when (row) {
                ROW_FAVORITES -> savedKeys(user.favorites, ::spot).mapNotNull { sources[it] }.take(MAX_ITEMS).map { channelItem(it) }
                ROW_RECENT -> savedKeys(user.recent, ::spot).mapNotNull { sources[it] }.take(MAX_ITEMS).map { channelItem(it) }
                ROW_SPORTS -> when {
                    known.isNotEmpty() -> {
                        store.edit().putLong("sports_at", now).apply()
                        liveGames.take(MAX_ITEMS).map { ev ->
                            val best = matches[ev.id]?.firstOrNull()?.channel
                            Item(ev.title, listOfNotNull(best?.name, SportsCatalog.league(ev.leagueId)?.name).joinToString("  ·  ").ifBlank { null },
                                gameSpec(ev, best?.name), "nuvio://livetv/game/" + Uri.encode(ev.id), "g:" + ev.id)
                        }
                    }
                    // Scores not loaded (an update while the app isn't open): leave the row as it
                    // is, unless it's hours old, when its games will have finished.
                    now - store.getLong("sports_at", 0L) > 3 * 3600_000L -> emptyList()
                    else -> null
                }
                else -> emptyList()
            }
            if (items == null) continue
            if (row == ROW_SPORTS && items.isNotEmpty()) sportsLive = true
            items.forEach { it.stopMs?.let { s -> if (s > now) nextChange = minOf(nextChange, s) } }
            if (row != ROW_SPORTS && items.any { it.spec is CardSpec.Game }) sportsLive = true
            publish(context, helper, store, row, items, shape)
        }

        // Next update: when a show in the rows changes (or in an hour), every few minutes while
        // games are on (games starting and finishing), never more than every two minutes.
        var next = minOf(now + 60 * 60_000L, if (nextChange == Long.MAX_VALUE) Long.MAX_VALUE else nextChange + 20_000L)
        if (sportsLive) next = minOf(next, now + 5 * 60_000L)
        schedule(context, next.coerceAtLeast(now + 2 * 60_000L))
    }

    private fun isAdult(ch: LiveChannel): Boolean =
        ParentalControls.isAdult(ch.group) || ParentalControls.isAdult(ch.name)

    /** Wakes the app for the next update. Not the TV from standby: it runs once the TV is on. */
    private fun schedule(context: Context, at: Long) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? android.app.AlarmManager ?: return
        val pi = android.app.PendingIntent.getBroadcast(
            context, 7301,
            android.content.Intent(context, LauncherRowsReceiver::class.java).setAction(ACTION_REFRESH),
            android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
        )
        runCatching { am.set(android.app.AlarmManager.RTC, at, pi) }
    }

    private fun readKept(store: android.content.SharedPreferences): Map<String, Src> = runCatching {
        val arr = org.json.JSONArray(store.getString("kept", "[]"))
        (0 until arr.length()).map { arr.getJSONObject(it) }
            .map { o ->
                Src(o.getString("k"), o.optString("n"), o.optString("l").ifBlank { null },
                    if (o.has("g")) o.optString("g") else null, if (o.has("gn")) o.optString("gn") else null)
            }
            .associateBy { it.key }
    }.getOrDefault(emptyMap())

    private fun writeKept(store: android.content.SharedPreferences, list: Collection<Src>) {
        val arr = org.json.JSONArray()
        list.forEach {
            arr.put(org.json.JSONObject().put("k", it.key).put("n", it.name).put("l", it.logo ?: "")
                .put("g", it.groupId).put("gn", it.group))
        }
        val raw = arr.toString()
        if (store.getString("kept", null) != raw) store.edit().putString("kept", raw).apply()
    }

    private fun publish(
        context: Context,
        helper: PreviewChannelHelper,
        store: android.content.SharedPreferences,
        row: String,
        items: List<Item>,
        shape: CardShape,
        onlyMake: Boolean = false
    ) {
        // This row's channel, found by its name (never trust a saved number alone: asking the
        // system by number failed and made a new copy of the row every time). Extra copies go.
        val named = channelIdsNamed(context, context.getString(title(row))).sorted()
        var channelId = store.getLong("channel_$row", -1L).takeIf { it in named } ?: named.firstOrNull() ?: -1L
        named.filter { it != channelId }.forEach { runCatching { helper.deletePreviewChannel(it) } }
        if (channelId >= 0) store.edit().putLong("channel_$row", channelId).apply()
        if (named.size > 1) LiveTvLoadReport.add("Launcher rows: removed ${named.size - 1} extra copies of the $row row")
        if (channelId < 0) {
            val channel = PreviewChannel.Builder()
                .setDisplayName(context.getString(title(row)))
                .setAppLinkIntentUri(Uri.parse("nuvio://livetv"))
                .setLogo(appLogo(context))
                .build()
            channelId = runCatching { helper.publishChannel(channel) }
                .onFailure { LiveTvLoadReport.add("Launcher rows: couldn't make the $row row: ${it.javaClass.simpleName} ${it.message}") }
                .getOrDefault(-1L)
            if (channelId < 0) return
            LiveTvLoadReport.add("Launcher rows: made the $row row (id $channelId)")
            store.edit().putLong("channel_$row", channelId).apply()
            // Some launchers show a new row at once; others ask for it in their own row settings.
            runCatching { TvContractCompat.requestChannelBrowsable(context, channelId) }
        }
        if (onlyMake) return

        val built = items.mapIndexedNotNull { index, item ->
            val image = LauncherImages.cardUri(context, item.spec, shape) ?: return@mapIndexedNotNull null
            val b = PreviewProgram.Builder()
                .setChannelId(channelId)
                .setType(TvContractCompat.PreviewPrograms.TYPE_CLIP)
                .setTitle(item.title)
                .setPosterArtUri(image)
                .setPosterArtAspectRatio(shape.aspect)
                .setIntentUri(Uri.parse(item.link))
                .setInternalProviderId(item.id)
                .setLive(true)
                .setWeight(items.size - index)
            item.text?.let { b.setDescription(it) }
            item.startMs?.let { b.setStartTimeUtcMillis(it) }
            item.stopMs?.let { b.setEndTimeUtcMillis(it) }
            Triple(item.id, image.toString(), b.build())
        }
        // Nothing changed since last time: leave the row exactly as it is.
        val signature = built.joinToString("|") { it.first + "=" + it.second } + "|" + items.joinToString("|") { it.title + "/" + (it.text ?: "") }
        val sigKey = "sig_$row"
        if (store.getString(sigKey, null) == signature + "@" + channelId) return

        // Update cards in place (the row doesn't jump or lose its place), add new ones, remove the rest.
        val existing = HashMap<String, Long>()
        runCatching {
            context.contentResolver.query(
                TvContractCompat.buildPreviewProgramsUriForChannel(channelId),
                arrayOf(TvContractCompat.PreviewPrograms._ID, TvContractCompat.PreviewPrograms.COLUMN_INTERNAL_PROVIDER_ID),
                null, null, null
            )?.use { c -> while (c.moveToNext()) c.getString(1)?.let { existing[it] = c.getLong(0) } }
        }
        var added = 0
        var updated = 0
        var firstError: String? = null
        val keep = HashSet<Long>()
        for ((id, _, program) in built) {
            runCatching {
                val old = existing[id]
                if (old != null) {
                    helper.updatePreviewProgram(old, program)
                    keep += old
                    updated++
                } else {
                    keep += helper.publishPreviewProgram(program)
                    added++
                }
            }.onFailure { if (firstError == null) firstError = "${it.javaClass.simpleName} ${it.message}" }
        }
        existing.values.filter { it !in keep }.forEach { runCatching { helper.deletePreviewProgram(it) } }
        store.edit().putString(sigKey, signature + "@" + channelId).apply()
        LiveTvLoadReport.add("Launcher rows: $row: ${built.size} cards ($added new, $updated updated)" + (firstError?.let { " (first problem: $it)" } ?: ""))
    }

    /** Ids of this app's launcher channels with this name. */
    private fun channelIdsNamed(context: Context, name: String): List<Long> = runCatching {
        val out = ArrayList<Long>()
        context.contentResolver.query(
            TvContractCompat.Channels.CONTENT_URI,
            arrayOf(TvContractCompat.Channels._ID, TvContractCompat.Channels.COLUMN_DISPLAY_NAME),
            null, null, null
        )?.use { c ->
            while (c.moveToNext()) if (c.getString(1) == name) out += c.getLong(0)
        }
        out
    }.getOrDefault(emptyList())

    private fun appLogo(context: Context): Bitmap {
        val d = context.packageManager.getApplicationIcon(context.packageName)
        val bmp = Bitmap.createBitmap(160, 160, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        d.setBounds(0, 0, 160, 160)
        d.draw(c)
        return bmp
    }

    /**
     * Opens what a launcher item points at: nuvio://livetv (the guide), nuvio://livetv/channel/<key>
     * (plays that channel full screen) or nuvio://livetv/game/<event id> (the best channel for
     * that game, or its page in Sports if no channel is known yet).
     */
    suspend fun open(context: Context, navController: NavController, url: String) {
        val app = context.applicationContext
        val uri = Uri.parse(url)
        val kind = uri.pathSegments.getOrNull(0)
        val arg = uri.pathSegments.getOrNull(1)
        val entry = EntryPointAccessors.fromApplication(app, LiveTvStartupEntryPoint::class.java)
        val sportsEntry = EntryPointAccessors.fromApplication(app, SportsEntryPoint::class.java)
        if (kind == null || arg == null) {
            navController.navigate(Screen.LiveTv.route) { launchSingleTop = true }
            return
        }
        val repo = entry.liveTvRepository()
        repo.ensureLoaded(updateCheckDelayMs = 20_000)
        // Cold start from the launcher: give the channel list a moment to load. With no live
        // playlist (only sports add-ons, say) none are coming, so there's nothing to wait for.
        val hasLiveChannels = entry.liveTvPreferences().currentPlaylists().any { it.liveEnabled }
        if (hasLiveChannels) withTimeoutOrNull(15_000) { repo.channels.first { it.isNotEmpty() } }
        // A locked group's channel asks for its PIN in the guide, not from a home-screen card.
        val liveSettings = entry.liveTvPreferences().currentSettings()
        val lockedGroups = entry.liveTvPreferences().userState.first().lockedGroups
        fun locked(ch: LiveChannel) = ParentalControls.isLocked(ch.groupId, ch.group, liveSettings, lockedGroups)
        when (kind) {
            "channel" -> {
                val ch = repo.channels.value.firstOrNull { it.key == arg }?.takeIf { channel ->
                    entry.liveTvPreferences().currentPlaylists().any { it.id == channel.sourceId && it.liveEnabled && !it.sportsOnly }
                }
                if (ch == null || locked(ch)) {
                    navController.navigate(Screen.LiveTv.route) { launchSingleTop = true }
                } else {
                    sportsEntry.sportsPlayback().play(ch)
                    runCatching { entry.liveTvPreferences().recordWatched(ch.key, addToRecent = !isAdult(ch)) }
                    openLiveTvFullscreen(navController)
                }
            }
            "game" -> {
                val sports = sportsEntry.sportsRepository()
                sports.start()
                val m = if (!hasLiveChannels) null
                    else withTimeoutOrNull(15_000) { sports.matches.first { it[arg]?.isNotEmpty() == true } }?.get(arg)?.firstOrNull { !locked(it.channel) }
                if (m != null) {
                    sportsEntry.sportsPlayback().play(m.channel)
                    runCatching { entry.liveTvPreferences().recordWatched(m.channel.key, addToRecent = !isAdult(m.channel)) }
                    openLiveTvFullscreen(navController)
                } else {
                    SportsLaunch.openEvent(arg)
                    navController.navigate(Screen.Sports.route) { launchSingleTop = true }
                }
            }
            else -> navController.navigate(Screen.LiveTv.route) { launchSingleTop = true }
        }
    }
}

/** Wakes the app to bring the launcher rows up to date (a new show, a new score). */
class LauncherRowsReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(context: Context, intent: android.content.Intent) {
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                withTimeoutOrNull(25_000) { LiveTvLauncherRows.refreshNow(context.applicationContext) }
            } finally {
                pending.finish()
            }
        }
    }
}
