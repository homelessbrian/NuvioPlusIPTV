package com.nuvio.tv.livetv.record

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import org.json.JSONObject
import org.json.JSONArray
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/** Storage transaction tests: synthetic bytes intentionally do not pretend to exercise an encoder. */
class RecordingHevcBundleTest {
    private lateinit var dir: File
    private lateinit var media: File
    private lateinit var playlist: String
    private val rename: (File, File) -> Unit = { from, to -> Files.move(from.toPath(), to.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); Unit }

    @Before fun setup() {
        dir = Files.createTempDirectory("recording-hevc-transaction").toFile()
        media = File(dir, "seg0.ts").apply { writeBytes(ByteArray(64 * 1024) { 0x47 }) }
        playlist = "#EXTM3U\n#EXT-X-TARGETDURATION:2\n#EXTINF:2.0,\nseg0.ts\n#EXT-X-ENDLIST\n"
        File(dir, "index.m3u8").writeText(playlist)
        File(dir, JoinIndex.NAME).writeText("NUVIO-JOIN 1\nM\tPIECES\n")
        File(dir, JoinIndex.DONE_NAME).writeText("")
        File(dir, "info.json").writeText(JSONObject().put("id", "test").put("startedAtMs", 123L).put("status", "DONE").put("title", "Old title").put("unknown", JSONObject().put("keep", true)).toString())
        File(dir, RecordingHevcQueue.PENDING).writeText("123")
    }
    @After fun cleanup() { dir.deleteRecursively() }
    private fun source(): RecordingHevcBundle.Source = RecordingHevcBundle.prepare(dir, "test", 123L, File(dir, ".hevc-work")) { }
    private fun output(): File = File(dir, ".hevc-work/output.mp4").apply { parentFile!!.mkdirs(); writeBytes(fragmented()) }

    @Test fun `verified smaller output publishes complete ranged HLS and keeps metadata identity`() {
        val source = source()
        val info = JSONObject(File(dir, "info.json").readText()).put("title", "Edited while converting").put("keepForever", true)
        File(dir, "info.json").writeText(info.toString())
        val out = output()
        val size = out.length()
        RecordingHevcBundle.commit(dir, source, out, 2_000, rename)
        val saved = File(dir, "index.m3u8").readText()
        assertTrue(saved.contains("#EXT-X-MAP:URI=\"recording.hevc.mp4\",BYTERANGE=\"${initialization().size}@0\""))
        assertTrue(saved.contains("#EXT-X-BYTERANGE:"))
        assertTrue(saved.endsWith("#EXT-X-ENDLIST\n"))
        assertFalse(media.exists())
        assertTrue(File(dir, "recording.hevc.mp4").isFile)
        assertEquals(JoinIndex.Mode.PIECES, JoinIndex.read(dir)!!.mode)
        val metadata = JSONObject(File(dir, "info.json").readText())
        assertEquals("Edited while converting", metadata.getString("title"))
        assertTrue(metadata.getBoolean("keepForever"))
        assertTrue(metadata.getJSONObject("unknown").getBoolean("keep"))
        assertEquals(size, metadata.getLong("sizeBytes"))
        assertFalse(File(dir, "hevc-transaction.json").exists())
    }

    @Test fun `changed source aborts before publication without touching original`() {
        val source = source()
        media.appendBytes(byteArrayOf(1))
        assertFails { RecordingHevcBundle.commit(dir, source, output(), 2_000, rename) }
        assertEquals(playlist, File(dir, "index.m3u8").readText())
        assertTrue(media.isFile)
        assertFalse(File(dir, "recording.hevc.mp4").exists())
    }

    @Test fun `failed playlist switch retains original and recovers uncommitted output`() {
        val source = source()
        assertFails { RecordingHevcBundle.commit(dir, source, output(), 2_000) { from, to ->
            if (to.name == "index.m3u8") throw IOException("synthetic playlist failure")
            rename(from, to)
        } }
        assertEquals(playlist, File(dir, "index.m3u8").readText())
        assertTrue(media.isFile)
        RecordingHevcBundle.recover(dir, rename)
        assertTrue(media.isFile)
        assertFalse(File(dir, "recording.hevc.mp4").exists())
        assertFalse(File(dir, "hevc-transaction.json").exists())
    }

    @Test fun `interrupted cleanup resumes from published playlist after reopening`() {
        interruptCleanup()
        assertTrue(media.isFile)
        assertTrue(File(dir, "index.m3u8").readText().contains("recording.hevc.mp4"))
        RecordingHevcBundle.recover(dir, rename)
        assertFalse(media.exists())
        assertTrue(File(dir, "recording.hevc.mp4").isFile)
        assertFalse(File(dir, "hevc-transaction.json").exists())
    }

