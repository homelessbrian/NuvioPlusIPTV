package com.nuvio.tv.livetv.player

import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/**
 * Saving an HLS (m3u8) channel's pieces to a folder, shared by the pause buffer and recordings.
 *
 *  - Live channels start at the newest pieces (about [Track.saveNew]'s lead), the way players
 *    do, not at the start of the channel's look-back window (some channels list an hour or more,
 *    which took so long to save that the pause buffer gave up).
 *  - Channels that send their sound as a separate stream (ARD, ZDF…) get that saved too, with a
 *    small local master playlist joining picture and sound.
 *  - The channel's own break marks (#EXT-X-DISCONTINUITY, e.g. around ads) are kept.
 */
internal object HlsPieces {

    const val COMMERCIAL_TAG = "#NUVIO-COMMERCIAL"

    /** The part of a file a piece is (#EXT-X-BYTERANGE). */
    data class ByteRange(val offset: Long, val length: Long)

    data class Piece(
        val seq: Long, val dur: Double, val uri: String, val disc: Boolean, val commercial: Boolean = false,
        val range: ByteRange? = null
    )

    data class Media(
        val target: Int,
        val pieces: List<Piece>,
        val mapUri: String?,
        val ended: Boolean,
        val encrypted: Boolean,
        val mapRange: ByteRange? = null
    )

    /** The variant picked from a master playlist, and its separate sound stream (if any). */
    data class Choice(
        val videoUrl: String,
        val audioUrl: String?,
        val audioLanguage: String?,
        /** BANDWIDTH / CODECS / RESOLUTION / FRAME-RATE of the variant, for the local master. */
        val streamAttrs: String
    )

    private val MEDIA_SEQ = Regex("""#EXT-X-MEDIA-SEQUENCE:(\d+)""")
    private val TARGET = Regex("""#EXT-X-TARGETDURATION:(\d+)""")
    private val MAP = Regex("""#EXT-X-MAP:.*?URI="([^"]+)"""")

    fun isMaster(text: String): Boolean = text.contains("#EXT-X-STREAM-INF")

    /**
     * Watches the start of one answer to a link read as TS. Some providers answer a ".ts" link with
     * a playlist, so the answer decides, not the address: a playlist starts "#EXTM3U" and a
     * transport stream can't. It only looks at bytes being read anyway, so it costs no request.
     */
    class AnswerStart {
        private var matched = 0
        private var bom = 0
        private var decided = false

        /** True once, for the read that completes "#EXTM3U" at the very start of the answer. */
        fun isPlaylist(buffer: ByteArray, offset: Int, length: Int): Boolean {
            var i = offset
            while (!decided && i < offset + length) {
                val b = buffer[i++]
                when {
                    matched == 0 && bom < BOM.size && b == BOM[bom] -> bom++
                    b == HEADER[matched] -> if (++matched == HEADER.size) { decided = true; return true }
                    else -> decided = true
                }
            }
            return false
        }
    }

    private val HEADER = "#EXTM3U".toByteArray(Charsets.US_ASCII)
    private val BOM = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())

