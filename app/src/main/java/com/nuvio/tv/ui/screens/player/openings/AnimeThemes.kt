@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.nuvio.tv.ui.screens.player.openings

import androidx.media3.common.Format
import androidx.media3.extractor.ogg.OggExtractor
import com.nuvio.tv.BuildConfig
import com.nuvio.tv.themeprint.SoundPrint
import com.nuvio.tv.themeprint.Themeprint
import com.nuvio.tv.ui.screens.player.audiosync.AudioSampleSink
import com.nuvio.tv.ui.screens.player.audiosync.AudioSyncDecoder
import java.io.File
import java.io.IOException
import kotlin.io.encoding.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * The songs AnimeThemes.moe has and the shared database doesn't yet: the database takes a new season's over once a
 * week. Only those the episode needs are downloaded, once, and nothing but their fingerprints is kept, on this device.
 */
internal class AnimeThemes(
    private val folder: File,
    /** AnimeThemes' answer about an anime by its MyAnimeList number. Throws when it can't be asked. */
    private val ask: (malId: Int) -> String,
    /** The fingerprint of the song there; null when it can't be made. */
    private val listenTo: suspend (link: String) -> AnimeSongs.Sound?,
) {
    constructor(folder: File, client: OkHttpClient) : this(folder, { ask(client, it) }, { link -> fingerprint(download(client, link)) })

    /** [sounds] are those made here, by AnimeThemes' number. */
    @Serializable
    private data class Kept(val asked: Long = 0, val anime: AnimeSongs.Anime = AnimeSongs.Anime(), val sounds: Map<String, AnimeSongs.Sound> = emptyMap())

    @Serializable
    private data class Reply(val data: Found) {
        @Serializable
        data class Found(val filterAnimeByExternalSite: List<AnimeSongs.Anime>)
    }

    private val asking = Mutex()

    /** The anime's songs with what the database has [ready], and the ones of [type] the episode still lacks. */
    suspend fun songs(malId: Int, episode: Int, type: String, ready: AnimeSongs?): AnimeSongs? = asking.withLock {
        var kept = load(malId)
        if (ready?.anime?.plays(episode) != true && kept?.isFresh(episode) != true) {
            newList(malId)?.let { list -> kept = Kept(System.currentTimeMillis(), list, kept?.sounds.orEmpty()).also { save(malId, it) } }
        }
        var songs = merged(ready, kept, episode) ?: return@withLock null
        for (audio in songs.missing(type, episode)) {
            val link = audio.link?.takeIf(::isTheirs) ?: continue
            if ((audio.size ?: 0) > MOST_BYTES) continue
            val sound = attempt { listenTo(link) } ?: continue
            kept = (kept ?: Kept()).let { it.copy(sounds = it.sounds + ("${audio.id}" to sound)) }.also { save(malId, it) }
            songs = songs.copy(sounds = songs.sounds + ("${audio.id}" to sound))
        }
        songs
    }

    /** The same without asking anybody. */
    fun known(malId: Int, episode: Int, ready: AnimeSongs?): AnimeSongs? = merged(ready, load(malId), episode)

    private fun merged(ready: AnimeSongs?, kept: Kept?, episode: Int): AnimeSongs? {
        if (kept == null) return ready
        val list = ready?.anime?.takeIf { it.plays(episode) || kept.anime.themes.isEmpty() } ?: kept.anime
        return AnimeSongs(list, kept.sounds + ready?.sounds.orEmpty())
    }

    /** A season's second opening is listed a few days after it first plays. */
    private fun Kept.isFresh(episode: Int): Boolean {
        val age = System.currentTimeMillis() - asked
        return age in 0 until if (anime.plays(episode)) WEEK else HALF_A_DAY
    }

    private suspend fun newList(malId: Int): AnimeSongs.Anime? = attempt {
        AnimeSongs.Anime(OpeningJson.decodeFromString<Reply>(ask(malId)).data.filterAnimeByExternalSite.flatMap { it.themes })
    }

    private inline fun <T> attempt(work: () -> T): T? = try {
        work()
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        null
    }

    private fun isTheirs(link: String) = link.toHttpUrlOrNull()?.let { it.isHttps && it.host.endsWith(".animethemes.moe") } == true

    private fun file(malId: Int) = File(folder, "$malId.json")

    private fun load(malId: Int): Kept? = runCatching { OpeningJson.decodeFromString<Kept>(file(malId).readText()) }.getOrNull()

    private fun save(malId: Int, kept: Kept) {
        file(malId).replaceText(OpeningJson.encodeToString(kept))
        folder.prune(MOST_ANIME)
    }

    companion object {
        private const val SITE = "https://graphql.animethemes.moe/"
        private const val QUESTION =
            "query(\$id:[Int!]){filterAnimeByExternalSite(site:MAL,id:\$id){themes{type group{name} entries{episodes videos{nodes{audio{id link size}}}}}}}"
        private const val HALF_A_DAY = 12 * 3_600_000L
        private const val WEEK = 14 * HALF_A_DAY
        private const val MOST_ANIME = 100
        private const val MOST_BYTES = 12L * 1024 * 1024
        private const val LONGEST_DECODING_MS = 60_000L

        private fun ask(client: OkHttpClient, malId: Int): String {
            val question = """{"query":"$QUESTION","variables":{"id":[$malId]}}"""
            return String(fetch(client, Request.Builder().url(SITE).post(question.toRequestBody("application/json".toMediaType()))))
        }

        private fun download(client: OkHttpClient, link: String): ByteArray = fetch(client, Request.Builder().url(link))

        private fun fetch(client: OkHttpClient, request: Request.Builder): ByteArray =
            client.newCall(request.header("User-Agent", "NuvioPlusIPTV/${BuildConfig.VERSION_NAME}").build()).execute().use { response ->
                val body = response.body
                if (!response.isSuccessful || body == null || body.contentLength() > MOST_BYTES) throw IOException("HTTP ${response.code}")
                body.bytes()
            }

        /** The fingerprint of a whole song, an Ogg file. */
        suspend fun fingerprint(song: ByteArray): AnimeSongs.Sound? {
            val print = SoundPrint.create() ?: return null
            var seconds = 0.0
            val resampler = SoundResampler { samples, count, _ ->
                print.hear(samples, 0, count)
                seconds += count.toDouble() / Themeprint.SAMPLE_RATE
            }
            val decoder = AudioSyncDecoder(resampler, resampler, favoursSpeech = false)
            val made = CompletableDeferred<AnimeSongs.Sound?>()
            try {
                readSound(song.inputStream(), OggExtractor(), object : AudioSampleSink {
                    private var offered = 0
                    override fun wantsSamples(format: Format) = true
                    override fun onDiscontinuity() = Unit
                    override fun onSample(format: Format, timeUs: Long, data: ByteArray, offset: Int, size: Int) {
                        decoder.offer(format, timeUs, data, offset, size)
                        // It drops what it can't keep up with.
                        if (++offered % 100 == 0) decoder.awaitDrained(LONGEST_DECODING_MS)
                    }
                })
                decoder.afterwards {
                    made.complete(print.cut(0.0, seconds)?.let { AnimeSongs.Sound(seconds, Base64.encode(it)) })
                    print.close()
                }
                return withTimeoutOrNull(LONGEST_DECODING_MS) { made.await() }
            } finally {
                decoder.release()
            }
        }
    }
}