    @Test fun `missing output before cleanup restores the original playlist and index`() {
        interruptCleanup()
        File(dir, "recording.hevc.mp4").delete()
        RecordingHevcBundle.recover(dir, rename)
        assertEquals(playlist, File(dir, "index.m3u8").readText())
        assertTrue(media.isFile)
        assertEquals(JoinIndex.Mode.PIECES, JoinIndex.read(dir)!!.mode)
        assertFalse(File(dir, "hevc-transaction.json").exists())
    }

    @Test fun `larger output is rejected without metadata changes`() {
        val source = source()
        val out = output().apply { writeBytes(ByteArray(media.length().toInt() + 1)) }
        assertFails { RecordingHevcBundle.commit(dir, source, out, 2_000, rename) }
        assertEquals(playlist, File(dir, "index.m3u8").readText())
        assertTrue(media.isFile)
    }

    @Test fun `separate tracks discontinuities and unsafe paths retain their original playlist`() {
        for (text in listOf(playlist.replace("#EXTINF", "#EXT-X-DISCONTINUITY\n#EXTINF"), playlist.replace("seg0.ts", "../elsewhere.ts"), "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\nvideo.m3u8\n#EXT-X-ENDLIST\n")) {
            File(dir, "index.m3u8").writeText(text)
            assertFails { source() }
            assertEquals(text, File(dir, "index.m3u8").readText())
            assertTrue(media.isFile)
        }
    }

    @Test fun `seventeen separate files keep their original playlist without staging`() {
        val pieces = (0 until 17).map { i -> File(dir, "part$i.ts").apply { writeBytes(byteArrayOf(0x47, i.toByte())) } }
        val text = buildString {
            append("#EXTM3U\n#EXT-X-TARGETDURATION:2\n")
            pieces.forEach { append("#EXTINF:2.0,\n").append(it.name).append('\n') }
            append("#EXT-X-ENDLIST\n")
        }
        File(dir, "index.m3u8").writeText(text)
        assertFails { source() }
        assertEquals(text, File(dir, "index.m3u8").readText())
        pieces.forEachIndexed { i, piece -> assertArrayEquals(byteArrayOf(0x47, i.toByte()), piece.readBytes()) }
        assertFalse(File(dir, ".hevc-work").exists())
        assertFalse(File(dir, "hevc-transaction.json").exists())
        assertTrue(media.isFile)
    }

    @Test fun `conversion work path protects stale files and rejects escaped symlinks when available`() {
        val work = File(dir, ".hevc-work")
        work.writeText("preexisting conversion marker")
        assertFails { source() }
        assertEquals("preexisting conversion marker", work.readText())
        assertTrue(work.delete())
        val elsewhere = Files.createTempDirectory("recording-hevc-unowned").toFile()
        try {
            val marker = File(elsewhere, "keep.txt").apply { writeText("unrelated files") }
            assertFails { RecordingHevcBundle.prepare(dir, "test", 123L, File(elsewhere, ".hevc-work")) { } }
            val linked = try {
                Files.createSymbolicLink(work.toPath(), elsewhere.toPath())
                true
            } catch (_: UnsupportedOperationException) { false }
              catch (_: SecurityException) { false }
              catch (_: IOException) { false }
            if (linked) {
                assertFails { source() }
                assertEquals("unrelated files", marker.readText())
                assertFalse(File(elsewhere, "input.ts").exists())
                assertTrue(marker.delete())
                // Windows canonicalFile does not always resolve directory links; an empty target is protected too.
                assertFails { source() }
                assertTrue(Files.isSymbolicLink(work.toPath()))
                marker.writeText("unrelated files")
                assertTrue(Files.deleteIfExists(work.toPath()))
            }
            assertEquals("unrelated files", marker.readText())
            assertEquals(playlist, File(dir, "index.m3u8").readText())
            assertTrue(media.isFile)
        } finally {
            Files.deleteIfExists(work.toPath())
            elsewhere.deleteRecursively()
        }
    }

    @Test fun `oversized cleanup journal never deletes any retained media`() {
        interruptCleanup()
        val marker = File(dir, "hevc-transaction.json")
        val journal = JSONObject(marker.readText())
        val entry = journal.getJSONArray("oldFiles").getJSONObject(0)
        journal.put("oldFiles", JSONArray((0 until 17).map { JSONObject(entry.toString()) }))
        marker.writeText(journal.toString())
        val published = File(dir, "index.m3u8").readText()
        assertFails { RecordingHevcBundle.recover(dir, rename) }
        assertEquals(published, File(dir, "index.m3u8").readText())
        assertTrue(media.isFile)
        assertTrue(File(dir, "recording.hevc.mp4").isFile)
        assertTrue(marker.isFile)
    }

