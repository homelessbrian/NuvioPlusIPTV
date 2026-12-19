package com.nuvio.tv.livetv.ondemand

import com.nuvio.tv.R
import com.nuvio.tv.core.util.withAppLocale
import android.content.Context
import android.media.MediaDataSource
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import com.nuvio.tv.livetv.record.DriveFolders
import com.nuvio.tv.livetv.record.RecordingStorage
import java.io.File
import java.io.IOException
import java.io.OutputStream

/** A download problem to show the user, in the app's language when it's shown. */
internal class VodDownloadError(@androidx.annotation.StringRes val text: Int, vararg val args: Any) : IOException("download problem $text") {
    fun displayMessage(context: Context): String = context.withAppLocale().getString(text, *args)
}

internal class VodDownloadFiles(private val context: Context, private val folderId: String) {
    private val resolver = context.contentResolver
    private val network = if (VodNetworkStorage.isNetwork(folderId)) VodNetworkStorage(context, folderId) else null
    private val directory: File?
    private val tree: Uri?

    init {
        if (network != null) {
            if (!network.isConfigured()) throw VodDownloadError(R.string.iptv_od_err_network_folder)
            directory = null
            tree = null
        } else if (isAppId(folderId)) {
            // The app's own folder on a drive (the same places recordings offer): needs no
            // permission and no folder picker, so it works on boxes that have neither.
            val key = folderId.removePrefix(APP_PREFIX)
            val choice = RecordingStorage.choices(context).firstOrNull {
                !it.isFolder && !it.isNetwork && if (key == DriveFolders.PRIMARY) it.isDevice else it.id == key
            } ?: unavailable()
            val base = choice.dir.parentFile ?: unavailable()
            val dir = File(base, "downloads")
            if (!dir.isDirectory && !dir.mkdirs()) unavailable()
            if (!dir.canWrite()) unavailable()
            directory = dir.canonicalFile
            tree = null
        } else if (DriveFolders.isFolderId(folderId)) {
            val saved = DriveFolders.parse(folderId) ?: unavailable()
            val drive = DriveFolders.drives(context).firstOrNull { it.id == saved.drive } ?: unavailable()
            val dir = DriveFolders.dirOf(context, saved, listOf(drive))?.canonicalFile ?: unavailable()
            if (!DriveFolders.hasAccess(context) || generateSequence(dir) { it.parentFile }.none { it == drive.root.canonicalFile } ||
                !dir.isDirectory || !dir.canWrite()) unavailable()
            directory = dir
            tree = null
        } else {
            val uri = Uri.parse(folderId)
            if (uri.scheme != "content" || !DocumentsContract.isTreeUri(uri) ||
                resolver.persistedUriPermissions.none { it.uri == uri && it.isReadPermission && it.isWritePermission }) unavailable()
            tree = uri
            directory = null
        }
    }

    /** Space left where downloads are saved, or null when the folder can't say. */
    fun freeBytes(): Long? = (network?.freeBytes() ?: directory?.let { runCatching { it.usableSpace }.getOrNull() } ?: tree?.let { t ->
        runCatching {
            val doc = DocumentsContract.buildDocumentUriUsingTree(t, DocumentsContract.getTreeDocumentId(t))
            resolver.openFileDescriptor(doc, "r")?.use { fd ->
                val st = android.system.Os.fstatvfs(fd.fileDescriptor)
                st.f_bavail * st.f_frsize
            }
        }.getOrNull()
    })?.takeIf { it > 0 }

    private fun unavailable(): Nothing = throw VodDownloadError(R.string.iptv_od_err_reconnect_folder)
    private fun native(name: String): File {
        val parent = checkNotNull(directory)
        val file = File(parent, name)
        if (file.canonicalFile.parentFile != parent || file.canonicalFile != file) unavailable()
        return file
    }

