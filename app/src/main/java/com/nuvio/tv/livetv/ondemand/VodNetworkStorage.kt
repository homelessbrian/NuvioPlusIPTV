package com.nuvio.tv.livetv.ondemand

import com.nuvio.tv.livetv.inAppLanguage
import android.content.Context
import android.media.MediaDataSource
import android.net.Uri
import com.hierynomus.smbj.share.File
import com.nuvio.tv.R
import com.nuvio.tv.livetv.record.NetworkFolderStore
import com.nuvio.tv.livetv.record.SmbFolder
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/** The same share as recordings, with a separate directory for movies and episodes. */
internal class VodNetworkStorage(context: Context, private val id: String) {
    private val app = context.applicationContext

    private fun folder(): SmbFolder =
        NetworkFolderStore.folder(app)?.takeIf { idOf(it.config.label) == id }
            ?: throw VodDownloadError(R.string.iptv_od_err_network_folder)

    private fun checked(name: String): String {
        require(name.isNotBlank() && name != "." && name != ".." && name.none { it == '/' || it == '\\' || it == ':' })
        return name
    }

    private fun path(name: String): String = "$DIRECTORY/${checked(name)}"

    /** A file inside one folder of the downloads directory (a Music album's folder). */
    private fun pathIn(sub: String, name: String): String = "$DIRECTORY/${checked(sub)}/${checked(name)}"

    private fun path(uri: Uri): String {
        require(uri.scheme == SCHEME)
        val parts = uri.pathSegments
        return when (parts.size) {
            1 -> path(parts[0])
            2 -> pathIn(parts[0], parts[1])
            else -> throw IllegalArgumentException("Bad download path")
        }
    }

    private fun uri(name: String) = Uri.Builder().scheme(SCHEME).appendPath(name).build()
    private fun uriIn(sub: String, name: String) = Uri.Builder().scheme(SCHEME).appendPath(sub).appendPath(name).build()

    fun isConfigured(): Boolean = NetworkFolderStore.config(app)?.let { idOf(it.label) == id } == true

    fun find(name: String): Uri? = if (folder().fileExists(path(name))) uri(name) else null
    fun size(uri: Uri): Long = folder().size(path(uri)) ?: -1
    fun freeBytes(): Long? = runCatching { folder().space()?.first }.getOrNull()

    fun create(name: String): Uri = with(folder()) {
        mkdirs(DIRECTORY)
        openForWrite(path(name), create = true).close()
        uri(name)
    }

    fun checkWritable() {
        val share = folder()
        share.mkdirs(DIRECTORY)
        val test = path(".nuvio-test-" + UUID.randomUUID())
        share.openForWrite(test, create = true).close()
        share.delete(test)
    }

    fun output(uri: Uri, start: Long = 0): OutputStream {
        val file = folder().openForWrite(path(uri), create = false)
        return BufferedOutputStream(object : OutputStream() {
            private var position = start

            override fun write(value: Int) = write(byteArrayOf(value.toByte()), 0, 1)

            override fun write(buffer: ByteArray, offset: Int, count: Int) {
                var written = 0
                while (written < count) {
                    val bytes = file.write(buffer, position, offset + written, count - written).toInt()
                    if (bytes <= 0) throw IOException("Network folder stopped taking data")
                    position += bytes
                    written += bytes
                }
            }

            override fun close() = file.close()
        }, SmbFolder.BUFFER)
    }
    fun input(uri: Uri): InputStream = open(uri).let { it.stream(0, it.size) }
    fun rename(from: Uri, name: String) = folder().rename(path(from), path(name))

    fun findIn(sub: String, name: String): Uri? = if (folder().fileExists(pathIn(sub, name))) uriIn(sub, name) else null

    /** Moves [from] into the folder [sub] (made if it isn't there) as [name]. */
    fun renameInto(from: Uri, sub: String, name: String) = with(folder()) {
        mkdirs("$DIRECTORY/${checked(sub)}")
        rename(path(from), pathIn(sub, name))
    }

    /** Removes the folder [sub] once nothing is left in it. */
    fun removeFolderIfEmpty(sub: String) = folder().deleteFolderIfEmpty("$DIRECTORY/${checked(sub)}")
    fun delete(uri: Uri) = folder().delete(path(uri))
    fun open(uri: Uri): Reader = Reader(folder().openForRead(path(uri)))

    /** A remote file stays open during a transfer, seek, or metadata read. */
    internal class Reader(private val file: File) : AutoCloseable {
        private val closed = AtomicBoolean()
        val size = try { file.length } catch (e: Exception) {
            runCatching { file.close() }
            throw e
        }

        fun mediaSource() = object : MediaDataSource() {
            override fun getSize(): Long = this@Reader.size
            override fun readAt(position: Long, buffer: ByteArray, offset: Int, count: Int): Int {
                if (count == 0) return 0
                val length = this@Reader.size
                if (position < 0 || position >= length) return -1
                return file.read(buffer, position, offset, minOf(count.toLong(), length - position).toInt())
            }
            override fun close() = this@Reader.close()
        }

        fun stream(start: Long, length: Long): InputStream = BufferedInputStream(object : InputStream() {
            private var position = start
            private var remaining = length

            override fun read(): Int {
                val one = ByteArray(1)
                return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 255
            }

            override fun read(buffer: ByteArray, offset: Int, count: Int): Int {
                if (count == 0) return 0
                if (remaining == 0L) return -1
                val read = file.read(buffer, position, offset, minOf(count.toLong(), remaining).toInt())
                if (read <= 0) throw IOException("Network download ended early")
                position += read
                remaining -= read
                return read
            }

            override fun close() = this@Reader.close()
        }, SmbFolder.BUFFER)

        override fun close() {
            if (closed.compareAndSet(false, true)) file.close()
        }
    }

    companion object {
        private const val PREFIX = "network:"
        private const val DIRECTORY = "Downloads"
        private const val SCHEME = "nuvio-vod-smb"

        // Home + share + path identify the same files across Home/Away switches.
        private fun idOf(label: String) = PREFIX + UUID.nameUUIDFromBytes(label.toByteArray(Charsets.UTF_8))
        fun isNetwork(id: String) = id.startsWith(PREFIX)
        fun choice(context: Context): VodDownloadFolder? = NetworkFolderStore.config(context)?.let {
            VodDownloadFolder(idOf(it.label), context.inAppLanguage().getString(R.string.iptv_settings_network_folder))
        }
    }
}