    @Test fun `restart reclaims only known work files before preparing fresh staged media`() {
        val next = File(dir, "seg1.ts").apply { writeBytes(byteArrayOf(0x47, 11, 12)) }
        val text = playlist.replace("#EXT-X-ENDLIST", "#EXTINF:2.0,\nseg1.ts\n#EXT-X-ENDLIST")
        File(dir, "index.m3u8").writeText(text)
        val original = media.readBytes()
        val second = next.readBytes()
        val work = File(dir, ".hevc-work").apply { assertTrue(mkdir()) }
        File(work, "input.ts").writeText("old staged source")
        File(work, "input.mp4").writeText("another interrupted staged source")
        File(work, "output.mp4").writeText("incomplete interrupted export")
        val prepared = source()
        assertEquals(File(work, "input.ts").canonicalFile, prepared.input.canonicalFile)
        assertArrayEquals(original + second, prepared.input.readBytes())
        assertEquals(listOf("input.ts"), work.listFiles()!!.map { it.name })
        assertArrayEquals(original, media.readBytes())
        assertArrayEquals(second, next.readBytes())
        assertEquals(text, File(dir, "index.m3u8").readText())
        assertFalse(File(dir, "hevc-transaction.json").exists())
    }

    @Test fun `foreign work contents are retained by preparation and final cleanup alike`() {
        val work = File(dir, ".hevc-work").apply { assertTrue(mkdir()) }
        val known = File(work, "input.ts").apply { writeText("staged source") }
        val foreign = File(work, "keep.txt").apply { writeText("unrelated content") }
        val original = media.readBytes()
        assertFails { source() }
        assertFails { RecordingHevcBundle.cleanupWork(dir, work) }
        assertTrue(work.isDirectory)
        assertEquals("staged source", known.readText())
        assertEquals("unrelated content", foreign.readText())
        assertArrayEquals(original, media.readBytes())
        assertEquals(playlist, File(dir, "index.m3u8").readText())
        assertFalse(File(dir, "hevc-transaction.json").exists())
    }

    @Test fun `active or stale recording metadata is never published over`() {
        val source = source()
        File(dir, "info.json").writeText(JSONObject().put("id", "other").put("startedAtMs", 999).put("status", "RECORDING").toString())
        assertFails { RecordingHevcBundle.commit(dir, source, output(), 2_000, rename) }
        assertEquals("other", JSONObject(File(dir, "info.json").readText()).getString("id"))
        assertEquals(playlist, File(dir, "index.m3u8").readText())
        assertTrue(media.isFile)
    }

    @Test fun `fragment scanner rejects truncated or flattened MP4`() {
        for (bytes in listOf(byteArrayOf(0, 0, 0, 32), box("ftyp") + box("moov") + box("mdat", ByteArray(20)))) {
            val out = output().apply { writeBytes(bytes) }
            assertFails { RecordingHevcBundle.fragments(out, 2_000) }
        }
    }

    @Test fun `fragment durations use video timescale and preserve a short final fragment`() {
        val out = output().apply {
            writeBytes(initialization() + fragment(0, audioTime = 0) + fragment(180_000, audioTime = 95_232) +
                fragment(360_000, audioTime = 191_488) + fragment(540_000, audioTime = 287_744))
        }
        val pieces = RecordingHevcBundle.fragments(out, 6_400).pieces
        assertEquals(listOf(2.0, 2.0, 2.0, 0.4), pieces.map { kotlin.math.round(it.seconds * 1_000) / 1_000 })
        assertEquals(6.4, pieces.sumOf { it.seconds }, 0.000001)
        val text = RecordingHevcBundle.fragments(out, 6_400).playlist("recording.hevc.mp4")
        assertTrue(text.contains("#EXTINF:0.400000,"))
        assertTrue(text.contains("#EXT-X-TARGETDURATION:2\n"))
    }

    @Test fun `version one video clocks support a nonzero 64 bit decode time base`() {
        val base = 5_000_000_000L
        val out = output().apply { writeBytes(initialization(version = 1) +
            fragment(base, tfdtVersion = 1) + fragment(base + 180_000, tfdtVersion = 1) + fragment(base + 360_000, tfdtVersion = 1)) }
        val pieces = RecordingHevcBundle.fragments(out, 4_500).pieces
        assertEquals(2.0, pieces[0].seconds, 0.000001)
        assertEquals(2.0, pieces[1].seconds, 0.000001)
        assertEquals(0.5, pieces[2].seconds, 0.000001)
    }

