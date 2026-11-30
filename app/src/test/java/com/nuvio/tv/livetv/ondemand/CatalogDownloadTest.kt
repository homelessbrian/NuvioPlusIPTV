package com.nuvio.tv.livetv.ondemand

import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.domain.model.StreamBehaviorHints
import com.nuvio.tv.domain.model.StreamDebridCacheState
import com.nuvio.tv.domain.model.StreamDebridCacheStatus
import kotlinx.serialization.json.Json
import okhttp3.Credentials
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogDownloadTest {
    @Test fun keepsSignedLinksAndCredentialsInTheRequestWithoutPersistingUrlUserInfo() {
        val source = catalogDirectDownload(
            "https://my%20name:my%3Fpass@media.example/watch?id=4&sig=signed#player",
            mapOf("Referer" to "https://addon.example/", "Range" to "bytes=12-", "Cookie" to "session=fixture"),
        )!!
        assertEquals("https://media.example/watch?id=4&sig=signed", source.url)
        assertEquals(Credentials.basic("my name", "my?pass", Charsets.UTF_8), source.headers["Authorization"])
        assertEquals("session=fixture", source.headers["Cookie"])
        assertEquals("https://addon.example/", source.headers["Referer"])
        assertNull(source.headers["Range"])
        assertFalse(source.toString().contains("sig="))
    }

    @Test fun keepsSpecialPlaybackSourcesOutOfTheCatalogDownloader() {
        assertTrue(canDownloadCatalogStream(direct))
        for (stream in listOf(
            direct.copy(url = "https://media.example/playlist.m3u8"),
            direct.copy(url = "https://media.example/manifest.MPD"),
            direct.copy(url = "ftp://media.example/file.mp4"),
            direct.copy(url = "https://127.0.0.1/file.mp4"),
            direct.copy(url = "https://youtu.be/example"),
            direct.copy(url = null, externalUrl = "https://media.example/watch"),
            direct.copy(url = null, nzbUrl = "https://media.example/film.nzb"),
            direct.copy(url = null, infoHash = "1".repeat(40)),
            direct.copy(addonName = OnDemandStreams.GROUP_NAME),
        )) assertFalse(canDownloadCatalogStream(stream))
    }

    @Test fun restoredDebridSourcePreservesItsEpisodeAndFileSelectors() {
        val source = CatalogDownloadSource.Debrid(
            service = "torbox", infoHash = "1".repeat(40), magnetUri = null,
            sources = listOf("tracker:https://tracker.example/announce"), fileIdx = 3,
            filename = "Episode.mkv", rawFilename = "Show.S01E05.mkv", season = 1, episode = 5,
        )
        val saved = Json.encodeToString<CatalogDownloadSource>(source)
        val restored = Json.decodeFromString<CatalogDownloadSource>(saved) as CatalogDownloadSource.Debrid
        val stream = restored.stream()
        assertTrue(stream.isDirectDebrid())
        assertEquals(source, catalogDownloadSource(stream))
        assertNull(stream.getStreamUrl())
        assertEquals("Show · S1 E5 · Episode", CatalogDownloadPick("show:1:5", "Show", 1, 5, stream, "Episode").displayTitle)
    }

    @Test fun cachedTorrentUsesTheViewersDebridAccount() {
        val torrent = direct.copy(
            url = null, infoHash = "2".repeat(40), fileIdx = 1, sources = listOf("tracker:https://tracker.example/announce"),
            behaviorHints = StreamBehaviorHints(null, null, null, null, filename = "Film.2026.mkv"),
            debridCacheStatus = StreamDebridCacheStatus("torbox", "Torbox", StreamDebridCacheState.CACHED),
        )
        val source = catalogDownloadSource(torrent) as CatalogDownloadSource.Torrent
        val restored = Json.decodeFromString<CatalogDownloadSource>(Json.encodeToString<CatalogDownloadSource>(source))
        assertEquals(source, restored)
        val stream = (restored as CatalogDownloadSource.Torrent).stream()
        assertTrue(stream.needsLocalDebridResolve())
        assertEquals("2".repeat(40), stream.getEffectiveInfoHash())
        assertEquals(1, stream.getEffectiveFileIdx())
        assertEquals(source, catalogDownloadSource(stream))
        for (state in listOf(StreamDebridCacheState.NOT_CACHED, StreamDebridCacheState.CHECKING, StreamDebridCacheState.UNKNOWN)) {
            assertFalse(canDownloadCatalogStream(torrent.copy(debridCacheStatus = torrent.debridCacheStatus!!.copy(state = state))))
        }
    }

    @Test fun legacyRowsLoadAndStaySeparateFromCatalogRows() {
        val old = Json.decodeFromString<SavedVod>(
            """{"view":{"id":"existing","title":"Film"},"uid":"id","episodeId":null,"season":null,"number":null,"destination":{"id":"folder","label":"Downloads"}}""",
        )
        assertNull(old.catalog)
        val catalog = old.copy(catalog = catalogDownloadSource(direct))
        assertFalse(old.matches(catalog))
        assertTrue(catalog.matches(catalog.copy(catalog = catalogDownloadSource(direct.copy(url = "https://other.example/file.mp4")))))
        assertFalse(catalog.matches(catalog.copy(season = 1, number = 2)))
    }

    private val direct = Stream(
        name = null, title = null, description = null, url = "https://media.example/file.mp4", ytId = null,
        infoHash = null, fileIdx = null, externalUrl = null, behaviorHints = null, addonName = "Catalog", addonLogo = null,
    )
}
