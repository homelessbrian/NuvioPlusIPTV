package com.nuvio.tv.livetv.data

import java.io.StringReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Newer Kodi DRM properties ("drm" / "drm_legacy") in playlist "#KODIPROP" lines. */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34])
class M3uParserDrmTest {

    private fun drmOf(vararg kodipropLines: String) =
        M3uParser.parse(
            StringReader(
                buildString {
                    appendLine("#EXTM3U")
                    appendLine("#EXTINF:-1,Test Channel")
                    kodipropLines.forEach { appendLine(it) }
                    appendLine("https://example.com/stream.mpd")
                }
            ).buffered()
        ).entries.single().drm

    @Test
    fun jsonClearKeyKeyids() {
        val drm = drmOf(
            "#KODIPROP:inputstream.adaptive.manifest_type=mpd",
            "#KODIPROP:inputstream.adaptive.drm={\"org.w3.clearkey\":{\"license\":{\"keyids\":{\"e4cce7421f2843fe94915343372ba185\":\"a55effc1eb5ccf1af1c4f09abbb1cd39\"}}}}"
        )
        assertEquals("clearkey", drm?.scheme)
        assertEquals("e4cce7421f2843fe94915343372ba185:a55effc1eb5ccf1af1c4f09abbb1cd39", drm?.license)
        assertEquals("mpd", drm?.manifestType)
    }

    @Test
    fun pipeClearKeyLegacy() {
        val drm = drmOf(
            "#KODIPROP:inputstream.adaptive.drm_legacy=org.w3.clearkey|e4cce7421f2843fe94915343372ba185:a55effc1eb5ccf1af1c4f09abbb1cd39"
        )
        assertEquals("clearkey", drm?.scheme)
        assertEquals("e4cce7421f2843fe94915343372ba185:a55effc1eb5ccf1af1c4f09abbb1cd39", drm?.license)
    }

    @Test
    fun pipeWidevineWithHeaders() {
        val drm = drmOf(
            "#KODIPROP:inputstream.adaptive.drm_legacy=com.widevine.alpha|https://license.example.com/acquire|User-Agent=Mozilla%2F5.0&X-Token=abc%20def"
        )
        assertEquals("widevine", drm?.scheme)
        assertEquals("https://license.example.com/acquire", drm?.license)
        assertEquals("Mozilla/5.0", drm?.licenseHeaders?.get("User-Agent"))
        assertEquals("abc def", drm?.licenseHeaders?.get("X-Token"))
    }

    @Test
    fun jsonWidevineServerUrl() {
        val drm = drmOf(
            "#KODIPROP:inputstream.adaptive.drm={\"com.widevine.alpha\":{\"license\":{\"server_url\":\"https://license.example.com/acquire\",\"req_headers\":\"User-Agent=Mozilla%2F5.0\",\"req_params\":\"/v2\"}}}"
        )
        assertEquals("widevine", drm?.scheme)
        assertEquals("https://license.example.com/acquire/v2", drm?.license)
        assertEquals("Mozilla/5.0", drm?.licenseHeaders?.get("User-Agent"))
    }

    @Test
    fun jsonClearKeyServerUrl() {
        val drm = drmOf(
            "#KODIPROP:inputstream.adaptive.drm={\"org.w3.clearkey\":{\"license\":{\"server_url\":\"https://ck.example.com/lic\"}}}"
        )
        assertEquals("clearkey", drm?.scheme)
        assertEquals("https://ck.example.com/lic", drm?.license)
    }

    @Test
    fun jsonPriorityRespected() {
        val drm = drmOf(
            "#KODIPROP:inputstream.adaptive.drm={\"com.widevine.alpha\":{\"license\":{\"server_url\":\"https://wv.example.com/lic\"}},\"com.microsoft.playready\":{\"priority\":1,\"license\":{\"server_url\":\"https://pr.example.com/lic\"}}}"
        )
        assertEquals("playready", drm?.scheme)
        assertEquals("https://pr.example.com/lic", drm?.license)
    }

    @Test
    fun drmPreferredOverLegacy() {
        val drm = drmOf(
            "#KODIPROP:inputstream.adaptive.drm_legacy=org.w3.clearkey|11111111111111111111111111111111:22222222222222222222222222222222",
            "#KODIPROP:inputstream.adaptive.drm={\"org.w3.clearkey\":{\"license\":{\"keyids\":{\"e4cce7421f2843fe94915343372ba185\":\"a55effc1eb5ccf1af1c4f09abbb1cd39\"}}}}"
        )
        assertEquals("e4cce7421f2843fe94915343372ba185:a55effc1eb5ccf1af1c4f09abbb1cd39", drm?.license)
    }

    @Test
    fun dataUriClearKeyDecoded() {
        val drm = drmOf(
            "#KODIPROP:inputstream.adaptive.drm_legacy=org.w3.clearkey|data:application/json;base64,eyJrZXlzIjpbeyJrdHkiOiJvY3QiLCJraWQiOiI2Yzh2Nmg0bzZIN0owajhaa3EyUTBRIiwiayI6InBWN3Y0aDZzOEg2ZThxVzdyNnY4Z1EifV0sInR5cGUiOiJ0ZW1wb3JhcnkifQ=="
        )
        assertEquals("clearkey", drm?.scheme)
        assertEquals(
            "{\"keys\":[{\"kty\":\"oct\",\"kid\":\"6c8v6h4o6H7J0j8Zkq2Q0Q\",\"k\":\"pV7v4h6s8H6e8qW7r6v8gQ\"}],\"type\":\"temporary\"}",
            drm?.license
        )
    }

    @Test
    fun oldStyleStillWorks() {
        val drm = drmOf(
            "#KODIPROP:inputstream.adaptive.license_type=com.widevine.alpha",
            "#KODIPROP:inputstream.adaptive.license_key=https://license.example.com/acquire|User-Agent=OldStyle"
        )
        assertEquals("widevine", drm?.scheme)
        assertEquals("https://license.example.com/acquire", drm?.license)
        assertEquals("OldStyle", drm?.licenseHeaders?.get("User-Agent"))
    }

    @Test
    fun bareDrmSystemNameStillCountsAsType() {
        val drm = drmOf(
            "#KODIPROP:inputstream.adaptive.drm=com.widevine.alpha",
            "#KODIPROP:inputstream.adaptive.license_key=https://license.example.com/acquire"
        )
        assertEquals("widevine", drm?.scheme)
        assertEquals("https://license.example.com/acquire", drm?.license)
    }

    @Test
    fun malformedJsonFallsBackToOldStyle() {
        val drm = drmOf(
            "#KODIPROP:inputstream.adaptive.drm={not json",
            "#KODIPROP:inputstream.adaptive.license_type=clearkey",
            "#KODIPROP:inputstream.adaptive.license_key=e4cce7421f2843fe94915343372ba185:a55effc1eb5ccf1af1c4f09abbb1cd39"
        )
        assertEquals("clearkey", drm?.scheme)
        assertEquals("e4cce7421f2843fe94915343372ba185:a55effc1eb5ccf1af1c4f09abbb1cd39", drm?.license)
    }

    @Test
    fun unknownSystemIgnored() {
        val drm = drmOf(
            "#KODIPROP:inputstream.adaptive.drm={\"none\":{\"license\":{\"req_headers\":\"User-Agent=X\"}}}"
        )
        assertNull(drm)
    }

    @Test
    fun noKodipropNoDrm() {
        assertNull(drmOf())
    }
}