    @Test fun `missing ambiguous and invalid video clocks retain original media`() {
        val source = source()
        val missingClock = box("ftyp", fileType()) + box("moov", track(7, "vide", 90_000, omitClock = true))
        val ambiguous = box("ftyp", fileType()) + box("moov", track(7, "vide", 90_000) + track(9, "vide", 1_000))
        for (bytes in listOf(
            missingClock + fragment(0),
            ambiguous + fragment(0),
            initialization(videoScale = 0) + fragment(0),
            initialization() + fragment(0, videoId = 99),
            initialization() + fragment(0, includeVideoTime = false),
            initialization() + fragment(0, tfdtVersion = 2),
            initialization() + fragment(0) + fragment(0),
            initialization() + fragment(180_000) + fragment(90_000),
            initialization() + fragment(0) + fragment(270_000),
        )) {
            val out = output().apply { writeBytes(bytes) }
            assertFails { RecordingHevcBundle.commit(dir, source, out, 2_000, rename) }
            assertEquals(playlist, File(dir, "index.m3u8").readText())
            assertTrue(media.isFile)
            assertFalse(File(dir, "hevc-transaction.json").exists())
            assertFalse(File(dir, "recording.hevc.mp4").exists())
        }
    }

    private fun interruptCleanup() {
        val source = source()
        assertFails { RecordingHevcBundle.commit(dir, source, output(), 2_000) { from, to ->
            if (to.name == JoinIndex.NAME) throw IOException("synthetic cleanup interruption")
            rename(from, to)
        } }
    }
    private fun assertFails(block: () -> Unit) {
        try { block(); fail("Expected a storage/validation failure") } catch (e: Exception) { assertTrue(e is IllegalArgumentException || e is IOException) }
    }
    private fun fragmented(): ByteArray = initialization() + fragment(0)
    private fun initialization(videoScale: Int = 90_000, version: Int = 0): ByteArray = box("ftyp", fileType()) +
        box("moov", track(7, "vide", videoScale, version) + track(2, "soun", 48_000, version))
    private fun fileType(): ByteArray = payload { writeBytes("isom"); writeInt(0); writeBytes("isom"); writeBytes("iso6") }

    /** Structurally complete clock full-box fields; payload bytes are not an encoded video fixture. */
    private fun track(id: Int, handler: String, scale: Int, version: Int = 0, omitClock: Boolean = false): ByteArray {
        val tkhd = box("tkhd", payload {
            writeInt((version shl 24) or 7)
            if (version == 1) { writeLong(0); writeLong(0) } else { writeInt(0); writeInt(0) }
            writeInt(id); writeInt(0)
            if (version == 1) writeLong(0) else writeInt(0)
            writeLong(0); writeShort(0); writeShort(0); writeShort(if (handler == "soun") 0x100 else 0); writeShort(0)
            matrix()
            writeInt(if (handler == "vide") 640 shl 16 else 0); writeInt(if (handler == "vide") 360 shl 16 else 0)
        })
        val mdhd = if (omitClock) byteArrayOf() else box("mdhd", payload {
            writeInt(version shl 24)
            if (version == 1) { writeLong(0); writeLong(0) } else { writeInt(0); writeInt(0) }
            writeInt(scale)
            if (version == 1) writeLong(0) else writeInt(0)
            writeShort(0x55c4); writeShort(0) // und language, predefined zero
        })
        val hdlr = box("hdlr", payload { writeInt(0); writeInt(0); writeBytes(handler); repeat(3) { writeInt(0) }; writeByte(0) })
        return box("trak", tkhd + box("mdia", mdhd + hdlr))
    }
    private fun DataOutputStream.matrix() {
        for (value in intArrayOf(0x10000, 0, 0, 0, 0x10000, 0, 0, 0, 0x40000000)) writeInt(value)
    }
    private fun fragment(time: Long, audioTime: Long? = null, tfdtVersion: Int = 0, videoId: Int = 7, includeVideoTime: Boolean = true): ByteArray {
        fun traf(id: Int, decodeTime: Long, includeTime: Boolean): ByteArray {
            val header = box("tfhd", payload { writeInt(0x020000); writeInt(id) })
            val timing = if (!includeTime) byteArrayOf() else box("tfdt", payload {
                writeInt(tfdtVersion shl 24)
                if (tfdtVersion == 1) writeLong(decodeTime) else writeInt(decodeTime.toInt())
            })
            return box("traf", header + timing)
        }
        // Deliberately audio first with an independent 48kHz clock.
        val audio = audioTime?.let { traf(2, it, true) } ?: byteArrayOf()
        return box("moof", box("mfhd", payload { writeInt(0); writeInt(1) }) + audio + traf(videoId, time, includeVideoTime)) + box("mdat", ByteArray(1024))
    }
    private fun payload(write: DataOutputStream.() -> Unit): ByteArray = ByteArrayOutputStream().also { bytes -> DataOutputStream(bytes).use(write) }.toByteArray()
    private fun box(type: String, payload: ByteArray = ByteArray(0)): ByteArray = ByteArrayOutputStream().also { b ->
        DataOutputStream(b).use { it.writeInt(payload.size + 8); it.writeBytes(type); it.write(payload) }
    }.toByteArray()
}