    fun parseMedia(text: String, fallbackTarget: Int = 6, recordCommercialCues: Boolean = false): Media {
        var seq = MEDIA_SEQ.find(text)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
        val target = TARGET.find(text)?.groupValues?.get(1)?.toIntOrNull() ?: fallbackTarget
        val out = ArrayList<Piece>()
        var dur = target.toDouble()
        var disc = false
        var encrypted = false
        var breakRemaining = 0.0
        var unboundedCueStart = -1
        var byteRange: String? = null
        for (raw in text.lines()) {
            val l = raw.trim()
            when {
                l.startsWith("#EXTINF:") -> dur = l.removePrefix("#EXTINF:").substringBefore(',').trim().toDoubleOrNull() ?: target.toDouble()
                recordCommercialCues && l == "#EXT-X-CUE-IN" -> {
                    // Some feeds omit the duration. A matching IN confirms the intervening pieces.
                    if (unboundedCueStart >= 0) {
                        for (i in unboundedCueStart until out.size) out[i] = out[i].copy(commercial = true)
                    }
                    unboundedCueStart = -1
                    breakRemaining = 0.0
                }
                recordCommercialCues && (l == "#EXT-X-CUE-OUT" || l.startsWith("#EXT-X-CUE-OUT:")) -> {
                    val seconds = l.substringAfter(':', "").removePrefix("DURATION=").substringBefore(',').toDoubleOrNull()
                    breakRemaining = seconds?.takeIf { it.isFinite() && it > 0 } ?: 0.0
                    unboundedCueStart = if (breakRemaining == 0.0) out.size else -1
                }
                recordCommercialCues && l.startsWith("#EXT-X-CUE-OUT-CONT:") -> {
                    // Providers use either elapsed/duration or ElapsedTime=...,Duration=....
                    val fields = l.substringAfter(':')
                    val elapsed = (attr(l, "ElapsedTime") ?: fields.substringBefore('/')).toDoubleOrNull()
                    val total = (attr(l, "Duration") ?: fields.substringAfter('/', "")).toDoubleOrNull()
                    if (elapsed != null && total != null && elapsed.isFinite() && total.isFinite() && elapsed >= 0) {
                        breakRemaining = (total - elapsed).coerceAtLeast(0.0)
                        unboundedCueStart = -1
                    }
                }
                l == "#EXT-X-DISCONTINUITY" -> disc = true
                l.startsWith("#EXT-X-BYTERANGE:") -> byteRange = l.substringAfter(':')
                l.startsWith("#EXT-X-KEY") -> if (!l.contains("METHOD=NONE")) encrypted = true
                l.isNotEmpty() && !l.startsWith("#") -> {
                    val commercial = breakRemaining > 0 && dur > 0 && dur <= breakRemaining + 0.001
                    // Without an offset, a range carries on from the previous one of the same file.
                    val previous = out.lastOrNull()?.takeIf { it.uri == l }?.range
                    val range = byteRange?.let { byteRange(it, previous?.let { p -> p.offset + p.length } ?: 0L) }
                    byteRange = null
                    out += Piece(seq, dur, l, disc, commercial, range)
                    if (breakRemaining > 0) breakRemaining = (breakRemaining - dur).coerceAtLeast(0.0)
                    seq++
                    disc = false
                    dur = target.toDouble()
                }
            }
        }
        return Media(
            target = target,
            pieces = out,
            mapUri = MAP.find(text)?.groupValues?.get(1),
            ended = text.contains("#EXT-X-ENDLIST"),
            encrypted = encrypted,
            mapRange = text.lineSequence().firstOrNull { it.trim().startsWith("#EXT-X-MAP:") }
                ?.let { attr(it.trim(), "BYTERANGE") }?.let { byteRange(it, 0L) }
        )
    }

    /** "length[@offset]", as in #EXT-X-BYTERANGE and #EXT-X-MAP. */
    private fun byteRange(value: String, nextOffset: Long): ByteRange? {
        val length = value.substringBefore('@').trim().toLongOrNull()?.takeIf { it > 0 } ?: return null
        val offset = if ('@' in value) value.substringAfter('@').trim().toLongOrNull() ?: return null else nextOffset
        return ByteRange(offset, length)
    }

    private fun attr(line: String, name: String): String? =
        Regex("""(?:^|[,:])$name=("([^"]*)"|[^,]*)""").find(line)?.let { m -> m.groupValues[2].ifEmpty { m.groupValues[1] } }?.takeIf { it.isNotEmpty() }

    private fun iso3(lang: String?): String? =
        lang?.substringBefore('-')?.substringBefore('_')?.lowercase()?.takeIf { it.isNotBlank() }
            ?.let { runCatching { Locale(it).isO3Language }.getOrNull() ?: it }

    /** The quality the player was showing (its bitrate and picture height; 0 when unknown). */
    data class Watching(val bitrate: Int, val height: Int)

