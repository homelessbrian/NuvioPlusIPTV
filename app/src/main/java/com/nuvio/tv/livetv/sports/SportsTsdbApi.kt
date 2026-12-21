package com.nuvio.tv.livetv.sports

import com.nuvio.tv.livetv.data.ForkService
import okhttp3.Request

/**
 * Where the Sports page's TheSportsDB calls go (team logos, event posters, league tables ESPN has none for).
 *
 * Our own builds carry the app key, so they ask our livetv-cloud service (/v2/tsdb/), which holds the paid
 * TheSportsDB key and keeps the answers in its cache: no key in the app and no shared demo key limits.
 * A build without the app key (someone's own build) asks TheSportsDB itself with [SportsPosters]' key.
 */
internal object SportsTsdbApi {
    private const val PUBLIC = "https://www.thesportsdb.com/api/v1/json/"

    /** The address for one call, such as "searchteams.php?t=Arsenal". */
    fun url(call: String): String =
        if (ForkService.hasKey) "${ForkService.URL}/v2/tsdb/$call" else PUBLIC + SportsPosters.publicKey() + "/" + call

    /** Adds the app key when [url] is our own service; TheSportsDB itself needs nothing. */
    fun auth(builder: Request.Builder, url: String): Request.Builder =
        if (ForkService.hasKey && url.startsWith(ForkService.URL)) builder.header(ForkService.HEADER, ForkService.appKey) else builder
}
