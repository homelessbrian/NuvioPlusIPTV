package com.nuvio.tv.livetv.data

import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.ui.ChannelKeyLookup
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The channel list with your renames, numbers, group names and channel name editor applied.
 * One shared copy for the whole app: before, every screen built its own, so each change was
 * worked out two or three times over.
 */
@Singleton
class LiveTvChannelStore @Inject constructor(
    private val repository: LiveTvRepository,
    private val prefs: LiveTvPreferences,
    @dagger.hilt.android.qualifiers.ApplicationContext private val context: android.content.Context
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    // Set up before [displayChannels]: that list starts being worked out on another thread as
    // soon as it is created, and used these while they were still unset (the app closed on
    // opening, now and then: "Null reference used for synchronization").
    private class Cleaned(val channels: List<LiveChannel>, val raw: String, val names: Map<String, String>)
    @Volatile private var cleaned: Cleaned? = null
    // Channel name editor results by original name, for the current list of terms.
    private val memoLock = Any()
    @Volatile private var memoFor: String? = null
    private var memo: MutableMap<String, String> = java.util.concurrent.ConcurrentHashMap()
    private val memoFile by lazy { java.io.File(java.io.File(context.filesDir, "livetv"), "name_editor_cache.txt") }
    private var saveJob: kotlinx.coroutines.Job? = null

    /** Full list with renames and logos. Sports applies its own profile and parental checks. */
    val allDisplayChannels: StateFlow<List<LiveChannel>> = combine(
        repository.channels,
        prefs.userState.displayChannelUserChanges(),
        prefs.settings.displayChannelSettingsChanges(),
        repository.epgLogos,
        // Only the playlists that prefer the guide's logos (not every saved playlist change).
        prefs.playlists.map { list -> list.filter { it.logoSource == "epg" }.mapTo(HashSet()) { it.id } as Set<String> }
            .distinctUntilChanged()
    ) { channels, user, s, epgLogos, preferEpg ->
        withPickedLogos(withLogos(named(channels, user, s), epgLogos, preferEpg), user.channelLogos)
    }.flowOn(BackgroundWork.channelIndexing).stateIn(scope, SharingStarted.Eagerly, emptyList())

    val displayChannels = allDisplayChannels.forLiveTv(prefs.playlists)
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    private val channelKeys = ChannelKeyLookup<LiveChannel> { it.key }

    init {
        scope.launch {
            PlaybackMemory.compact.collect { compact ->
                if (compact) synchronized(memoLock) {
                    cleaned = null
                    memoFor = null
                    memo = java.util.concurrent.ConcurrentHashMap()
                }
            }
        }
        scope.launch { displayChannels.collectLatest { channelKeys.update(it, BackgroundWork.channelIndexing) } }
    }

    internal fun displayedChannel(key: String, last: Boolean = false): LiveChannel? =
        displayedChannel(key, displayChannels.value, last)

    internal fun displayedChannel(key: String, channels: List<LiveChannel>, last: Boolean = false): LiveChannel? =
        channelKeys.find(channels, key, last)

    /**
     * Each playlist's logo choice: "Prefer logos from playlist" keeps the playlist's own (the
     * guide's when it has none); "Prefer logos from EPG" uses the guide's (the playlist's when
     * the guide has none).
     */
    private fun withLogos(
        channels: List<LiveChannel>,
        epgLogos: Map<String, String>,
        preferEpg: Set<String>
    ): List<LiveChannel> {
        if (epgLogos.isEmpty()) return channels
        return channels.map { c ->
            val fromGuide = epgLogos[c.key]
            val own = c.logo?.takeIf { it.isNotBlank() }
            val logo = if (c.sourceId in preferEpg) fromGuide ?: c.logo else own ?: fromGuide
            // The one not chosen stands behind it, for when the chosen one can't be loaded.
            val backup = (if (logo == fromGuide) own else fromGuide)?.takeIf { it != logo }
            if (logo == c.logo && backup == c.logoBackup) c else c.copy(logo = logo, logoBackup = backup)
        }
    }

    private fun named(
        channels: List<LiveChannel>,
        user: com.nuvio.tv.livetv.model.LiveUserState,
        s: com.nuvio.tv.livetv.model.LiveTvSettings
    ): List<LiveChannel> = run {
        // Channel name editor: prefixes/suffixes removed from names you haven't renamed yourself.
        val terms = com.nuvio.tv.livetv.model.ChannelNameEditor.terms(s.nameRemovals)
        val cleaned = cleanedNames(channels, s.nameRemovals, terms)
        val auto = s.cleanChannelNames
        if (user.channelNames.isEmpty() && user.channelNumbers.isEmpty() && user.groupNames.isEmpty() && terms.isEmpty() && !auto) channels
        else {
            // Renames and numbers are saved against the channel's key (playlist + tvg-id + name).
            // Providers often change channel names (event titles, "HD"/"ᴴᴰ" tags, status
            // markers), which changes the key. So also match by playlist + tvg-id when the
            // channel has one, which stays the same when the name changes.
            // Only saved entries whose exact channel no longer exists are carried over, so two
            // channels sharing a tvg-id (ESPN and ESPN HD) never pick up each other's rename.
            val currentKeys = if (user.channelNames.isEmpty() && user.channelNumbers.isEmpty()) emptySet()
                else channels.mapTo(HashSet()) { it.key }
            // A copy's own rename/number (saved under its spot tag) must never leak onto the
            // original through this carry-over: copies get theirs when their group is built.
            val namesById = stableIndex(user.channelNames.filterKeys {
                it !in currentKeys && !com.nuvio.tv.livetv.model.ChannelPlacement.isPlacement(it)
            })
            val numbersById = stableIndex(user.channelNumbers.filterKeys {
                it !in currentKeys && !com.nuvio.tv.livetv.model.ChannelPlacement.isPlacement(it)
            })
            // Group names get the same cleaning when that's switched on. Worked out once per
            // distinct group name; a group you renamed yourself keeps your name.
            val cleanedGroups: Map<String, String> =
                if (s.cleanGroupNames && terms.isNotEmpty()) {
                    channels.mapTo(HashSet()) { it.group }.associateWith {
                        com.nuvio.tv.livetv.model.ChannelNameEditor.clean(it, terms)
                    }
                } else emptyMap()
            channels.map { c ->
                val id = if (namesById.isEmpty() && numbersById.isEmpty()) null else stableId(c.key)
                val name = user.channelNames[c.key] ?: id?.let { namesById[it] }
                    ?: cleaned[c.key]?.let { if (auto) com.nuvio.tv.livetv.model.ChannelNameEditor.autoClean(it) else it }
                    ?: (if (auto) com.nuvio.tv.livetv.model.ChannelNameEditor.autoClean(c.name) else c.name)
                val number = user.channelNumbers[c.key] ?: id?.let { numbersById[it] } ?: c.number
                val group = user.groupNames[c.groupId] ?: cleanedGroups[c.group] ?: c.group
                // Only channels that actually change are copied: the rest stay the same objects as
                // the playlist's list, so the app doesn't hold every channel twice.
                if (name == c.name && number == c.number && group == c.group) c
                else c.copy(name = name, number = number, group = group)
            }
        }
    }

    // Channel name editor results, kept until the channel list or the terms change. Cleaning
    // tens of thousands of names took long enough that renames seemed to take 20-30 seconds.

    private fun cleanedNames(channels: List<LiveChannel>, raw: String, terms: List<String>): Map<String, String> {
        if (terms.isEmpty()) return emptyMap()
        cleaned?.let { if (it.channels === channels && it.raw == raw) return it.names }
        // Each name is only worked out once: the results are kept by name (in memory and on
        // disk), so starting the app or a playlist update only cleans names it hasn't seen.
        // Prefixes the playlist puts on with only a space ("USA ESPN"): worked out per playlist.
        val spaced = channels.groupBy { it.key.substringBefore('|') }.mapValues { (_, list) ->
            com.nuvio.tv.livetv.model.ChannelNameEditor.spacePrefixes(list.map { it.name }, terms)
        }
        val memoPrefixes = spaced.mapValues { (_, terms) ->
            if (terms.isEmpty()) "" else terms.sorted().joinToString(",") + "\u0001"
        }
        val memoKey = raw + "|spaced:" + spaced.values.flatten().toSortedSet().joinToString(",")
        val memo = nameMemo(memoKey)
        var added = false
        val out = HashMap<String, String>(channels.size)
        channels.forEach { c ->
            val playlist = c.key.substringBefore('|')
            val sp = spaced.getValue(playlist)
            val prefix = memoPrefixes.getValue(playlist)
            val memoName = if (prefix.isEmpty()) c.name else prefix + c.name
            val n = memo[memoName] ?: com.nuvio.tv.livetv.model.ChannelNameEditor.clean(c.name, terms, sp).also {
                memo[memoName] = it
                added = true
            }
            if (n != c.name) out[c.key] = n
        }
        synchronized(memoLock) {
            if (!PlaybackMemory.compact.value) {
                cleaned = Cleaned(channels, raw, out)
                if (added) saveMemo(memoKey, channels)
            } else if (this.memo === memo) {
                memoFor = null
                this.memo = java.util.concurrent.ConcurrentHashMap()
            }
        }
        return out
    }


    // The cleaning rules are part of the header, so saved results from older rules are dropped.
    private fun memoHeader(raw: String) = "v3|" + raw.replace('\n', ' ')

    private fun nameMemo(raw: String): MutableMap<String, String> = synchronized(memoLock) {
        if (memoFor == raw) return memo
        val fresh = java.util.concurrent.ConcurrentHashMap<String, String>()
        // Saved results only count when they were made with exactly these terms.
        runCatching {
            if (memoFile.exists()) memoFile.bufferedReader().use { r ->
                if (r.readLine() == memoHeader(raw)) {
                    while (true) {
                        val line = r.readLine() ?: break
                        val tab = line.indexOf('\t')
                        if (tab > 0) fresh[line.substring(0, tab)] = line.substring(tab + 1)
                    }
                }
            }
        }
        if (!PlaybackMemory.compact.value) {
            memo = fresh
            memoFor = raw
        }
        fresh
    }

    /** Saves the results a few seconds later, keeping only names still in the channel list. */
    private fun saveMemo(raw: String, channels: List<LiveChannel>) {
        saveJob?.cancel()
        saveJob = scope.launch(Dispatchers.IO) {
            kotlinx.coroutines.delay(3_000)
            val current = synchronized(memoLock) { if (memoFor == raw) memo else return@launch }
            val names = channels.mapTo(HashSet()) { it.name }
            runCatching {
                memoFile.parentFile?.mkdirs()
                val tmp = java.io.File(memoFile.parentFile, memoFile.name + ".tmp")
                tmp.bufferedWriter().use { w ->
                    w.write(memoHeader(raw)); w.newLine()
                    for ((name, cleaned) in current) {
                        if (name.substringAfter('\u0001') !in names || '\n' in name || '\t' in name || '\n' in cleaned) continue
                        w.write(name); w.write("\t"); w.write(cleaned); w.newLine()
                    }
                }
                if (!tmp.renameTo(memoFile)) { memoFile.delete(); tmp.renameTo(memoFile) }
            }
        }
    }

    /** "playlist|tvg-id" from a channel key, or null when the channel has no tvg-id. */
    private fun stableId(key: String): String? {
        val parts = key.split('|', limit = 3)
        if (parts.size < 3 || parts[1].isBlank()) return null
        return parts[0] + "|" + parts[1]
    }

    /**
     * Logos picked with "Change Logo", over everything else. Like renames, kept by the channel's
     * key and also by playlist + tvg-id, so a provider renaming "ESPN HD" to "ESPN FHD" keeps it.
     */
    private fun withPickedLogos(channels: List<LiveChannel>, picked: Map<String, String>): List<LiveChannel> {
        if (picked.isEmpty()) return channels
        val current = channels.mapTo(HashSet()) { it.key }
        // As with renames: a logo picked for one copy spot stays on that spot.
        val byId = stableIndex(picked.filterKeys {
            it !in current && !com.nuvio.tv.livetv.model.ChannelPlacement.isPlacement(it)
        })
        return channels.map { c ->
            val logo = picked[c.key] ?: stableId(c.key)?.let { byId[it] }
            if (logo == null || logo == c.logo) c
            else c.copy(logo = logo, logoBackup = c.logo?.takeIf { it.isNotBlank() } ?: c.logoBackup)
        }
    }

    private fun <T> stableIndex(byKey: Map<String, T>): Map<String, T> {
        val out = HashMap<String, T>()
        byKey.forEach { (k, v) -> stableId(k)?.let { out.putIfAbsent(it, v) } }
        return out
    }
}