    private class Variant(val bw: Long, val uri: String, val line: String, val height: Int)

    /**
     * Picks a variant of a master playlist and, if its sound comes separately, the sound stream:
     * [language] if offered, else the channel's default, else the first.
     *
     * With [watching], the quality the player was showing, so the saved copy never asks more of
     * the connection than playing did (saving the top quality could fall behind on slower
     * internet). Without it (or when nothing matches), the best quality, as before.
     */
    fun pick(masterUrl: String, text: String, language: String?, watching: Watching? = null): Choice? {
        val lines = text.lines().map { it.trim() }
        val variants = ArrayList<Variant>()
        lines.forEachIndexed { i, l ->
            if (l.startsWith("#EXT-X-STREAM-INF")) {
                val uri = lines.drop(i + 1).firstOrNull { it.isNotBlank() && !it.startsWith("#") } ?: return@forEachIndexed
                val height = attr(l, "RESOLUTION")?.substringAfter('x', "")?.toIntOrNull() ?: 0
                variants += Variant(attr(l, "BANDWIDTH")?.toLongOrNull() ?: 0L, uri, l, height)
            }
        }
        if (variants.isEmpty()) return null
        // Ties go to the last one listed, as before.
        fun top(list: List<Variant>) = list.reduce { a, b -> if (b.bw >= a.bw) b else a }
        val chosen = watching?.let { w ->
            when {
                w.bitrate > 0 -> variants.lastOrNull { it.bw == w.bitrate.toLong() }
                    ?: variants.filter { it.bw in 1..(w.bitrate.toLong() * 21 / 20) }.takeIf { it.isNotEmpty() }?.let(::top)
                    ?: variants.filter { it.bw > 0 }.minByOrNull { it.bw }
                w.height > 0 -> variants.filter { it.height in 1..w.height }.takeIf { it.isNotEmpty() }?.let(::top)
                else -> null
            }
        } ?: top(variants)
        val best = chosen.bw
        val bestLine = chosen.line
        val video = resolve(masterUrl, chosen.uri)
        val attrs = buildList {
            add("BANDWIDTH=${best.coerceAtLeast(1)}")
            attr(bestLine, "CODECS")?.let { add("CODECS=\"$it\"") }
            attr(bestLine, "RESOLUTION")?.let { add("RESOLUTION=$it") }
            attr(bestLine, "FRAME-RATE")?.let { add("FRAME-RATE=$it") }
        }.joinToString(",")
        val group = attr(bestLine, "AUDIO") ?: return Choice(video, null, null, attrs)
        val renditions = lines.filter {
            it.startsWith("#EXT-X-MEDIA:") && attr(it, "TYPE") == "AUDIO" && attr(it, "GROUP-ID") == group
        }
        val want = iso3(language)
        val chosenAudio = renditions.firstOrNull { want != null && iso3(attr(it, "LANGUAGE")) == want }
            ?: renditions.firstOrNull { attr(it, "DEFAULT") == "YES" }
            ?: renditions.firstOrNull()
            ?: return Choice(video, null, null, attrs)
        // No URI: that sound is inside the picture's pieces already.
        val audio = attr(chosenAudio, "URI")?.let { resolve(masterUrl, it) }
        return Choice(video, audio, attr(chosenAudio, "LANGUAGE"), attrs)
    }

    /** Index in [pieces] to start from so about [leadMs] up to the newest piece is saved (at least one piece). */
    fun startIndex(pieces: List<Piece>, leadMs: Long): Int {
        if (pieces.isEmpty()) return 0
        var acc = 0.0
        var i = pieces.size
        while (i > 0 && acc * 1000 < leadMs) { i--; acc += pieces[i].dur }
        return i.coerceIn(0, pieces.size - 1)
    }

    /** Where the sound stream starts, to line up with where the picture started. */
    fun matchingStart(audio: List<Piece>, video: Track): Int {
        val first = video.firstSource ?: return 0
        if (audio.isEmpty()) return 0
        // Most packagers number sound and picture pieces alike.
        if (video.lastSourceSeq == audio.last().seq) audio.indexOfFirst { it.seq == first.seq }.takeIf { it >= 0 }?.let { return it }
        return startIndex(audio, (video.sourceLeadSec * 1000).toLong())
    }

