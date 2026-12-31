package com.nuvio.tv.livetv.home

import android.content.Context
import com.nuvio.tv.R
import com.nuvio.tv.livetv.inAppLanguage
import com.nuvio.tv.livetv.ondemand.TidyGenres
import com.nuvio.tv.livetv.ondemand.TidyIds
import com.nuvio.tv.livetv.ondemand.TidyList
import com.nuvio.tv.livetv.ondemand.VodCategory
import com.nuvio.tv.livetv.ondemand.VodKind
import com.nuvio.tv.ui.util.localizedGenreLabel

/**
 * What an On Demand row on Home can show from Tidy View ([HomeLiveRow.source]; the phone app uses
 * the same texts): a Trending, Popular or Top Rated list, one genre, one director, or a row of
 * tiles with every genre or every director. An app that doesn't know them finds no such category
 * and leaves the row off Home.
 */
object TidyHomeRows {
    private const val PREFIX = "tidy:"
    /** A tile for each genre, or for each director. */
    const val GENRES = "tidy:genres"
    const val DIRECTORS = "tidy:directors"

    fun list(which: TidyList, kind: VodKind) = "${PREFIX}list:${which.id}:${kind.key}"
    fun genre(key: String, kind: VodKind) = "${PREFIX}genre:$key:${kind.key}"
    fun director(id: Int) = "${PREFIX}dir:$id"

    fun isTidy(source: String) = source.startsWith(PREFIX)
    fun isTiles(source: String) = source == GENRES || source == DIRECTORS

    /** The Tidy View row or folder behind a row of posters; null for anything else. */
    fun category(source: String): VodCategory? {
        if (!isTidy(source)) return null
        val parts = source.removePrefix(PREFIX).split(':')
        val kind = VodKind.entries.firstOrNull { it.key == parts.getOrNull(2) }
        return when (parts[0]) {
            "list" -> TidyList.entries.firstOrNull { it.id == parts.getOrNull(1) }?.let { TidyIds.list(it, kind ?: return null, "") }
            "genre" -> TidyGenres.byKey(parts.getOrNull(1).orEmpty())?.let { TidyIds.genre(kind ?: return null, it.key, "") }
            "dir" -> parts.getOrNull(1)?.toIntOrNull()?.let { TidyIds.director(it) }
            else -> null
        }
    }

    /** The genre or director page a row's See all opens; null = the On Demand page. */
    fun folderOf(source: String): String? = category(source)?.let { TidyIds.folderIdOf(it) }

    /** The row's own name, in the app's language; [label] is a director's name, saved with the row. */
    fun title(context: Context, source: String, label: String): String {
        val text = context.inAppLanguage()
        if (source == GENRES) return text.getString(R.string.iptv_od_genres)
        if (source == DIRECTORS) return text.getString(R.string.iptv_od_directors)
        val c = category(source) ?: return label.ifBlank { text.getString(R.string.home_rows_type_vod) }
        val series = c.kind == VodKind.SERIES
        TidyIds.listOfRow(c)?.let { which ->
            return text.getString(when (which) {
                TidyList.TRENDING -> if (series) R.string.iptv_od_trending_series else R.string.iptv_od_trending_movies
                TidyList.POPULAR -> if (series) R.string.iptv_od_popular_series else R.string.iptv_od_popular_movies
                TidyList.TOP_RATED -> if (series) R.string.iptv_od_top_rated_series else R.string.iptv_od_top_rated_movies
            })
        }
        TidyIds.genreOf(c)?.let { key ->
            val name = TidyGenres.byKey(key)?.let { localizedGenreLabel(text, it.en) } ?: key
            return text.getString(if (series) R.string.iptv_od_trending_genre_series else R.string.iptv_od_trending_genre_movies, name)
        }
        return label.ifBlank { text.getString(R.string.iptv_od_directors) }
    }
}