    private fun find(name: String): Uri? {
        if (network != null) return network.find(name)
        directory?.let { return native(name).takeIf { it.isFile }?.let(Uri::fromFile) }
        val uri = checkNotNull(tree)
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri))
        val projection = arrayOf(Document.COLUMN_DISPLAY_NAME, Document.COLUMN_DOCUMENT_ID)
        resolver.query(children, projection, null, null, null)?.use { cursor ->
            while (cursor.moveToNext()) {
                if (cursor.getString(0) == name)
                    return DocumentsContract.buildDocumentUriUsingTree(uri, cursor.getString(1))
            }
            return null
        }
        unavailable()
    }

    fun checkWritable() {
        if (network != null) return network.checkWritable()
        if (directory != null) return
        val uri = checkNotNull(tree)
        val parent = DocumentsContract.buildDocumentUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri))
        resolver.query(parent, arrayOf(Document.COLUMN_FLAGS), null, null, null)?.use {
            if (!it.moveToFirst() || it.getInt(0) and Document.FLAG_DIR_SUPPORTS_CREATE == 0) unavailable()
        } ?: unavailable()
    }

    private fun part(item: SavedVod) = "nuvio-" + item.view.id + ".part"
    private fun finalName(item: SavedVod) = safeVodFileTitle(item.view.title) + " - " + item.view.id + "." + item.extension

    fun createPart(item: SavedVod): Uri {
        val name = part(item)
        network?.let { return it.create(name) }
        directory?.let {
            val file = native(name)
            if (!file.createNewFile()) throw IOException("Partial download already exists")
            return Uri.fromFile(file)
        }
        val uri = checkNotNull(tree)
        val parent = DocumentsContract.buildDocumentUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri))
        val created = DocumentsContract.createDocument(resolver, parent, "application/octet-stream", name) ?: unavailable()
        if (find(name) != created) {
            DocumentsContract.deleteDocument(resolver, created)
            unavailable()
        }
        return created
    }

    fun partial(item: SavedVod): Uri? = find(part(item))

    fun resumeOffset(uri: Uri): Long {
        if (tree == null) return size(uri)
        // Pipes and read/write providers without random access can only take a fresh copy.
        return try {
            val fd = resolver.openFileDescriptor(uri, "rw") ?: return 0
            android.os.ParcelFileDescriptor.AutoCloseOutputStream(fd).use {
                val size = it.channel.size()
                if (size > 0 && it.channel.position(size).position() == size) size else 0
            }
        } catch (_: IOException) {
            0
        }
    }

    /** Refuse to append if the file changed while opening the HTTP connection. */
    fun append(uri: Uri, offset: Long): OutputStream {
        if (offset <= 0 || size(uri) != offset) throw VodDownloadError(R.string.iptv_od_err_file_changed)
        network?.let { return it.output(uri, offset) }
        if (directory != null) {
            val file = native(File(checkNotNull(uri.path)).name)
            if (Uri.fromFile(file) != uri) unavailable()
            return java.io.FileOutputStream(file, true)
        }
        // "wa" can truncate or ignore append on some document providers. Require a seekable fd.
        val fd = resolver.openFileDescriptor(uri, "rw") ?: unavailable()
        val stream = android.os.ParcelFileDescriptor.AutoCloseOutputStream(fd)
        try {
            if (stream.channel.size() != offset || stream.channel.position(offset).position() != offset)
                throw VodDownloadError(R.string.iptv_od_err_file_changed)
            return stream
        } catch (e: Exception) {
            stream.close()
            throw e
        }
    }

    fun output(uri: Uri): OutputStream {
        network?.let { return it.output(uri) }
        if (directory != null) {
            val file = native(File(checkNotNull(uri.path)).name)
            if (Uri.fromFile(file) != uri) unavailable()
            return file.outputStream()
        }
        return resolver.openOutputStream(uri, "wt") ?: unavailable()
    }

    /** Inspect local tracks before the file gets a playable name. This also catches encrypted MP4
     * with a trailing movie box, which a check of the HTTP headers or first bytes cannot see. */
    fun verifyVideo(uri: Uri) {
        val extractor = MediaExtractor()
        var mediaSource: MediaDataSource? = null
        try {
            if (network == null) {
                resolver.openFileDescriptor(uri, "r")?.use { extractor.setDataSource(it.fileDescriptor) } ?: unavailable()
            } else {
                mediaSource = network.open(uri).mediaSource()
                extractor.setDataSource(mediaSource)
            }
            if (extractor.drmInitData != null || !extractor.psshInfo.isNullOrEmpty())
                throw VodDownloadError(R.string.iptv_od_err_protected)
            var video = false
            for (index in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(index)
                if (format.getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true) video = true
                extractor.selectTrack(index)
                if (extractor.sampleTrackIndex >= 0 && extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_ENCRYPTED != 0)
                    throw VodDownloadError(R.string.iptv_od_err_protected)
                extractor.unselectTrack(index)
            }
            if (!video) throw VodDownloadError(R.string.iptv_od_err_no_video)
        } catch (error: VodDownloadError) {
            throw error
        } catch (_: Exception) {
            throw VodDownloadError(R.string.iptv_od_err_verify)
        } finally {
            extractor.release()
            mediaSource?.close()
        }
    }

    fun publish(item: SavedVod, uri: Uri) {
        val name = finalName(item)
        if (find(name) != null) throw IOException("The destination file already exists")
        network?.let { return it.rename(uri, name) }
        directory?.let {
            if (!native(part(item)).renameTo(native(name))) unavailable()
            return
        }
        val renamed = DocumentsContract.renameDocument(resolver, uri, name)
            ?: throw VodDownloadError(R.string.iptv_od_err_rename)
        if (find(name) != renamed) {
            DocumentsContract.deleteDocument(resolver, renamed)
            unavailable()
        }
    }

    fun saved(item: SavedVod): Uri? = if (item.extension.isEmpty()) null else find(finalName(item))

    fun size(uri: Uri): Long = network?.size(uri)
        ?: directory?.let { native(File(checkNotNull(uri.path)).name).length() }
        ?: resolver.openFileDescriptor(uri, "r")?.use { it.statSize } ?: -1

    fun input(uri: Uri): java.io.InputStream = network?.input(uri) ?: resolver.openInputStream(uri) ?: unavailable()

    fun playbackUri(item: SavedVod, allowed: () -> Boolean): Uri? {
        val file = saved(item) ?: return null
        val share = network ?: return file
        return Uri.parse(VodNetworkPlayback.url(item.extension) { if (allowed()) share.open(file) else null })
    }

    /**
     * The folder is on a FAT32 drive (most USB sticks), which can't hold a file of 4 GB or more.
     * exFAT and NTFS drives have no such limit. False when it can't tell.
     */
    fun fileSizeLimited(): Boolean = runCatching {
        if (isAppId(folderId)) {
            val path = directory?.absolutePath ?: return false
            return File("/proc/mounts").readLines().any { line ->
                val parts = line.split(' ')
                if (parts.size < 3) return@any false
                val point = parts[1]
                val type = parts[2].lowercase()
                (type == "vfat" || type == "msdos" || type == "fat") && (path == point || path.startsWith("$point/"))
            }
        }
        val drive = DriveFolders.parse(folderId)?.drive
            ?: tree?.let { DocumentsContract.getTreeDocumentId(it).substringBefore(':') }
            ?: return false
        if (drive == DriveFolders.PRIMARY || drive.isBlank()) return false
        val mountedAt = if (drive.startsWith("path:")) drive.removePrefix("path:").replace('|', '/') else null
        File("/proc/mounts").readLines().any { line ->
            val parts = line.split(' ')
            if (parts.size < 3) return@any false
            val point = parts[1]
            val type = parts[2].lowercase()
            (type == "vfat" || type == "msdos" || type == "fat") &&
                (if (mountedAt != null) point == mountedAt else point.endsWith("/$drive"))
        }
    }.getOrDefault(false)

    fun clean(item: SavedVod, includeSaved: Boolean) {
        val names = if (!includeSaved || item.extension.isEmpty()) listOf(part(item)) else listOf(part(item), finalName(item))
        for (name in names) {
            val uri = find(name) ?: continue
            if (network != null) {
                network.delete(uri)
            } else {
                val removed = if (directory == null) DocumentsContract.deleteDocument(resolver, uri) else native(name).delete()
                if (!removed) unavailable()
            }
        }
    }

    companion object {
        /** Start of an app-folder download id: "app:<drive>" ("primary" for this device). */
        const val APP_PREFIX = "app:"

        fun isAppId(id: String): Boolean = id.startsWith(APP_PREFIX)

        /** The download folder id for a recordings place's app folder ([RecordingStorage.Choice]). */
        fun appId(choice: RecordingStorage.Choice): String =
            APP_PREFIX + if (choice.isDevice) DriveFolders.PRIMARY else choice.id
    }
}
