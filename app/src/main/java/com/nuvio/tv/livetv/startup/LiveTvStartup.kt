package com.nuvio.tv.livetv.startup

import android.content.Context
import com.nuvio.tv.livetv.data.BackgroundWork
import com.nuvio.tv.livetv.data.LiveTvPreferences
import com.nuvio.tv.livetv.data.PlaybackMemory
import com.nuvio.tv.livetv.ui.GuideStationCache
import com.nuvio.tv.livetv.ui.GuideStations
import com.nuvio.tv.ui.screens.settings.MemoryBudget
import com.nuvio.tv.ui.navigation.Screen
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

@EntryPoint
@InstallIn(SingletonComponent::class)
interface LiveTvStartupEntryPoint {
    fun liveTvPreferences(): LiveTvPreferences
    fun onDemandRepository(): com.nuvio.tv.livetv.ondemand.OnDemandRepository
    fun liveTvRepository(): com.nuvio.tv.livetv.data.LiveTvRepository
    fun profileManager(): com.nuvio.tv.core.profile.ProfileManager
    fun epgDatabase(): com.nuvio.tv.livetv.data.EpgDatabase
    fun channelStore(): com.nuvio.tv.livetv.data.LiveTvChannelStore
    fun liveTvRecorder(): com.nuvio.tv.livetv.record.LiveTvRecorder
    fun profileMatchMirror(): com.nuvio.tv.livetv.profile.ProfileMatchMirror
}

/**
 * Gets Live TV ready in the background shortly after the app starts (when it's in use), so
 * the guide is already there when you open it instead of loading only then.
 */
object LiveTvPreload {
    @Volatile private var started = false

    suspend fun start(context: android.content.Context) {
        if (started) return
        started = true
        clearOldBuffers(context.applicationContext, System.currentTimeMillis())
        val entry = dagger.hilt.android.EntryPointAccessors.fromApplication(
            context.applicationContext, LiveTvStartupEntryPoint::class.java
        )
        // Matched profiles keep Nuvio's own settings the same (whether or not Live TV is used).
        runCatching { entry.profileMatchMirror().start() }
        val prefs = entry.liveTvPreferences()
        // Where you'd got to in recordings follows you between TVs and phones (account sync).
        runCatching {
            com.nuvio.tv.livetv.record.RecordingResume.startSync(
                context.applicationContext, prefs.recordingWatched, prefs::editRecordingWatched
            )
        }
        // Home (the first screen) is drawn first; the saved channel list and guide load a little
        // after it, not during its loading: on a slow box that read took the processor and memory
        // Home needed, and Home stuttered. Opening Live TV, Sports or a Home Live TV row loads them
        // straight away (those screens ask for them themselves), so nothing waits on this. When
        // the app opens on another page, Home is never drawn and this gives up after 30 s.
        // When Live TV itself is the launch destination, overlap the on-disk read
        // with navigation, after the loading frame and profile selection. Keep the
        // usual delayed path for Home and the other destinations.
        if (prefs.activeProfileReady.value && StartPage.routeFor(prefs.settings.first()) == Screen.LiveTv.route &&
            prefs.playlists.first().any { it.liveEnabled && !it.sportsOnly }
        ) {
            entry.liveTvRepository().ensureLoaded(updateCheckDelayMs = 20_000)
            return
        }
        AppSettled.awaitDrawn(maxWaitMs = 30_000)
        kotlinx.coroutines.delay(10_000)
        val settings = prefs.settings.first()
        val playlists = prefs.playlists.first()
        if (!settings.showInSidebar || playlists.none { it.liveEnabled }) return
        val repository = entry.liveTvRepository()
        repository.ensureLoaded(updateCheckDelayMs = 20_000)

        // Only prime a missing index on the existing delayed Home preload. On small boxes
        // channelIndexing is serial, so an opening Guide can reuse this work without a race.
        if (!settings.groupDuplicateChannels || !MemoryBudget.isLowRamTier) return
        // ensureLoaded can have just started the local read. Never wait on the Guide itself.
        withTimeoutOrNull(5_000) { repository.status.first { it.loadedOnce && !it.loading } } ?: return
        withContext(BackgroundWork.channelIndexing) {
            if (PlaybackMemory.destination.value != PlaybackMemory.Destination.HOME ||
                BackgroundWork.remoteInputActive()) return@withContext
            val channels = repository.guideChannels.value
            GuideStations.prime(channels, GuideStationCache.fileIn(context.cacheDir)) {
                isActive && canPrepareGuideStations() && repository.guideChannels.value === channels &&
                    repository.status.value.let { it.loadedOnce && !it.loading }
            }
        }
    }

