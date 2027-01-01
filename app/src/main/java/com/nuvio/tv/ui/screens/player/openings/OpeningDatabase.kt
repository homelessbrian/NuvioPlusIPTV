package com.nuvio.tv.ui.screens.player.openings

import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * The openings viewers of Nuvio for Apple TV and of this app share: github.com/david325345/nuvio-openings,
 * one small public file for each show. What an episode needs is here before its opening plays.
 */
internal class OpeningDatabase(
    private val folder: File,
    /** A file of the database by its path, null when there is none. Throws when it can't be asked. */
    private val fetch: (path: String) -> String?,
) {
    constructor(folder: File, client: OkHttpClient) : this(folder, { path -> download(client, path) })

    private val asking = ConcurrentHashMap<String, Mutex>()

    /** The MyAnimeList number of another site's entry ("anilist", "kitsu" or "anidb"). */
    suspend fun malId(site: String, id: String): Int? = numbers()?.get(site)?.get(id)

    /** The entry's number at the other sites. */
    suspend fun idsElsewhere(malId: Int): Map<String, String> = numbers().orEmpty()
        .mapNotNull { (site, ids) -> ids.entries.firstOrNull { it.value == malId }?.let { site to it.key } }.toMap()

    private suspend fun numbers(): Map<String, Map<String, Int>>? = kept("ids", "data/ids.json", { decode(it, emptyMap()) }, { WEEK })

    /** What viewers shared about a show. An answer that isn't [enough] is asked for again soon. */
    suspend fun shared(show: String, kind: SharedOpenings.Kind, enough: (SharedOpenings) -> Boolean = { true }): SharedOpenings? =
        kept("$show.${kind.folder}", "data/${kind.folder}/$show.json", { decode(it, SharedOpenings()) }, { if (enough(it)) DAY else MINUTE })

    /** A season's openings. Those shared without an account are asked for only when the others have none. */
    suspend fun sounds(show: String, season: Int): List<HeardEpisode> {
        for (kind in SharedOpenings.Kind.entries) {
            val sounds = shared(show, kind) { it.sounds(season).isNotEmpty() }?.sounds(season).orEmpty()
            if (sounds.isNotEmpty()) return sounds
        }
        return emptyList()
    }

    /** The same of its other seasons, for a season that has none. */
    suspend fun sounds(show: String, otherSeasons: List<Int>): List<HeardEpisode> {
        for (kind in SharedOpenings.Kind.entries) {
            val shared = shared(show, kind) ?: continue
            OpeningSoundStore.ofOtherSeasons(otherSeasons, shared::sounds).let { if (it.isNotEmpty()) return it }
        }
        return emptyList()
    }

    /** How the recap of this very episode sounds in the releases viewers played, in any language: another dub simply doesn't match. */
    suspend fun recaps(show: String, season: Int, episode: Int): List<HeardEpisode> = SharedOpenings.Kind.entries.flatMap { kind ->
        if (shared(show, kind)?.recaps.orEmpty().none { it.season == season && it.episode == episode }) return@flatMap emptyList()
        val name = "$show-$season-$episode"
        kept("$name.${kind.folder}", "data/recaps/${kind.folder}/$name.json", { decode(it, RecapSounds()) }, { DAY })?.sounds.orEmpty().map { it.sound }
    }

    /** An anime's ready-made songs. */
    suspend fun songs(malId: Int): AnimeSongs? =
        kept("mal-$malId.sounds", "data/mal/$malId.json", { decode(it, AnimeSongs()) }, { DAY })

    private inline fun <reified T> decode(text: String, nothing: T): T = if (text.isEmpty()) nothing else OpeningJson.decodeFromString(text)

    /** From the cache while it is [fresh], else from GitHub; an old answer is better than none. */
    private suspend fun <T> kept(name: String, path: String, read: (String) -> T, fresh: (T) -> Long): T? =
        // The times and the season's openings are looked up at the same moment.
        asking.getOrPut(name) { Mutex() }.withLock {
            val file = File(folder, "$name.json")
            val old = runCatching { read(file.readText()) }.getOrNull()
            if (old != null && System.currentTimeMillis() - file.lastModified() in 0 until fresh(old)) return@withLock old
            try {
                // Nothing shared is an answer too.
                val text = fetch(path).orEmpty()
                read(text).also {
                    file.replaceText(text)
                    folder.prune(MOST_FILES)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                old
            }
        }

    companion object {
        private const val SITE = "https://raw.githubusercontent.com/david325345/nuvio-openings/main"
        private const val INBOX = "https://inbox.nuvio-openings.workers.dev/v1/contributions"
        private const val MINUTE = 60_000L
        private const val DAY = 24 * 60 * MINUTE
        private const val WEEK = 7 * DAY
        private const val MOST_FILES = 100
        private const val MOST_BYTES = 8L * 1024 * 1024

        /** The inbox takes no longer ones. */
        private const val MOST_CHARACTERS = 65_536

        private fun download(client: OkHttpClient, path: String): String? =
            client.newCall(Request.Builder().url("$SITE/$path").build()).execute().use { response ->
                when {
                    response.code == 404 -> null
                    !response.isSuccessful || (response.body?.contentLength() ?: 0) > MOST_BYTES -> throw IOException("HTTP ${response.code}")
                    else -> response.body?.string()
                }
            }

        /** To the inbox the database is filled from. [sender] is a random number that tells nothing about the viewer. */
        fun send(client: OkHttpClient, finding: String, sender: String): OpeningOutbox.Answer {
            if (finding.length > MOST_CHARACTERS) return OpeningOutbox.Answer.REFUSED
            val request = Request.Builder().url(INBOX).header("X-Nuvio-Sender", sender)
                .post(finding.toRequestBody("application/json".toMediaType())).build()
            val code = runCatching { client.newCall(request).execute().use { it.code } }.getOrNull()
            return when (code) {
                in 200..299 -> OpeningOutbox.Answer.ACCEPTED
                400, 413 -> OpeningOutbox.Answer.REFUSED
                // Also 429, enough for one day.
                else -> OpeningOutbox.Answer.NOT_NOW
            }
        }
    }
}

/** Where the opening and the ending are in the files played here, so that they are marked from the start the next time. */
internal class OpeningFiles(private val folder: File) {
    fun of(show: String): SharedOpenings =
        runCatching { OpeningJson.decodeFromString<SharedOpenings>(file(show).readText()) }.getOrDefault(SharedOpenings())

    fun keep(new: SharedOpenings.File, show: String) {
        file(show).replaceText(OpeningJson.encodeToString(of(show).keeping(new, MOST_FILES)))
        folder.prune(MOST_SHOWS)
    }

    private fun file(show: String) = File(folder, sha256(show).take(24) + ".json")

    private companion object {
        const val MOST_FILES = 500
        const val MOST_SHOWS = 200
    }
}