    fun resolve(base: String, ref: String): String = runCatching { URL(URL(base), ref).toString() }.getOrDefault(ref)

    /** A local master playlist joining the saved picture and sound playlists. */
    fun writeMaster(file: File, choice: Choice, videoName: String, audioName: String) {
        val lang = choice.audioLanguage?.let { ",LANGUAGE=\"$it\"" } ?: ""
        val text = "#EXTM3U\n#EXT-X-VERSION:6\n" +
            "#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"aud\",NAME=\"Audio\"$lang,DEFAULT=YES,AUTOSELECT=YES,URI=\"$audioName\"\n" +
            "#EXT-X-STREAM-INF:${choice.streamAttrs},AUDIO=\"aud\"\n$videoName\n"
        writeAtomically(file, text)
    }

    /**
     * A master with the picture only, for a recording whose separate sound track has no piece
     * yet. The codec list is left out (it names the sound's codec too, for a track that isn't
     * there); the player reads the codecs from the pieces.
     */
    fun writeVideoMaster(file: File, choice: Choice, videoName: String) {
        val attrs = choice.streamAttrs.replace(Regex(""",?CODECS="[^"]*""""), "").trim(',')
        writeAtomically(file, "#EXTM3U\n#EXT-X-VERSION:6\n#EXT-X-STREAM-INF:$attrs\n$videoName\n")
    }

    /** Seconds saved in a local playlist (for a master: in its picture playlist). */
    fun savedSec(playlist: File): Double = runCatching {
        var text = playlist.readText()
        if (isMaster(text)) {
            val name = text.lines().map { it.trim() }.firstOrNull { it.isNotEmpty() && !it.startsWith("#") } ?: return@runCatching 0.0
            text = File(playlist.parentFile, name).readText()
        }
        text.lines().filter { it.startsWith("#EXTINF:") }
            .sumOf { it.removePrefix("#EXTINF:").substringBefore(',').toDoubleOrNull() ?: 0.0 }
    }.getOrDefault(0.0)

    /** The playlists in a local master that hold pieces (just [playlist] if it isn't a master). */
    fun mediaPlaylists(playlist: File): List<File> = runCatching {
        val text = playlist.readText()
        if (!isMaster(text)) return@runCatching listOf(playlist)
        val names = text.lines().map { it.trim() }.mapNotNull { l ->
            when {
                l.startsWith("#EXT-X-MEDIA:") -> attr(l, "URI")
                l.isNotEmpty() && !l.startsWith("#") -> l
                else -> null
            }
        }
        names.map { File(playlist.parentFile, it) }.filter { it.isFile }
    }.getOrDefault(listOf(playlist))

    fun writeAtomically(file: File, text: String) {
        LivePlaylistWriter.write(file) { it.write(text) }
    }

    /** One playlist being saved: the picture (with or without sound) or a separate sound stream. */
    class Track(
        var url: String,
        private val dir: File,
        /** Put before every file name ("v", "a"; "" for a single playlist). */
        private val prefix: String,
        private val headers: Map<String, String>,
        private val connect: (String, Map<String, String>) -> HttpURLConnection
    ) {
        // Only the recording's picture track keeps ad cues. Pause buffers retain their usual manifest.
        var recordCommercialCues = false

        data class Saved(val dur: Double, val name: String, val disc: Boolean, val commercial: Boolean = false) {
            internal val playlistEntry = (if (commercial) COMMERCIAL_TAG + "\n" else "") +
                LivePlaylistWriter.entry(dur, name, disc)
        }

        private val savedPieces = ArrayList<Saved>()
        val saved: List<Saved> get() = savedPieces
        private var retainedSec = 0.0
        var target = 6
            private set
        private var lastSeq = -1L
        private var mapLine: String? = null
        private var named = 0L
        private var removed = 0L
        private var discSeq = 0L
        private var gap = false

        /** The provider's first piece this track saved from (after a start or a restart), and how much was listed from it to the newest. */
        var firstSource: Piece? = null
            private set
        var sourceLeadSec = 0.0
            private set
        var lastSourceSeq = -1L
            private set

        val totalSec: Double get() = retainedSec

        /** Checked while a piece downloads: true stops it part way (a long piece can take minutes). */
        var stopNow: () -> Boolean = { false }
        /** When [stopNow] cuts a piece: true keeps what came in (stopped by hand), false drops it. */
        var keepCut: () -> Boolean = { false }
        /** Called before each piece is downloaded (may wait, e.g. for a recording's copy to catch up). */
        var beforePiece: () -> Unit = {}

        fun fetch(): Media {
            // Use the owned connector for manifests as well as pieces (VPN/session policy).
            val connection = connect(url, headers)
            try {
                val text = connection.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
                url = connection.url.toString()
                return HlsPieces.parseMedia(text, target, recordCommercialCues).also { target = it.target }
            } finally { connection.disconnect() }
        }

        /** After a lost connection on a live channel: start again at the newest pieces, with a break mark. */
        fun restart() {
            lastSeq = -1L
            gap = saved.isNotEmpty()
        }

        /** Marks a break before the next piece (a lost connection while saving a whole show). */
        fun markGap() { gap = saved.isNotEmpty() }

        /**
         * Saves the pieces in [m] not saved yet. The first time (and after [restart]) it starts
         * at [startAt]'s index. Returns the seconds added.
         */
        fun saveNew(
            m: Media,
            /** Tries per piece (a catch-up save can't come back for a piece it missed). */
            tries: Int = 1,
            /** After each piece saved (a long catch-up list shows progress as it goes). */
            onPiece: (() -> Unit)? = null,
            startAt: (Media) -> Int
        ): Double {
            if (mapLine == null && m.mapUri != null) {
                val init = "${prefix}init.mp4"
                var got: Double? = null
                for (t in 1..tries.coerceAtLeast(1)) {
                    got = download(HlsPieces.resolve(url, m.mapUri), File(dir, init), m.mapRange)
                    if (got == 1.0 || stopNow()) break
                    if (t < tries) Thread.sleep(1_000L * t)
                }
                // Without its start piece nothing saved after it can play: save nothing yet and
                // try again on the next check of the channel's list.
                if (got != 1.0) { runCatching { File(dir, init).delete() }; return 0.0 }
                mapLine = "#EXT-X-MAP:URI=\"$init\""
            }
            if (m.pieces.isEmpty()) return 0.0
            lastSourceSeq = m.pieces.last().seq
            // The channel started its numbering again: carry on from its newest pieces.
            if (lastSeq >= 0 && m.pieces.last().seq < lastSeq) restart()
            val from = if (lastSeq < 0) startAt(m).coerceIn(0, m.pieces.size - 1) else 0
            if (lastSeq < 0) {
                firstSource = m.pieces[from]
                sourceLeadSec = m.pieces.drop(from).sumOf { it.dur }
            }
            var added = 0.0
            for (i in from until m.pieces.size) {
                if (stopNow()) break
                val p = m.pieces[i]
                if (p.seq <= lastSeq) continue
                beforePiece()
                if (stopNow()) break
                val name = "${prefix}seg$named.${if (mapLine != null) "m4s" else "ts"}"
                // 1.0 = the whole piece; less = cut part way by a stop (its share of the length).
                var got: Double? = null
                for (t in 1..tries.coerceAtLeast(1)) {
                    got = download(HlsPieces.resolve(url, p.uri), File(dir, name), p.range)
                    if (got != null || stopNow()) break
                    Thread.sleep(1_000L * t)
                }
                if (got == null) continue
                val dur = p.dur * got
                savedPieces += Saved(dur, name, saved.isNotEmpty() && (gap || (p.disc && i > from)), recordCommercialCues && p.commercial)
                retainedSec += dur
                gap = false
                named++
                lastSeq = p.seq
                added += dur
                onPiece?.invoke()
                if (got < 1.0) break
            }
            return added
        }

        /** Files of pieces [trim] dropped, deleted by [deleteDropped] once the playlist no longer lists them. */
        private val dropped = ArrayList<File>()

        /**
         * Deletes the pieces [trim] dropped. Call after [write]: a file deleted while the playlist
         * still listed it could be asked for by a player rewound to the oldest part.
         */
        fun deleteDropped() {
            dropped.forEach { runCatching { it.delete() } }
            dropped.clear()
        }

        /**
         * Drops the oldest pieces past [keepSec] (keeps at least 3). Returns the seconds dropped.
         * Their files go at [deleteDropped].
         */
        fun trim(keepSec: Double): Double {
            val originalSize = saved.size
            var total = totalSec
            var droppedSec = 0.0
            while (saved.size > 3 && total > keepSec) {
                val first = savedPieces.removeAt(0)
                removed++
                if (first.disc) discSeq++
                total -= first.dur
                droppedSec += first.dur
                this.dropped += File(dir, first.name)
            }
            // Keep the same summation order as a fresh fold after trimming, including boundaries.
            if (saved.size != originalSize) retainedSec = saved.sumOf { it.dur }
            return droppedSec
        }

        fun write(file: File, ended: Boolean) {
            if (saved.isEmpty()) return
            LivePlaylistWriter.write(file) { writer ->
                writer.append("#EXTM3U\n#EXT-X-VERSION:6\n#EXT-X-TARGETDURATION:").append((target + 1).toString()).append('\n')
                writer.append("#EXT-X-MEDIA-SEQUENCE:").append(removed.toString()).append('\n')
                if (discSeq > 0) writer.append("#EXT-X-DISCONTINUITY-SEQUENCE:").append(discSeq.toString()).append('\n')
                writer.append("#EXT-X-PLAYLIST-TYPE:EVENT\n")
                mapLine?.let { writer.append(it).append('\n') }
                saved.forEach { writer.write(it.playlistEntry) }
                if (ended) writer.append("#EXT-X-ENDLIST\n")
            }
        }

        /**
         * Downloads one piece. Returns 1.0 when it all came in, the share that came in when a stop
         * cut it and the cut part is kept, or null (failed, or cut and dropped).
         */
        private fun download(url: String, to: File, range: ByteRange? = null): Double? {
            val tmp = File(to.parentFile, to.name + ".part")
            return runCatching {
                val c = connect(url, if (range == null) headers
                    else headers + ("Range" to "bytes=${range.offset}-${range.offset + range.length - 1}"))
                val length = range?.length ?: c.contentLengthLong
                // A server that ignores Range sends the whole file (200): skip to the piece.
                var skip = if (range != null && c.responseCode != HttpURLConnection.HTTP_PARTIAL) range.offset else 0L
                var got = 0L
                var cut = false
                c.inputStream.use { input ->
                    tmp.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024)
                        while (range == null || got < range.length) {
                            if (stopNow()) { cut = true; break }
                            val wanted = when {
                                range == null -> buf.size.toLong()
                                skip > 0 -> skip
                                else -> range.length - got
                            }
                            val n = input.read(buf, 0, minOf(wanted, buf.size.toLong()).toInt())
                            if (n < 0) break
                            if (skip > 0) { skip -= n; continue }
                            out.write(buf, 0, n)
                            got += n
                        }
                    }
                }
                if (cut) runCatching { c.disconnect() }
                if (!cut && range != null && got < range.length) throw java.io.IOException("Incomplete byte range")
                val share = when {
                    !cut -> 1.0
                    got > 0 && length > 0 && keepCut() -> (got.toDouble() / length).coerceIn(0.01, 0.99)
                    else -> null
                }
                if (share == null) { tmp.delete(); null }
                else if (tmp.renameTo(to)) share else null
            }.getOrElse { tmp.delete(); null }
        }
    }
}
