package com.nuvio.tv.livetv.record

import android.content.Context
import android.graphics.Bitmap
import com.nuvio.tv.livetv.home.CardShape
import com.nuvio.tv.livetv.home.LauncherCards
import com.nuvio.tv.livetv.home.LauncherImages
import com.nuvio.tv.livetv.home.LiveTvLauncherRows
import com.nuvio.tv.livetv.home.gameCardSpec
import com.nuvio.tv.livetv.model.EpgProgram
import com.nuvio.tv.livetv.mui.CardStyle
import com.nuvio.tv.livetv.sports.GameOfShow
import com.nuvio.tv.livetv.sports.SportsEvent
import com.nuvio.tv.livetv.sports.SportsEventCodec
import com.nuvio.tv.livetv.sports.SportsLive
import com.nuvio.tv.livetv.sports.SportsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

/**
 * Which game a recording is, kept with it: the Sports pages only know games of the last days, a recording can stay for
 * months. Its card has both teams in the design picked in Sports settings and never the score.
 */
internal object RecordingGames {
    private fun prefs(context: Context) = context.getSharedPreferences("livetv_recording_games", Context.MODE_PRIVATE)
    private fun dir(context: Context) = File(context.filesDir, "recording_cards").apply { mkdirs() }
    private fun sha(text: String) = MessageDigest.getInstance("SHA-1").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }.take(20)

    /** The recording as the guide listed it. */
    private fun listing(r: LiveTvRecording): EpgProgram {
        val start = r.programStartMs.takeIf { it > 0 } ?: r.startedAtMs
        val stop = r.programStopMs.takeIf { it > start } ?: r.stopAtMs
        return EpgProgram(startMs = start, stopMs = stop, title = r.title, description = r.description, episode = r.episode)
    }

    private fun saved(context: Context, id: String): SportsEvent? =
        runCatching { prefs(context).getString(id, null)?.let(SportsEventCodec::decode)?.firstOrNull() }.getOrNull()

    /** The recording's game: the one kept, else found now (and kept). */
    fun gameOf(context: Context, repo: SportsRepository, r: LiveTvRecording): SportsEvent? {
        saved(context, r.id)?.let { return it }
        val found = find(repo, r.channelKey, listing(r)) ?: return null
        runCatching { prefs(context).edit().putString(r.id, SportsEventCodec.encode(listOf(found))).apply() }
        return found
    }

    fun find(repo: SportsRepository, channelKey: String?, p: EpgProgram): SportsEvent? =
        GameOfShow.find(channelKey, p, repo.known.value, repo.matches.value, SportsLive.cardByChannel.value, System.currentTimeMillis())

    /** Notes the games of [recs] (the latest ones) while the Sports pages still know them. */
    suspend fun keep(context: Context, repo: SportsRepository, recs: List<LiveTvRecording>) = withContext(Dispatchers.IO) {
        val have = prefs(context)
        recs.forEach { if (!have.contains(it.id)) runCatching { gameOf(context, repo, it) } }
    }

    /** The card of [ev] as a picture kept on the device, for the recording or schedule [id]. A new design replaces it. */
    suspend fun card(context: Context, repo: SportsRepository, id: String, ev: SportsEvent): String? = withContext(Dispatchers.IO) {
        runCatching {
            val style = CardStyle.of(repo.settings.value.cardDesign)
            val spec = gameCardSpec(context, ev, CardShape.TALL, null, use24h = false, hideScores = true, aired = true, style = style, card = LiveTvLauncherRows.keptCardColor(context))
            val mine = sha(id)
            val file = File(dir(context), mine + "_" + sha(LauncherCards.VERSION + spec.signature()) + ".png")
            if (!file.exists() || file.length() == 0L) {
                val picture = LauncherCards.draw(spec, CardShape.TALL) { LauncherImages.logo(context, it) }
                val part = File(file.parentFile, file.name + ".tmp")
                part.outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
                picture.recycle()
                if (!part.renameTo(file)) { part.copyTo(file, overwrite = true); part.delete() }
                dir(context).listFiles()?.forEach { if (it.name.startsWith(mine + "_") && it.name != file.name) it.delete() }
            }
            "file://" + file.absolutePath
        }.getOrNull()
    }

    fun forget(context: Context, id: String) {
        runCatching {
            prefs(context).edit().remove(id).apply()
            val mine = sha(id) + "_"
            dir(context).listFiles()?.forEach { if (it.name.startsWith(mine)) it.delete() }
        }
    }
}