    internal fun canPrepareGuideStations(): Boolean =
        BackgroundWork.appResumed.value && !BackgroundWork.nuvioPlaying.value &&
            !BackgroundWork.liveHold.value && !BackgroundWork.guideBuilding.value &&
            !PlaybackMemory.compact.value && when (PlaybackMemory.destination.value) {
                PlaybackMemory.Destination.HOME, PlaybackMemory.Destination.GUIDE -> true
                else -> false
            }
}

/**
 * Pause and Rewind Anytime buffers left behind when the app was closed or crashed mid-buffer
 * (up to about 35 MB a minute, in the app's own storage). Normally they were only cleared hours
 * later, the next time a buffer stopped. Buffers started from now on are left alone.
 */
private fun clearOldBuffers(context: android.content.Context, before: Long) {
    kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
        // Looking at the drives can mean waiting for one to spin up: Home comes first.
        AppSettled.awaitDrawn(maxWaitMs = 30_000)
        runCatching {
            val roots = listOf(java.io.File(context.cacheDir, "timeshift")) +
                com.nuvio.tv.livetv.record.RecordingStorage.choices(context).map { it.timeshiftDir }
            roots.distinct().forEach { root ->
                root.listFiles()?.forEach { f ->
                    // A channel started since the app opened can be using its buffer already.
                    if (f in com.nuvio.tv.livetv.player.LiveTvTimeshift.ACTIVE) return@forEach
                    val started = f.name.toLongOrNull() ?: 0L
                    if (started < before - 1_000L) runCatching { f.deleteRecursively() }
                }
            }
        }
    }
}

/**
 * "Open the App On" (Live TV settings → Integration): the page the app opens on.
 *
 * The app starts straight on that page: it's the first screen, in place of Home. (The old way
 * opened Home and then jumped, which raced Home's own loading: laggy, Home flashed, and on some
 * boxes it didn't jump at all.) The choice has to be known before the first screen is drawn,
 * so a copy is kept in a small file that reads instantly, refreshed whenever the setting changes.
 */
object StartPage {
    private const val PREFS = "livetv_start_page"
    private const val KEY = "route"

    private val ROUTES = setOf(
        Screen.LiveTv.route, Screen.OnDemand.route, Screen.Sports.route,
        Screen.Calendar.route, Screen.Library.route, Screen.Search.route
    )

    // "Open the App On" is chosen per profile, so the copy is kept per profile too: the first
    // profile keeps the original name, the others use "route_p<id>".
    private fun keyFor(profileId: Int): String = if (profileId <= 1) KEY else "${KEY}_p$profileId"

    /** The page to open on for [profileId], or null for Home. */
    fun cachedRoute(context: Context, profileId: Int = 1): String? = runCatching {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        // A profile with no copy yet falls back to the one shared copy from before this was
        // per-profile (it is refreshed for the profile in use as soon as the app runs).
        prefs.getString(keyFor(profileId), null) ?: prefs.getString(KEY, null)
    }.getOrNull()?.takeIf { it in ROUTES }

