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

    /** A file already found in this folder or one of its album folders (see [albumFolder]). */
    private fun nativeOf(uri: Uri): File {
        val parent = checkNotNull(directory)
        val file = File(checkNotNull(uri.path)).canonicalFile
        if (file.parentFile != parent && file.parentFile?.parentFile != parent) unavailable()
        return file
    }

    private fun albumDir(sub: String): File {
        val parent = checkNotNull(directory)
        val dir = File(parent, sub)
        if (dir.canonicalFile.parentFile != parent || dir.canonicalFile != dir) unavailable()
        return dir
    }

    private fun rootDocument(): Uri {
        val uri = checkNotNull(tree)
        return DocumentsContract.buildDocumentUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri))
    }

    /** The picked folder's child named [name] ([folder] = only folders, else only files), by its document id. */
    private fun treeChild(parentId: String, name: String, folder: Boolean): String? {
        val uri = checkNotNull(tree)
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(uri, parentId)
        val projection = arrayOf(Document.COLUMN_DISPLAY_NAME, Document.COLUMN_DOCUMENT_ID, Document.COLUMN_MIME_TYPE)
        resolver.query(children, projection, null, null, null)?.use { cursor ->
            while (cursor.moveToNext()) {
                if (cursor.getString(0) == name && (cursor.getString(2) == Document.MIME_TYPE_DIR) == folder)
                    return cursor.getString(1)
            }
            return null
        }
        unavailable()
    }

    private fun treeFolder(sub: String, create: Boolean): Uri? {
        val uri = checkNotNull(tree)
        treeChild(DocumentsContract.getTreeDocumentId(uri), sub, folder = true)?.let {
            return DocumentsContract.buildDocumentUriUsingTree(uri, it)
        }
        if (!create) return null
        return DocumentsContract.createDocument(resolver, rootDocument(), Document.MIME_TYPE_DIR, sub) ?: unavailable()
    }

    /** A file in the album folder [sub], or null. */
    private fun findIn(sub: String, name: String): Uri? {
        if (network != null) return network.findIn(sub, name)
        directory?.let { return File(albumDir(sub), name).takeIf { it.isFile }?.let(Uri::fromFile) }
        val folder = treeFolder(sub, create = false) ?: return null
        val id = treeChild(DocumentsContract.getDocumentId(folder), name, folder = false) ?: return null
        return DocumentsContract.buildDocumentUriUsingTree(checkNotNull(tree), id)
    }

    /** Puts the finished file [uri] (named [from] in this folder) into the album folder [sub] as [name]. */
    private fun placeInAlbum(sub: String, uri: Uri, from: String, name: String) {
        if (findIn(sub, name) != null) throw IOException("The destination file already exists")
        network?.let { return it.renameInto(uri, sub, name) }
        directory?.let {
            val dir = albumDir(sub)
            if (!dir.isDirectory && !dir.mkdirs()) unavailable()
            if (!native(from).renameTo(File(dir, name))) unavailable()
            return
        }
        val folder = treeFolder(sub, create = true) ?: unavailable()
        val moved = runCatching { DocumentsContract.moveDocument(resolver, uri, rootDocument(), folder) }.getOrNull()
        if (moved != null) {
            val renamed = DocumentsContract.renameDocument(resolver, moved, name)
                ?: throw VodDownloadError(R.string.iptv_od_err_rename)
            if (findIn(sub, name) != renamed) {
                DocumentsContract.deleteDocument(resolver, renamed)
                unavailable()
            }
            return
        }
        // Some folder apps can't move files: copy it into the album folder, then remove the original.
        val copy = DocumentsContract.createDocument(resolver, folder, "application/octet-stream", name) ?: unavailable()
        var copied = false
        try {
            (resolver.openInputStream(uri) ?: unavailable()).use { input ->
                (resolver.openOutputStream(copy, "w") ?: unavailable()).use { output -> input.copyTo(output, 256 * 1024) }
            }
            if (findIn(sub, name) != copy) unavailable()
            copied = true
        } finally {
            if (!copied) runCatching { DocumentsContract.deleteDocument(resolver, copy) }
        }
        DocumentsContract.deleteDocument(resolver, uri)
    }

    private fun removeAlbumIfEmpty(sub: String) {
        try {
            if (network != null) {
                network.removeFolderIfEmpty(sub)
            } else if (directory != null) {
                val dir = albumDir(sub)
                if (dir.isDirectory && dir.list().isNullOrEmpty()) dir.delete()
            } else {
                val folder = treeFolder(sub, create = false) ?: return
                val children = DocumentsContract.buildChildDocumentsUriUsingTree(checkNotNull(tree), DocumentsContract.getDocumentId(folder))
                val empty = resolver.query(children, arrayOf(Document.COLUMN_DOCUMENT_ID), null, null, null)?.use { it.count == 0 } == true
                if (empty) DocumentsContract.deleteDocument(resolver, folder)
            }
        } catch (_: Exception) {
            // A leftover empty folder does no harm.
        }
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

    /**
     * A Music song with an album is saved in that album's own folder ("Artist - Album"), named by
     * its title. Everything else (and songs with no album) sits in the download folder itself.
     */
    private fun albumFolder(item: SavedVod): String? {
        if (!item.view.song || item.view.album.isBlank()) return null
        val name = listOf(item.view.artist, item.view.album).map { it.trim() }.filter { it.isNotEmpty() }.distinct().joinToString(" - ")
        return name.replace(Regex("""[\\/:*?"<>|\p{Cntrl}]"""), " ").trim(' ', '.').take(80).trimEnd().ifBlank { null }
    }
    private fun songName(item: SavedVod) = safeVodFileTitle(item.view.show.ifBlank { item.view.title }) + " - " + item.view.id + "." + item.extension

    fun createPart(item: SavedVod): Uri = createNamed(part(item))

    /** A NuTube video's picture ([VIDEO_PART]) or sound ([AUDIO_PART]) file, while it downloads. */
    private fun streamName(item: SavedVod, kind: String) = "nuvio-" + item.view.id + "." + kind + ".part"
    fun streamPart(item: SavedVod, kind: String): Uri? = find(streamName(item, kind))
    fun createStreamPart(item: SavedVod, kind: String): Uri = createNamed(streamName(item, kind))

    /** Removes a NuTube video's two downloaded files (once they're joined, or the download is removed). */
    fun cleanVideoParts(item: SavedVod) {
        for (kind in listOf(VIDEO_PART, AUDIO_PART)) streamPart(item, kind)?.let(::deleteNamed)
    }

    /** Removes one file of this folder found by [find]. */
    fun deleteNamed(uri: Uri) {
        if (network != null) { network.delete(uri); return }
        val removed = if (directory == null) DocumentsContract.deleteDocument(resolver, uri)
            else native(File(checkNotNull(uri.path)).name).delete()
        if (!removed) unavailable()
    }

    /** Points [extractor] at [uri]; close what this returns once the extractor is released. */
    fun openForExtractor(uri: Uri, extractor: MediaExtractor): java.io.Closeable {
        if (network != null) {
            val source = network.open(uri).mediaSource()
            try { extractor.setDataSource(source) } catch (e: Exception) { source.close(); throw e }
            return source
        }
        val fd = resolver.openFileDescriptor(uri, "r") ?: unavailable()
        try { extractor.setDataSource(fd.fileDescriptor) } catch (e: Exception) { fd.close(); throw e }
        return fd
    }

    /**
     * An MP4 writer straight into [uri] (a part made by [createPart]), with what to close after it; null when this
     * folder can't be written that way (a network folder, a picker folder on Android 7), so it's made on this device first.
     */
    fun muxerInto(uri: Uri): Pair<android.media.MediaMuxer, java.io.Closeable?>? {
        val mp4 = android.media.MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4
        if (directory != null) {
            val file = native(File(checkNotNull(uri.path)).name)
            if (Uri.fromFile(file) != uri) unavailable()
            return android.media.MediaMuxer(file.path, mp4) to null
        }
        if (network != null || android.os.Build.VERSION.SDK_INT < 26) return null
        val fd = runCatching { resolver.openFileDescriptor(uri, "rw") }.getOrNull() ?: return null
        return try {
            android.media.MediaMuxer(fd.fileDescriptor, mp4) to fd
        } catch (_: Exception) {
            fd.close()
            null
        }
    }

    private fun createNamed(name: String): Uri {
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
        albumFolder(item)?.let { return placeInAlbum(it, uri, part(item), songName(item)) }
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

    /** Gives a downloaded stream part ([kind]) its finished name, like [publish] does for the main part. */
    fun publishStream(item: SavedVod, kind: String) {
        val uri = streamPart(item, kind) ?: unavailable()
        albumFolder(item)?.let { return placeInAlbum(it, uri, streamName(item, kind), songName(item)) }
        val name = finalName(item)
        if (find(name) != null) throw IOException("The destination file already exists")
        network?.let { return it.rename(uri, name) }
        directory?.let {
            if (!native(streamName(item, kind)).renameTo(native(name))) unavailable()
            return
        }
        val renamed = DocumentsContract.renameDocument(resolver, uri, name)
            ?: throw VodDownloadError(R.string.iptv_od_err_rename)
        if (find(name) != renamed) {
            DocumentsContract.deleteDocument(resolver, renamed)
            unavailable()
        }
    }

    /** A song: it must hold a sound track and not be locked (like [verifyVideo] for films). */
    fun verifyAudio(uri: Uri) {
        val extractor = MediaExtractor()
        var source: java.io.Closeable? = null
        try {
            source = openForExtractor(uri, extractor)
            if (extractor.drmInitData != null || !extractor.psshInfo.isNullOrEmpty())
                throw VodDownloadError(R.string.iptv_od_err_protected)
            val sound = (0 until extractor.trackCount).any {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            }
            if (!sound) throw VodDownloadError(R.string.nutube_dl_err_sound)
        } catch (error: VodDownloadError) {
            throw error
        } catch (_: Exception) {
            throw VodDownloadError(R.string.iptv_od_err_verify)
        } finally {
            extractor.release()
            runCatching { source?.close() }
        }
    }

    fun saved(item: SavedVod): Uri? {
        if (item.extension.isEmpty()) return null
        albumFolder(item)?.let { sub -> findIn(sub, songName(item))?.let { return it } }
        return find(finalName(item))
    }

    fun size(uri: Uri): Long = network?.size(uri)
        ?: directory?.let { nativeOf(uri).length() }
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
        val names = (if (!includeSaved || item.extension.isEmpty()) listOf(part(item)) else listOf(part(item), finalName(item))) +
            when (item.catalog) {
                is CatalogDownloadSource.YouTube -> listOf(streamName(item, VIDEO_PART), streamName(item, AUDIO_PART))
                is CatalogDownloadSource.Song -> listOf(streamName(item, AUDIO_PART))
                else -> emptyList()
            }
        for (name in names) {
            val uri = find(name) ?: continue
            if (network != null) {
                network.delete(uri)
            } else {
                val removed = if (directory == null) DocumentsContract.deleteDocument(resolver, uri) else native(name).delete()
                if (!removed) unavailable()
            }
        }
        val sub = albumFolder(item)
        if (sub != null && includeSaved && item.extension.isNotEmpty()) {
            findIn(sub, songName(item))?.let { uri ->
                if (network != null) network.delete(uri)
                else if (!(if (directory == null) DocumentsContract.deleteDocument(resolver, uri) else nativeOf(uri).delete())) unavailable()
            }
            // The album's folder goes with its last song.
            removeAlbumIfEmpty(sub)
        }
    }

    companion object {
        /** Start of an app-folder download id: "app:<drive>" ("primary" for this device). */
        const val APP_PREFIX = "app:"
        /** A NuTube video's picture and sound files while they download (see [streamPart]). */
        const val VIDEO_PART = "video"
        const val AUDIO_PART = "audio"

        fun isAppId(id: String): Boolean = id.startsWith(APP_PREFIX)

        /** Whether the folder itself answers now. False = its drive or network folder isn't there, or access is gone. */
        fun reachable(context: Context, folderId: String): Boolean = runCatching {
            val files = VodDownloadFiles(context, folderId)
            files.network?.find("nuvio-check")
            files.tree?.let {
                val there = files.resolver.query(files.rootDocument(), arrayOf(Document.COLUMN_DOCUMENT_ID), null, null, null)
                    ?.use { c -> c.moveToFirst() }
                if (there != true) files.unavailable()
            }
        }.isSuccess

        /** The download folder id for a recordings place's app folder ([RecordingStorage.Choice]). */
        fun appId(choice: RecordingStorage.Choice): String =
            APP_PREFIX + if (choice.isDevice) DriveFolders.PRIMARY else choice.id
    }
}
