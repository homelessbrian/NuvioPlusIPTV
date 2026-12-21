package com.nuvio.tv.livetv.sports

import android.util.AtomicFile
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.security.MessageDigest
import java.security.DigestOutputStream
import java.io.OutputStream

/**
 * Persist the My Sports layout as indices only. The repository remains the sole source of
 * game data, including score delay, playlist visibility, team names and current permissions.
 */
internal class SportsRowSnapshot(private val directory: File,
    /** The "Live & Upcoming" row title in the language on screen. */
    private val liveUpcomingTitle: () -> String = { "Live & Upcoming" }) {
    private val hour = 3_600_000L
    private val day = 24 * hour
    private var lastWrite = -1L
    private var lastProfile = -1

    private fun file(profile: Int) = AtomicFile(File(directory, "sports-rows-v1-$profile"))

    // Keep the time gates in sync with SportsRows.buildVisible. A changed order, game state,
    // selection or time window requires a fresh layout even when the IDs are unchanged.
    private fun signature(input: SportsPageInputs): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        val sink = object : OutputStream() {
            override fun write(b: Int) {}
            override fun write(b: ByteArray, off: Int, len: Int) {}
        }
        val now = input.now
        DataOutputStream(DigestOutputStream(sink, digest).buffered()).use { out ->
            out.writeInt(input.profile)
            out.writeLong(SportsRows.endOfDay(now))
            out.writeUTF(input.follows.toJson())
            out.writeUTF(input.settings.toJson())
            for (game in input.known) {
                out.writeUTF(game.id)
                out.writeUTF(game.leagueId)
                out.writeUTF(game.state.name)
                out.writeUTF(game.source.name)
                out.writeUTF(game.word.orEmpty())
                out.writeUTF(game.home?.team?.id.orEmpty())
                out.writeUTF(game.away?.team?.id.orEmpty())
                out.writeBoolean(game.hasTime)
                out.writeLong(game.startMs)
                val age = now - game.startMs
                out.writeInt(when {
                    age < -8 * day -> 0
                    age <= 0 -> 1
                    age <= hour -> 2
                    age <= 3 * hour -> 3
                    age <= 7 * day -> 4
                    age <= SportsRepository.LEAGUE_BACK_DAYS * day -> 5
                    age <= SportsRepository.SEASON_MONTHS * 31 * day -> 6
                    else -> 7
                })
            }
        }
        return digest.digest()
    }

    fun read(input: SportsPageInputs): MyTeamsPage? = runCatching {
        val cache = file(input.profile)
        if (!cache.baseFile.isFile || cache.baseFile.length() > 262144) return null
        DataInputStream(cache.openRead().buffered()).use { stream ->
            if (input.now - stream.readLong() !in 0L..hour) return null
            val key = ByteArray(32)
            stream.readFully(key)
            if (!key.contentEquals(signature(input))) return null
            fun games(): List<SportsEvent> {
                val size = stream.readInt()
                require(size in 0..input.known.size)
                return List(size) { input.known[stream.readInt()] }
            }
            val heroes = games()
            val count = stream.readInt()
            require(count in 1..256)
            val rows = List(count) {
                val id = stream.readUTF()
                val kind = SportsRow.Kind.valueOf(stream.readUTF())
                val start = stream.readInt()
                val events = games()
                require(start in 0..events.lastIndex.coerceAtLeast(0))
                val team = input.follows.teams.firstOrNull { "t:${it.key}" == id }
                val league = if (kind == SportsRow.Kind.LEAGUE) SportsCatalog.league(id.removePrefix("l:")) else null
                val title = when (kind) {
                    SportsRow.Kind.UPCOMING -> liveUpcomingTitle()
                    SportsRow.Kind.LEAGUE -> requireNotNull(league).name
                    SportsRow.Kind.TEAM -> requireNotNull(team).name
                    SportsRow.Kind.WORD -> "“${id.removePrefix("w:")}”"
                }
                SportsRow(id, title, kind, team, league, events, start)
            }
            require(stream.read() == -1)
            MyTeamsPage(heroes, rows)
        }
    }.getOrNull()

    fun write(input: SportsPageInputs, page: MyTeamsPage) {
        if (page.rows.size !in 1..256 || input.known.isEmpty()) return
        if (lastProfile == input.profile && input.now - lastWrite in 0L until 60_000L) return
        runCatching {
            val indices = input.known.withIndex().associate { it.value.id to it.index }
            if (indices.size != input.known.size) return
            val key = signature(input)
            val cache = file(input.profile)
            val raw = cache.startWrite()
            try {
                val out = DataOutputStream(raw.buffered())
                fun games(events: List<SportsEvent>) {
                    out.writeInt(events.size)
                    events.forEach { out.writeInt(indices.getValue(it.id)) }
                }
                out.writeLong(input.now)
                out.write(key)
                games(page.heroes)
                out.writeInt(page.rows.size)
                for (row in page.rows) {
                    out.writeUTF(row.key)
                    out.writeUTF(row.kind.name)
                    out.writeInt(row.startIndex)
                    games(row.events)
                }
                out.flush()
                cache.finishWrite(raw)
                lastProfile = input.profile
                lastWrite = input.now
            } catch (failure: Exception) {
                cache.failWrite(raw)
                throw failure
            }
        }
    }
}