    /** The page for a setting ([LiveTvSettings.openOn]); null for Home. Live TV only while it's in the menu. */
    fun routeFor(s: com.nuvio.tv.livetv.model.LiveTvSettings, sportsOn: Boolean = true): String? {
        val off = com.nuvio.tv.livetv.calendar.SideMenuPages.hidden(s.sideMenuHidden)
        // Only pages that are switched on (Settings → Menu & Features); otherwise Home.
        return when (s.openOn) {
            "LIVE_TV" -> Screen.LiveTv.route.takeIf { s.showInSidebar }
            "ON_DEMAND" -> Screen.OnDemand.route.takeIf { s.onDemandEnabled && s.onDemandInSidebar }
            "SPORTS" -> Screen.Sports.route.takeIf { sportsOn }
            "CALENDAR" -> Screen.Calendar.route.takeIf { com.nuvio.tv.livetv.calendar.SideMenuPages.CALENDAR !in off }
            "LIBRARY" -> Screen.Library.route.takeIf { com.nuvio.tv.livetv.calendar.SideMenuPages.LIBRARY !in off }
            "SEARCH" -> Screen.Search.route.takeIf { com.nuvio.tv.livetv.calendar.SideMenuPages.SEARCH !in off }
            else -> null
        }
    }

    /**
     * The Modern Interface switch and its look settings, kept where the very first frame can read
     * them before the settings file has loaded (otherwise the classic layout shows for a moment).
     */
    fun cachedLook(context: Context, base: com.nuvio.tv.livetv.model.LiveTvSettings): com.nuvio.tv.livetv.model.LiveTvSettings = runCatching {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!p.contains(LOOK_ON)) base else base.copy(
            modernInterface = p.getBoolean(LOOK_ON, base.modernInterface),
            modernMotion = p.getString(LOOK_MOTION, null) ?: base.modernMotion,
            modernCardGradient = p.getBoolean(LOOK_GRADIENT, base.modernCardGradient),
            modernFullBar = p.getString(LOOK_BAR, null) ?: base.modernFullBar,
            modernFlags = p.getBoolean(LOOK_FLAGS, base.modernFlags),
            modernSize = p.getString(LOOK_SIZE, null) ?: base.modernSize,
        )
    }.getOrDefault(base)

    fun saveLook(context: Context, s: com.nuvio.tv.livetv.model.LiveTvSettings) {
        runCatching {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val same = prefs.contains(LOOK_ON) && prefs.getBoolean(LOOK_ON, false) == s.modernInterface &&
                prefs.getString(LOOK_MOTION, null) == s.modernMotion && prefs.getBoolean(LOOK_GRADIENT, true) == s.modernCardGradient &&
                prefs.getString(LOOK_BAR, null) == s.modernFullBar && prefs.getBoolean(LOOK_FLAGS, true) == s.modernFlags &&
                prefs.getString(LOOK_SIZE, null) == s.modernSize
            if (same) return
            prefs.edit()
                .putBoolean(LOOK_ON, s.modernInterface).putString(LOOK_MOTION, s.modernMotion)
                .putBoolean(LOOK_GRADIENT, s.modernCardGradient).putString(LOOK_BAR, s.modernFullBar)
                .putBoolean(LOOK_FLAGS, s.modernFlags).putString(LOOK_SIZE, s.modernSize).apply()
        }
    }

    private const val LOOK_ON = "look_modern"
    private const val LOOK_MOTION = "look_motion"
    private const val LOOK_GRADIENT = "look_gradient"
    private const val LOOK_BAR = "look_bar"
    private const val LOOK_FLAGS = "look_flags"
    private const val LOOK_SIZE = "look_size"

    fun save(context: Context, route: String?, profileId: Int = 1) {
        runCatching {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val key = keyFor(profileId)
            if (prefs.getString(key, null) == route) return
            prefs.edit().apply { if (route == null) remove(key) else putString(key, route) }.apply()
        }
    }

    /** Takes out a deleted profile's copy. */
    fun forget(context: Context, profileId: Int) {
        runCatching {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(keyFor(profileId)).apply()
        }
    }
}
