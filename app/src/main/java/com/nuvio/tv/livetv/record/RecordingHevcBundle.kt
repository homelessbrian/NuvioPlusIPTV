package com.nuvio.tv.livetv.record

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.Locale
import kotlin.math.ceil
import org.json.JSONArray
import org.json.JSONObject

/** Local recording transaction: publish a complete fMP4 playlist, then reclaim old media. */
internal object RecordingHevcBundle {
    private const val JOURNAL = "hevc-transaction.json"
    private const val OUTPUT = "recording.hevc.mp4"
    private const val MARGIN = 64L * 1024 * 1024
    private const val MAX_META = 1024L * 1024
    private const val MAX_SOURCE_FILES = 16
    data class Fingerprint(val name: String, val size: Long, val modified: Long)
    data class Source(val input: File, val id: String, val startedAt: Long, val bytes: Long, val playlistHash: String, val files: List<Fingerprint>)

    /** Uses an existing single joined file; otherwise stages byte-identical pieces incrementally. */
    fun prepare(dir: File, id: String, startedAt: Long, work: File, checkpoint: () -> Unit): Source {
        recover(dir)
        // Interrupted staging/export can occupy most of the drive. Reclaim it before budgeting.
        cleanupWork(dir, work, checkpoint)
        val raw = readMetadata(File(dir, "info.json"))
        checkRecording(JSONObject(raw), id, startedAt)
        val playlist = readMetadata(File(dir, "index.m3u8"))
        require(playlist.contains("#EXT-X-ENDLIST")) { "The recording is still being finalized" }
        require(!playlist.contains("#EXT-X-STREAM-INF") && !playlist.contains("#EXT-X-MEDIA") &&
            !playlist.contains("#EXT-X-KEY") && !playlist.contains("#EXT-X-BYTERANGE") && !playlist.contains("#EXT-X-DISCONTINUITY")) {
            "This recording needs its original playlist to preserve its tracks or timing"
        }
        require(!File(dir, JoinIndex.NAME).exists() || File(dir, JoinIndex.NAME).length() <= MAX_META) { "The recording's piece index is too large to convert safely" }
        val index = JoinIndex.read(dir)
        val files: List<File> = if (index?.mode == JoinIndex.Mode.JOIN) {
            require(JoinIndex.finished(dir) && index.files.isNotEmpty() && index.files.all { it.done && !it.onNetwork }) { "The recording is still being finalized" }
            index.files.sortedBy { it.no }.map { ownedFile(dir, it.path) }
        } else {
            val init = Regex("#EXT-X-MAP:URI=\"([^\"]+)\"").find(playlist)?.groupValues?.get(1)
            val names = playlist.lineSequence().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith('#') }.toList()
            require(names.isNotEmpty() && names.none { it.endsWith(".m3u8", true) }) { "The recording uses separate track playlists" }
            (listOfNotNull(init) + names).map { ownedFile(dir, it) }
        }
        require(files.size <= MAX_SOURCE_FILES) { "This recording has too many separate media files for safe HEVC conversion; the original is kept" }
        require(files.all { it.isFile && it.length() > 0L }) { "Some recording media is unavailable" }
        val snapshots = files.distinctBy { it.name }.map { Fingerprint(it.name, it.length(), it.lastModified()) }
        val bytes = files.fold(0L) { n, f -> Math.addExact(n, f.length()) }
        val needed = Math.addExact(Math.multiplyExact(bytes, if (files.size == 1) 1L else 2L), MARGIN)
        require(dir.totalSpace > 0 && dir.usableSpace >= needed) { "Not enough temporary free space for HEVC conversion" }
        require(work.parentFile?.canonicalFile == dir.canonicalFile && work.name == ".hevc-work" &&
            work.canonicalFile == File(dir.canonicalFile, ".hevc-work")) { "The conversion folder must stay inside this recording" }
        if (!work.mkdirs() && !work.isDirectory) throw IOException("The conversion folder could not be created")
        val input = if (files.size == 1) files.single() else File(work, "input.${if (files.first().extension == "mp4") "mp4" else "ts"}").also { staged ->
            FileOutputStream(staged).use { out ->
                val buffer = ByteArray(64 * 1024)
                for (file in files) file.inputStream().use { stream ->
                    while (true) {
                        checkpoint()
                        val n = stream.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                    }
                }
                out.fd.sync()
            }
        }
        return Source(input, id, startedAt, bytes, hash(playlist), snapshots)
    }

    /** Only the conversion's reserved regular temporary files may be removed, never arbitrary trees. */
    @android.annotation.SuppressLint("NewApi") // Work directories are only produced by the API 29+ converter.
    fun cleanupWork(dir: File, work: File, checkpoint: () -> Unit = {}) {
        val owner = dir.canonicalFile
        val reserved = File(owner, ".hevc-work")
        require(work.name == ".hevc-work" && work.parentFile?.canonicalFile == owner && work.canonicalFile == reserved) {
            "The conversion folder must stay inside this recording"
        }
        if (!work.exists()) return
        require(work.isDirectory && !java.nio.file.Files.isSymbolicLink(work.toPath())) { "The conversion work path is not an owned directory; it was kept" }
        val files = work.listFiles() ?: throw IOException("The conversion work folder could not be checked")
        val names = setOf("input.ts", "input.mp4", "output.mp4")
        require(files.size <= names.size && files.all { file ->
            file.name in names && file.isFile && !java.nio.file.Files.isSymbolicLink(file.toPath()) && file.canonicalFile == File(reserved, file.name)
        }) { "The conversion work folder contains unrelated files or links; it was kept" }
        // Validate the entire listing first, so encountering an unrelated file cannot partially clean it.
        for (file in files) {
            checkpoint()
            if (!file.delete()) throw IOException("Interrupted conversion media could not be removed")
        }
        checkpoint()
        if (!work.delete()) throw IOException("The conversion work folder could not be removed")
    }

    /** Caller serializes this short commit with playback, delete, move and recorder publication. */
    fun commit(dir: File, source: Source, output: File, durationMs: Long, replace: (File, File) -> Unit = ::replace) {
        require(source.files.size in 1..MAX_SOURCE_FILES) { "This recording has too many separate media files for safe HEVC conversion; the original is kept" }
        require(output.isFile && output.length() in 1 until source.bytes) { "The converted file does not save space" }
        checkRecording(JSONObject(readMetadata(File(dir, "info.json"))), source.id, source.startedAt)
        require(hash(readMetadata(File(dir, "index.m3u8"))) == source.playlistHash && unchanged(dir, source.files)) { "The recording changed during conversion" }
        val final = File(dir, OUTPUT)
        require(!final.exists() && !File(dir, JOURNAL).exists()) { "An earlier conversion needs recovery first" }
        val playlist = fragments(output, durationMs).playlist(OUTPUT)
        RandomAccessFile(output, "rw").use { it.fd.sync() }
        val journal = JSONObject().put("version", 1).put("id", source.id).put("startedAt", source.startedAt)
            .put("oldHash", source.playlistHash).put("newHash", hash(playlist)).put("output", OUTPUT)
            .put("oldPlaylist", readMetadata(File(dir, "index.m3u8")))
            .put("oldIndex", File(dir, JoinIndex.NAME).takeIf { it.isFile }?.let { readMetadata(it) } ?: "")
            .put("outputBytes", output.length()).put("oldFiles", JSONArray(source.files.map { f ->
                JSONObject().put("name", f.name).put("size", f.size).put("modified", f.modified)
            }))
        atomicText(File(dir, JOURNAL), journal.toString(), replace)
        // All failure paths before the playlist switch retain a playable original.
        replace(output, final)
        atomicText(File(dir, "index.m3u8"), playlist, replace)
        // The journal makes an interrupted cleanup recoverable on next load/open.
        recover(dir, replace)
    }

    /** Must run before listing/playing/moving this folder after an interrupted conversion. */
    fun recover(dir: File, replace: (File, File) -> Unit = ::replace) {
        val marker = File(dir, JOURNAL)
        if (!marker.isFile) return
        require(marker.length() <= MAX_META * 4) { "Recording conversion journal is too large" }
        val transaction = JSONObject(marker.readText())
        require(transaction.optInt("version") == 1 && transaction.getString("output") == OUTPUT) { "Unknown recording conversion journal" }
        require(transaction.getJSONArray("oldFiles").length() in 1..MAX_SOURCE_FILES) { "Recording conversion cleanup has too many files; all remaining media was retained" }
        val info = JSONObject(readMetadata(File(dir, "info.json")))
        checkRecording(info, transaction.getString("id"), transaction.getLong("startedAt"))
        val current = hash(readMetadata(File(dir, "index.m3u8")))
        val output = File(dir, OUTPUT)
        when (current) {
            transaction.getString("newHash") -> {
                if (!output.isFile || output.length() != transaction.getLong("outputBytes")) {
                    val old = transaction.getJSONArray("oldFiles")
                    val snapshots = (0 until old.length()).map { i -> old.getJSONObject(i).let { Fingerprint(it.getString("name"), it.getLong("size"), it.getLong("modified")) } }
                    require(unchanged(dir, snapshots)) { "Converted recording is unavailable; remaining original media was retained" }
                    val previous = transaction.getString("oldPlaylist")
                    require(hash(previous) == transaction.getString("oldHash")) { "Original playlist backup is unavailable" }
                    transaction.optString("oldIndex").takeIf { it.isNotEmpty() }?.let { atomicText(File(dir, JoinIndex.NAME), it, replace) }
                    atomicText(File(dir, "index.m3u8"), previous, replace)
                    output.delete(); marker.delete()
                    return
                }
                // No joined pieces remain after publication. Moving to SMB can use its normal fMP4 path.
                val index = "NUVIO-JOIN 1\nM\tPIECES\n"
                atomicText(File(dir, JoinIndex.NAME), index, replace)
                atomicText(File(dir, JoinIndex.DONE_NAME), "", replace)
                val old = transaction.getJSONArray("oldFiles")
                for (i in 0 until old.length()) {
                    val f = old.getJSONObject(i)
                    val media = ownedFile(dir, f.getString("name"))
                    require(media.extension.lowercase(Locale.US) in setOf("ts", "mp4", "m4s")) { "Unsafe recording cleanup journal" }
                    if (media.name != OUTPUT && media.isFile && media.length() == f.getLong("size") && media.lastModified() == f.getLong("modified")) {
                        if (!media.delete()) throw IOException("The converted recording is ready, but old media cleanup is pending")
                    }
                }
                // Fresh raw JSON keeps independently edited title/retention and unknown fields.
                info.put("sizeBytes", output.length())
                atomicText(File(dir, "info.json"), info.toString(), replace)
                marker.delete()
                File(dir, RecordingHevcQueue.PENDING).delete()
            }
            transaction.getString("oldHash") -> {
                // The new playlist was never made visible. Only remove this transaction's output.
                if (output.exists() && output.length() == transaction.getLong("outputBytes")) output.delete()
                marker.delete()
            }
            else -> throw IOException("The recording playlist changed; both versions were retained")
        }
    }

    private fun checkRecording(info: JSONObject, id: String, startedAt: Long) {
        require(info.getString("id") == id && info.getLong("startedAtMs") == startedAt && info.getString("status") == "DONE") { "The recording changed or is still active" }
    }
    private fun unchanged(dir: File, files: List<Fingerprint>): Boolean = files.all { snapshot ->
        ownedFile(dir, snapshot.name).let { it.isFile && it.length() == snapshot.size && it.lastModified() == snapshot.modified }
    }
    private fun ownedFile(dir: File, name: String): File {
        require(name.isNotBlank() && !name.contains('/') && !name.contains('\\') && name != "." && name != ".." && name.none { it.code < 32 }) { "The recording contains an unsafe media path" }
        return File(dir, name).also { require(it.canonicalFile.parentFile == dir.canonicalFile) }
    }
    private fun readMetadata(file: File): String {
        require(file.isFile && file.length() <= MAX_META) { "Recording metadata is unavailable or too large" }
        return file.readText()
    }
    private fun hash(value: String): String = MessageDigest.getInstance("SHA-256").digest(value.toByteArray()).joinToString("") { "%02x".format(it) }
    private fun atomicText(file: File, text: String, replace: (File, File) -> Unit) {
        val temp = File(file.parentFile, file.name + ".hevc-tmp")
        try {
            FileOutputStream(temp).use { it.write(text.toByteArray()); it.fd.sync() }
            replace(temp, file)
        } finally { temp.delete() }
    }
    private fun replace(from: File, to: File) { android.system.Os.rename(from.absolutePath, to.absolutePath) }

    internal data class Piece(val offset: Long, val length: Long, val seconds: Double)
    internal data class Fragments(val initBytes: Long, val pieces: List<Piece>) {
        fun playlist(name: String): String = buildString {
            append("#EXTM3U\n#EXT-X-VERSION:7\n#EXT-X-TARGETDURATION:")
            append(ceil(pieces.maxOf { it.seconds }).toInt().coerceAtLeast(1))
            append("\n#EXT-X-MEDIA-SEQUENCE:0\n#EXT-X-PLAYLIST-TYPE:VOD\n#EXT-X-MAP:URI=\"")
            append(name).append("\",BYTERANGE=\"").append(initBytes).append("@0\"\n")
            for (piece in pieces) {
                append(String.format(Locale.US, "#EXTINF:%.6f,\n", piece.seconds))
                append("#EXT-X-BYTERANGE:").append(piece.length).append('@').append(piece.offset).append('\n')
                append(name).append('\n')
            }
            append("#EXT-X-ENDLIST\n")
        }
    }

    /** Bounded top-level scan; payload remains on disk. Decoder/codec/duration verification belongs to the engine. */
    internal fun fragments(file: File, durationMs: Long): Fragments = RandomAccessFile(file, "r").use { raf ->
        require(durationMs in 1..(48L * 60 * 60 * 1_000)) { "The converted recording duration is unavailable" }
        data class Box(val type: String, val at: Long, val length: Long)
        val boxes = ArrayList<Box>()
        var at = 0L
        val length = raf.length()
        while (at < length) {
            require(length - at >= 8 && boxes.size < 100_000) { "Invalid converted MP4 layout" }
            raf.seek(at)
            val n = raf.readInt().toLong() and 0xffffffffL
            val type = ByteArray(4).also { raf.readFully(it) }.toString(Charsets.ISO_8859_1)
            val size = when (n) { 0L -> length - at; 1L -> raf.readLong(); else -> n }
            require(size >= (if (n == 1L) 16 else 8) && size <= length - at) { "Invalid converted MP4 box" }
            boxes += Box(type, at, size)
            at += size
        }
        val moofs = boxes.filter { it.type == "moof" }
        require(moofs.isNotEmpty() && boxes.any { it.type == "ftyp" && it.at < moofs.first().at } && boxes.any { it.type == "moov" && it.at < moofs.first().at }) { "The converted MP4 is not fragmented" }
        val movie = boxes.singleOrNull { it.type == "moov" }
            ?: throw IllegalArgumentException("The converted MP4 has an ambiguous movie header")
        require(movie.at < moofs.first().at && movie.length <= MAX_META) { "Converted MP4 metadata is too large or out of order" }
        val movieBytes = ByteArray(movie.length.toInt())
        raf.seek(movie.at); raf.readFully(movieBytes)
        val clock = videoClock(movieBytes)
        // Decode times are in this video's mdhd timescale. Audio may have a different clock
        // and may be the first traf in each moof; neither changes the video fragment duration.
        val times = moofs.map { moof ->
            require(moof.length <= MAX_META) { "Converted MP4 metadata is too large" }
            val bytes = ByteArray(moof.length.toInt())
            raf.seek(moof.at); raf.readFully(bytes)
            decodeTime(bytes, clock)
        }
        val total = durationMs / 1000.0
        val known = times.zipWithNext { first, second ->
            require(second > first) { "The converted MP4 has non-monotonic video fragments" }
            (second - first).toDouble() / clock.timescale
        }
        val remainder = total - (times.last() - times.first()).toDouble() / clock.timescale
        require(remainder.isFinite() && remainder > 0) { "The converted MP4 fragment clock exceeds its verified duration" }
        val seconds = known + remainder
        val data = boxes.filter { it.type == "mdat" }.map { it.at }.iterator()
        var nextData = if (data.hasNext()) data.next() else Long.MAX_VALUE
        val pieces = moofs.mapIndexed { i, box ->
            val end = moofs.getOrNull(i + 1)?.at ?: length
            while (nextData < box.at && data.hasNext()) nextData = data.next()
            require(nextData > box.at && nextData < end) { "Converted MP4 has an empty fragment" }
            Piece(box.at, end - box.at, seconds[i])
        }
        Fragments(moofs.first().at, pieces)
    }

    private data class MetadataBox(val type: String, val content: Int, val end: Int)
    private data class VideoClock(val id: Long, val timescale: Long, val trackIds: Set<Long>)

    private fun metadataBoxes(bytes: ByteArray, start: Int = 0, end: Int = bytes.size): List<MetadataBox> {
        val result = ArrayList<MetadataBox>()
        var at = start
        while (at < end) {
            require(end - at >= 8 && result.size < 10_000) { "Invalid converted MP4 metadata box" }
            val size = unsignedInt(bytes, at)
            val header = if (size == 1L) 16 else 8
            require(end - at >= header) { "Truncated converted MP4 metadata box" }
            val length = when (size) {
                0L -> (end - at).toLong()
                1L -> unsignedLong(bytes, at + 8)
                else -> size
            }
            require(length >= header && length <= end - at) { "Invalid converted MP4 metadata length" }
            val type = String(bytes, at + 4, 4, Charsets.ISO_8859_1)
            result += MetadataBox(type, at + header, at + length.toInt())
            at += length.toInt()
        }
        return result
    }

    private fun List<MetadataBox>.one(type: String): MetadataBox = singleOrNull { it.type == type }
        ?: throw IllegalArgumentException("The converted MP4 has a missing or ambiguous $type box")

    private fun videoClock(bytes: ByteArray): VideoClock {
        val movie = metadataBoxes(bytes).one("moov")
        val tracks = metadataBoxes(bytes, movie.content, movie.end).filter { it.type == "trak" }
        require(tracks.isNotEmpty()) { "The converted MP4 has no movie tracks" }
        val ids = HashSet<Long>()
        var video: Pair<Long, Long>? = null
        for (track in tracks) {
            val children = metadataBoxes(bytes, track.content, track.end)
            val header = children.one("tkhd")
            require(header.end - header.content >= 4) { "Truncated converted MP4 track header" }
            val headerVersion = bytes[header.content].toInt() and 255
            require(headerVersion in 0..1 && header.end - header.content >= if (headerVersion == 1) 96 else 84) { "Invalid converted MP4 track header" }
            val id = unsignedInt(bytes, header.content + if (headerVersion == 1) 20 else 12)
            require(id > 0 && ids.add(id)) { "The converted MP4 has ambiguous track identities" }
            val media = children.one("mdia")
            val mediaChildren = metadataBoxes(bytes, media.content, media.end)
            val handler = mediaChildren.one("hdlr")
            require(handler.end - handler.content >= 24 && bytes[handler.content].toInt() == 0) { "Invalid converted MP4 track handler" }
            val kind = String(bytes, handler.content + 8, 4, Charsets.ISO_8859_1)
            require(kind == "vide" || kind == "soun") { "The converted MP4 has an unknown track type" }
            val timing = mediaChildren.one("mdhd")
            require(timing.end - timing.content >= 4) { "Truncated converted MP4 media clock" }
            val version = bytes[timing.content].toInt() and 255
            require(version in 0..1 && timing.end - timing.content >= if (version == 1) 36 else 24) { "Invalid converted MP4 media clock" }
            val scale = unsignedInt(bytes, timing.content + if (version == 1) 20 else 12)
            require(scale > 0) { "The converted MP4 has an unknown media timescale" }
            if (kind == "vide") {
                require(video == null) { "The converted MP4 has multiple video clocks" }
                video = id to scale
            }
        }
        val found = video ?: throw IllegalArgumentException("The converted MP4 has no video clock")
        return VideoClock(found.first, found.second, ids)
    }

    private fun decodeTime(bytes: ByteArray, clock: VideoClock): Long {
        val moof = metadataBoxes(bytes).one("moof")
        val seen = HashSet<Long>()
        var videoTime: Long? = null
        for (traf in metadataBoxes(bytes, moof.content, moof.end).filter { it.type == "traf" }) {
            val children = metadataBoxes(bytes, traf.content, traf.end)
            val header = children.one("tfhd")
            require(header.end - header.content >= 8 && bytes[header.content].toInt() == 0) { "Invalid converted MP4 fragment header" }
            val flags = unsignedInt(bytes, header.content).toInt() and 0xffffff
            require(flags and 0x03003b.inv() == 0) { "Unknown converted MP4 fragment header flags" }
            val fields = 8 + (if (flags and 1 != 0) 8 else 0) +
                listOf(2, 8, 16, 32).sumOf { if (flags and it != 0) 4 else 0 }
            require(header.end - header.content == fields) { "Truncated converted MP4 fragment header" }
            val id = unsignedInt(bytes, header.content + 4)
            require(id in clock.trackIds && seen.add(id)) { "The converted MP4 has an unknown or repeated fragment track" }
            val timing = children.filter { it.type == "tfdt" }
            require(timing.size <= 1) { "The converted MP4 has ambiguous fragment decode times" }
            val time = timing.singleOrNull()?.let { box ->
                require(box.end - box.content >= 8) { "Truncated converted MP4 decode time" }
                val version = bytes[box.content].toInt() and 255
                require(version in 0..1 && unsignedInt(bytes, box.content) and 0xffffffL == 0L &&
                    box.end - box.content == if (version == 1) 12 else 8) { "Unknown converted MP4 decode time format" }
                if (version == 1) unsignedLong(bytes, box.content + 4) else unsignedInt(bytes, box.content + 4)
            }
            if (id == clock.id) videoTime = time ?: throw IllegalArgumentException("The converted MP4 video fragment has no decode time")
        }
        return videoTime ?: throw IllegalArgumentException("The converted MP4 fragment has no video track")
    }

    private fun unsignedInt(bytes: ByteArray, at: Int): Long {
        require(at >= 0 && bytes.size - at >= 4) { "Truncated converted MP4 metadata number" }
        return (0 until 4).fold(0L) { n, i -> (n shl 8) or (bytes[at + i].toLong() and 255) }
    }
    private fun unsignedLong(bytes: ByteArray, at: Int): Long {
        val high = unsignedInt(bytes, at)
        require(high <= Int.MAX_VALUE) { "The converted MP4 timestamp or box length is too large" }
        return (high shl 32) or unsignedInt(bytes, at + 4)
    }
}
