package com.nuvio.tv.livetv.home

import android.content.Context
import com.nuvio.tv.R
import com.nuvio.tv.core.util.withAppLocale
import com.nuvio.tv.livetv.data.LiveTvChannelStore
import com.nuvio.tv.livetv.data.LiveTvPreferences
import com.nuvio.tv.livetv.ondemand.OnDemandRepository
import com.nuvio.tv.livetv.ondemand.VodKind
import com.nuvio.tv.livetv.ondemand.VodGroupNames
import com.nuvio.tv.livetv.parental.ParentalControls
import com.nuvio.tv.livetv.sports.SportsCatalog
import com.nuvio.tv.livetv.sports.SportsRepository
import com.nuvio.tv.livetv.ui.RowGroupOption
import com.nuvio.tv.livetv.ui.buildRowGroupOptions
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import javax.inject.Inject
import javax.inject.Singleton

/** One On Demand group an On Demand row can show (with its playlist's name, when you have several). */
data class VodRowChoice(val source: String, val name: String, val playlist: String?, val count: Int, val series: Boolean, val rawName: String = name)

/** One thing from Tidy View an On Demand row can show: a list, a genre or a director ([kind]), with how many titles it has. */
data class TidyRowChoice(val source: String, val name: String, val kind: Kind, val series: Boolean, val count: Int) {
    enum class Kind { LIST, GENRE, DIRECTOR }
    /** Saved with the row ([HomeLiveRow.label]): a director's name. The others are named in the app's language each time. */
    val rowLabel: String get() = if (kind == Kind.DIRECTOR) name else ""
}

/** One sport or league a Sports row can show. */
data class SportsRowChoice(val source: String, val name: String, val icon: String, val isLeague: Boolean)

/**
 * What a Live TV, Sports or On Demand row can show: your groups and each playlist's groups,
 * every sport and league, and each On Demand category. Shared by the TV's Add a row dialog and
 * the add-ons "manage from phone" page, so both list the same things.
 */
@Singleton
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class HomeRowChoices @Inject constructor(
    @ApplicationContext private val context: Context,
    private val prefs: LiveTvPreferences,
    private val channelStore: LiveTvChannelStore,
    private val sports: SportsRepository,
    private val onDemand: OnDemandRepository,
    private val tidy: com.nuvio.tv.livetv.ondemand.TidyViewSource
) {
    /** Your own groups, then each playlist's groups (with the playlist's name and how many channels). */
    val groups: Flow<List<RowGroupOption>> = combine(prefs.userState, prefs.playlists, channelStore.displayChannels) { u, lists, channels ->
        buildRowGroupOptions(
            u, lists, channels,
            context.withAppLocale().getString(R.string.iptv_settings_support_playlist_fallback)
        )
    }.flowOn(Dispatchers.Default)

    val favoritesCount: Flow<Int> = prefs.userState.map { it.favorites.size }

    /** Each sport, then each league, as the Sports page shows them (your region first). */
    val sportsChoices: Flow<List<SportsRowChoice>> = sports.settings.map { s ->
        val leagues = SportsCatalog.ordered(s).filter { SportsCatalog.shown(it, s) }
        val sportList = leagues.map { it.sport }.distinct().map { SportsRowChoice("sport:${it.name}", context.getString(it.labelRes), it.icon, false) }
        sportList + leagues.map { SportsRowChoice("league:${it.id}", it.name, it.sport.icon, true) }
    }.flowOn(Dispatchers.Default)

    /**
     * On Demand: each playlist's movie groups, then its series groups (your names, your order;
     * hidden and locked groups aren't listed).
     */
    private val vodCategories = onDemand.version.mapLatest {
        onDemand.categories(VodKind.MOVIE) + onDemand.categories(VodKind.SERIES)
    }.flowOn(Dispatchers.IO)

    val vodGroups: Flow<List<VodRowChoice>> =
        combine(vodCategories, prefs.userState, prefs.playlists, prefs.settings) { cats, u, lists, s ->
            val names = lists.associate { it.id to it.name }
            val multi = cats.map { it.playlistId }.distinct().size > 1
            val groupNames = VodGroupNames.from(s)
            val order = u.vodGroupOrder.withIndex().associate { (i, uid) -> uid to i }
            cats.withIndex()
                .filter { (_, c) ->
                    !u.hidesVodCategory(c.uid) &&
                        !ParentalControls.isLocked("vod:${c.uid}", c.name, s, u.lockedGroups)
                }
                .sortedWith(compareBy({ order[it.value.uid] ?: Int.MAX_VALUE }, { it.index }))
                .map { (_, c) ->
                    VodRowChoice(
                        source = HomeLiveRow.VOD_GROUP_PREFIX + c.uid,
                        name = groupNames.display(c.name, u.vodGroupNames[c.uid]),
                        playlist = if (multi) names[c.playlistId] else null,
                        count = c.count,
                        series = c.kind == VodKind.SERIES,
                        rawName = c.name
                    )
                }
        }.flowOn(Dispatchers.Default)

    /**
     * On Demand, from Tidy View: its lists, then the genres and directors you have titles of (not
     * the ones hidden there). Works whether Tidy View is on or off.
     */
    val tidyChoices: Flow<List<TidyRowChoice>> =
        combine(onDemand.version, prefs.userState, prefs.settings, tidy.updates) { _, u, s, _ -> u to s }.mapLatest { (u, s) ->
            val cats = onDemand.categories(VodKind.MOVIE) + onDemand.categories(VodKind.SERIES)
            // Every playlist, with the same groups left out as on the On Demand page.
            val (shown, left) = cats.partition { c ->
                !u.hidesVodCategory(c.uid) && !ParentalControls.isLocked("vod:${c.uid}", c.name, s, u.lockedGroups)
            }
            val kinds = VodKind.entries.filter { k -> shown.any { it.kind == k } }
            val exclude = left.mapTo(HashSet()) { it.uid }
            tidy.genresReady(0L)
            buildList {
                for (which in com.nuvio.tv.livetv.ondemand.TidyList.entries) for (k in kinds) {
                    val source = TidyHomeRows.list(which, k)
                    add(TidyRowChoice(source, TidyHomeRows.title(context, source, ""), TidyRowChoice.Kind.LIST, k == VodKind.SERIES, 0))
                }
                val language = context.withAppLocale()
                for (k in kinds) {
                    val counts = tidy.genreCounts(k, exclude, null)
                    com.nuvio.tv.livetv.ondemand.TidyGenres.ALL
                        .filter { counts[it.bit] > 0 && com.nuvio.tv.livetv.ondemand.TidyIds.genreFolder(it) !in u.vodTidyHidden }
                        .map { TidyRowChoice(TidyHomeRows.genre(it.key, k), com.nuvio.tv.ui.util.localizedGenreLabel(language, it.en), TidyRowChoice.Kind.GENRE, k == VodKind.SERIES, counts[it.bit]) }
                        .sortedWith(compareBy(java.text.Collator.getInstance()) { it.name })
                        .forEach { add(it) }
                }
                if (VodKind.MOVIE in kinds) tidy.directorsIn(exclude, null).filter { (d, _) -> "dir${d.id}" !in u.vodTidyHidden }
                    .forEach { (d, films) -> add(TidyRowChoice(TidyHomeRows.director(d.id), d.name, TidyRowChoice.Kind.DIRECTOR, false, films)) }
            }
        }.flowOn(Dispatchers.IO)
}
