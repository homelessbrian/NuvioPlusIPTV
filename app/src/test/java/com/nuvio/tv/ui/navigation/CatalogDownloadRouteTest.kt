package com.nuvio.tv.ui.navigation

import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.Meta
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.Video
import java.net.URLDecoder
import org.junit.Assert.assertEquals
import org.junit.Test

class CatalogDownloadRouteTest {
    @Test
    fun `download routes use the selected episode id instead of deriving it from show numbering`() {
        val show = title(ContentType.SERIES)
        val episode = Video("addon:release/episode-17", "The crossing", null, null, season = 2, episode = 5, overview = null)
        val route = catalogDownloadRoute(show, episode)

        assertEquals(episode.id, decoded(route.substringBefore('?').split('/')[1]))
        assertEquals(show.id, argument(route, "contentId"))
        assertEquals("2", argument(route, "season"))
        assertEquals("5", argument(route, "episode"))
        assertEquals(episode.title, argument(route, "episodeName"))
        assertEquals("true", argument(route, "downloadMode"))
    }

    @Test
    fun `download routes for movies retain the movie id and normal stream routes still default to playback`() {
        val movie = title(ContentType.MOVIE)
        val route = catalogDownloadRoute(movie, null)
        assertEquals(movie.id, decoded(route.substringBefore('?').split('/')[1]))
        assertEquals("", argument(route, "episode"))
        assertEquals("true", argument(route, "downloadMode"))
        assertEquals("false", argument(Screen.Stream.createRoute(movie.id, movie.apiType, movie.name), "downloadMode"))
    }

    private fun title(type: ContentType) = Meta(
        id = "addon:title/1", type = type, name = "A title", poster = null, posterShape = PosterShape.POSTER,
        background = null, logo = null, description = null, releaseInfo = null, imdbRating = null,
        genres = emptyList(), runtime = null, director = emptyList(), cast = emptyList(), videos = emptyList(),
        country = null, awards = null, language = null, links = emptyList()
    )

    private fun argument(route: String, key: String): String =
        decoded(route.substringAfter('?').split('&').first { it.startsWith("$key=") }.substringAfter('='))

    private fun decoded(value: String): String = URLDecoder.decode(value, Charsets.UTF_8.name())
}
