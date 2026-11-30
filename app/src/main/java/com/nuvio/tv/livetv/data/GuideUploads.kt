package com.nuvio.tv.livetv.data

import java.io.BufferedInputStream
import java.io.File
import java.io.InputStream
import java.util.UUID
import java.util.zip.GZIPOutputStream

/**
 * Guide files sent from a phone (the add-from-phone page), for providers whose guide link only
 * covers part of the playlist, or who hand out a file instead of a link. A guide made from one has
 * the link "upload:<id>": the file waits here until the guide is next read, then becomes that
 * guide's stored copy (kept zipped, like downloaded guides). A newer file sent under the same
 * guide name replaces that guide's copy.
 */
object GuideUploads {
    const val SCHEME = "upload:"
    /** Big enough for a whole-country guide, small enough not to fill a TV's storage. */
    const val MAX_BYTES = 1_000_000_000L

    @Volatile private var base: File? = null

    fun init(filesDir: File) {
        if (base == null) base = File(File(filesDir, "livetv"), "epg_uploads").also { it.mkdirs() }
    }

    fun isUpload(url: String): Boolean = url.startsWith(SCHEME)

    fun idOf(url: String): String = url.removePrefix(SCHEME).filter { it.isLetterOrDigit() || it == '-' }

    /** The file sent for [id] and not used yet, or null. */
    fun pending(id: String): File? = base?.let { File(it, "$id.xml") }?.takeIf { it.isFile && it.length() > 0 }

    /**
     * Reads [length] bytes of a guide file from [input] (plain XML or .gz) and keeps it zipped.
     * Returns the new upload's id, or null when it didn't arrive in full or isn't a guide.
     */
    fun receive(input: InputStream, length: Long, id: String = UUID.randomUUID().toString()): String? {
        val dir = base ?: return null
        if (length <= 0 || length > MAX_BYTES) return null
        val part = File(dir, "$id.part")
        var read = 0L
        try {
            val buffered = BufferedInputStream(LimitedInput(input, length), 64 * 1024)
            buffered.mark(4)
            val zipped = buffered.read() == 0x1f && buffered.read() == 0x8b
            buffered.reset()
            val fileOut = part.outputStream()
            (if (zipped) fileOut else GZIPOutputStream(fileOut, 64 * 1024)).use { out ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = buffered.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    read += n
                }
            }
        } catch (e: Exception) {
            part.delete()
            return null
        }
        if (read != length || !looksLikeGuide(part)) { part.delete(); return null }
        val done = File(dir, "$id.xml")
        done.delete()
        if (!part.renameTo(done)) { part.copyTo(done, overwrite = true); part.delete() }
        return id
    }

    /** The start of the (zipped) file has an XMLTV <tv> in it. */
    private fun looksLikeGuide(zipped: File): Boolean = runCatching {
        java.util.zip.GZIPInputStream(zipped.inputStream()).use { z ->
            val head = ByteArray(8 * 1024)
            var n = 0
            while (n < head.size) { val r = z.read(head, n, head.size - n); if (r < 0) break; n += r }
            String(head, 0, n, Charsets.UTF_8).contains("<tv", ignoreCase = true)
        }
    }.getOrDefault(false)

    private class LimitedInput(private val inner: InputStream, private var left: Long) : InputStream() {
        override fun read(): Int = if (left <= 0) -1 else inner.read().also { if (it >= 0) left-- }
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (left <= 0) return -1
            val n = inner.read(b, off, minOf(len.toLong(), left).toInt())
            if (n > 0) left -= n
            return n
        }
    }
}
