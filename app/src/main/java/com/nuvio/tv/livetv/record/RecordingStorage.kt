package com.nuvio.tv.livetv.record

import android.content.Context
import android.os.Environment
import android.os.storage.StorageManager
import java.io.File
import java.util.Locale
import com.nuvio.tv.R
import com.nuvio.tv.livetv.inAppLanguage
import kotlinx.coroutines.launch

/**
 * The places recordings can be saved: this device, and each USB drive (or SD card) that's
 * plugged in. Each one uses the app's own folder on that drive, which needs no permission and
 * no folder picker. A drive is remembered by its id, so it's found again when plugged back in.
 */
object RecordingStorage {
    data class Choice(
        /** "" for this device, else the drive's id. */
        val id: String,
        val label: String,
        /** The recordings folder on it. */
        val dir: File,
        val freeBytes: Long,
        val totalBytes: Long
    ) {
        val isDevice: Boolean get() = id.isEmpty()
        /** The network folder (its free space is what it last said; total 0 = not known). */
        val isNetwork: Boolean get() = id == NetworkFolderStore.STORAGE_ID
        /** A folder the user picked on a drive ([DriveFolders]); recordings go straight into it. */
        val isFolder: Boolean get() = DriveFolders.isFolderId(id)
        /** Where Pause and Rewind Anytime keeps its buffer when this is the chosen place. */
        val timeshiftDir: File get() =
            if (isFolder) File(dir, ".timeshift") else File(dir.parentFile ?: dir, "timeshift")
    }

    /**
     * The app's own folder on this device and on every drive. Asking makes Android look at every
     * drive, which waits for one that's asleep to spin up: never call this on the main thread.
     * It's asked through a context of its own, because Android holds a lock on the one it's asked
     * through and the rest of the app would wait there for its files and settings.
     */
    internal fun appFolders(context: Context): List<File?> = runCatching {
        val own = runCatching { context.createConfigurationContext(android.content.res.Configuration(context.resources.configuration)) }.getOrNull() ?: context
        own.getExternalFilesDirs(null).toList()
    }.getOrDefault(emptyList())

    /**
     * The app's own folder in this device's storage, found without waking any drive (Android's
     * own call looks at all of them even when only this one is wanted). Null if it isn't there.
     */
    internal fun deviceFolder(context: Context): File? = runCatching {
        File(Environment.getExternalStorageDirectory().absolutePath, "Android/data/${context.packageName}/files").takeIf { it.isDirectory }
    }.getOrNull()

    /** This device, without waking any drive when its folder is already there. */
    private fun device(context: Context): Choice {
        val base = (deviceFolder(context) ?: appFolders(context).firstOrNull())
            ?.takeIf { runCatching { Environment.getExternalStorageState(it) == Environment.MEDIA_MOUNTED }.getOrDefault(true) }
            ?: context.filesDir
        return Choice(
            id = "",
            label = context.inAppLanguage().getString(R.string.iptv_storage_this_device),
            dir = File(base, "recordings"),
            freeBytes = runCatching { base.usableSpace }.getOrDefault(0L),
            totalBytes = runCatching { base.totalSpace }.getOrDefault(0L)
        )
    }

    /** Every place recordings can go right now (this device first). Can wait for a sleeping drive. */
    fun choices(context: Context): List<Choice> {
        val displayContext = context.inAppLanguage()
        val sm = context.getSystemService(Context.STORAGE_SERVICE) as? StorageManager
        val dirs = appFolders(context)
        val out = ArrayList<Choice>()
        dirs.forEachIndexed { i, base ->
            if (base == null) return@forEachIndexed
            val mounted = runCatching { Environment.getExternalStorageState(base) == Environment.MEDIA_MOUNTED }.getOrDefault(i == 0)
            if (!mounted) return@forEachIndexed
            val vol = runCatching { sm?.getStorageVolume(base) }.getOrNull()
            val primary = i == 0 || vol?.isPrimary == true
            val id = if (primary) "" else (vol?.uuid ?: base.absolutePath)
            val label = if (primary) displayContext.getString(R.string.iptv_storage_this_device)
                else runCatching { vol?.getDescription(context) }.getOrNull()?.takeIf { it.isNotBlank() } ?: displayContext.getString(R.string.iptv_storage_usb_drive)
            out += Choice(
                id = id,
                label = label,
                dir = File(base, "recordings"),
                freeBytes = runCatching { base.usableSpace }.getOrDefault(0L),
                totalBytes = runCatching { base.totalSpace }.getOrDefault(0L)
            )
        }
        // Drives Android has mounted but didn't hand the app a folder on in the list above. That
        // folder is made on first ask, and on some boxes the first ask after plugging a drive in
        // (or for big, slow-to-wake drives) comes back empty; asking for the drive's folder
        // directly usually works.
        for (vol in volumes(sm)) {
            if (vol.isPrimary || !vol.isRemovable) continue
            if (vol.state != Environment.MEDIA_MOUNTED) continue
            val id = vol.uuid ?: continue
            if (out.any { it.id == id }) continue
            val base = appFolderOn(context, vol) ?: continue
            out += Choice(
                id = id,
                label = runCatching { vol.getDescription(context) }.getOrNull()?.takeIf { it.isNotBlank() } ?: displayContext.getString(R.string.iptv_storage_usb_drive),
                dir = File(base, "recordings"),
                freeBytes = runCatching { base.usableSpace }.getOrDefault(0L),
                totalBytes = runCatching { base.totalSpace }.getOrDefault(0L)
            )
        }
        if (out.none { it.isDevice }) {
            val f = File(context.filesDir, "recordings")
            out.add(0, Choice("", displayContext.getString(R.string.iptv_storage_this_device), f, runCatching { context.filesDir.usableSpace }.getOrDefault(0L), runCatching { context.filesDir.totalSpace }.getOrDefault(0L)))
        }
        // Folders picked on a drive (needs "All files access"; drives must be plugged in).
        if (DriveFolders.hasAccess(context)) {
            val drives = DriveFolders.drives(context)
            for (saved in DriveFolders.saved(context)) {
                val drive = drives.firstOrNull { it.id == saved.drive } ?: continue
                val dir = DriveFolders.dirOf(context, saved, drives) ?: continue
                val name = if (saved.path.isEmpty()) "" else " › " + saved.path.substringAfterLast('/')
                val driveName = if (drive.primary) displayContext.getString(R.string.iptv_storage_this_device) else drive.label
                out += Choice(
                    id = saved.id,
                    label = driveName + name,
                    dir = dir,
                    freeBytes = runCatching { drive.root.usableSpace }.getOrDefault(0L),
                    totalBytes = runCatching { drive.root.totalSpace }.getOrDefault(0L)
                )
            }
        }
        // The network folder, when one is set up (Settings › Live TV › Recordings).
        NetworkFolderStore.config(context)?.let { cfg ->
            val space = NetworkFolderStore.cachedSpace(context)
            out += Choice(
                id = NetworkFolderStore.STORAGE_ID,
                label = displayContext.getString(R.string.iptv_storage_network_folder, cfg.activeHost),
                dir = NetworkFolderStore.root(context),
                freeBytes = space?.first ?: 0L,
                totalBytes = space?.second ?: 0L
            )
        }
        return out.distinctBy { it.id }
    }

    /**
     * One place in the lists people see (Save Recordings To, Move To): this device, each drive
     * once, and the network folder. A drive can hold more than one [Choice] (the app's own folder
     * and any folders picked on it); [choice] is the one this place stands for right now, or null
     * for a drive plugged in with nothing set up on it yet (pick a folder to use it).
     */
    data class Place(
        /** "primary" for this device, the drive's id ([DriveFolders.idOf]), or the network folder's id. */
        val key: String,
        val label: String,
        val freeBytes: Long,
        val totalBytes: Long,
        val choice: Choice?,
        /** The app's own folder on it (this device's own storage for "primary"). */
        val appFolder: Choice?,
        /** Folders picked on it. */
        val folders: List<Choice>
    ) {
        val isDevice: Boolean get() = key == DriveFolders.PRIMARY
        val isNetwork: Boolean get() = key == NetworkFolderStore.STORAGE_ID
        val isDrive: Boolean get() = !isDevice && !isNetwork
        /** Everything on this place recordings can be saved in. */
        val all: List<Choice> get() = listOfNotNull(appFolder) + folders
    }

    /**
     * [choices] grouped so each drive shows once. [current] is where new recordings go now: when
     * it's on a drive, that drive stands for it; otherwise a drive stands for the folder last used
     * on it ([DriveFolders.lastUsed]), else its newest picked folder, else the app's own folder.
     */
    fun places(context: Context, current: String, all: List<Choice> = choices(context)): List<Place> {
        val displayContext = context.inAppLanguage()
        val drives = DriveFolders.drives(context)
        fun driveKeyOf(c: Choice): String = when {
            c.isNetwork -> NetworkFolderStore.STORAGE_ID
            c.isDevice -> DriveFolders.PRIMARY
            c.isFolder -> DriveFolders.parse(c.id)?.drive ?: c.id
            else -> drives.firstOrNull { d -> !d.primary && (d.id == c.id || DriveFolders.pathOn(d, c.dir) != null) }?.id ?: c.id
        }
        val groups = LinkedHashMap<String, MutableList<Choice>>()
        all.forEach { c -> groups.getOrPut(driveKeyOf(c)) { ArrayList() } += c }
        // Drives plugged in with nothing on them yet: shown so a folder can be picked (Android 11+).
        if (DriveFolders.supported()) {
            drives.filter { !it.primary && it.id !in groups && DriveFolders.canBrowse(it) }.forEach { groups[it.id] = ArrayList() }
        }
        val out = groups.map { (key, list) ->
            val app = list.firstOrNull { !it.isFolder && !it.isNetwork }
            val folders = list.filter { it.isFolder }
            val drive = drives.firstOrNull { it.id == key }
            val choice = list.firstOrNull { it.id == current }
                ?: DriveFolders.lastUsed(context, key)?.let { id -> list.firstOrNull { it.id == id } }
                ?: folders.lastOrNull()
                ?: app
                ?: list.firstOrNull { it.isNetwork }
            val label = when {
                key == DriveFolders.PRIMARY -> displayContext.getString(R.string.iptv_storage_this_device)
                key == NetworkFolderStore.STORAGE_ID -> list.firstOrNull()?.label.orEmpty()
                app != null -> app.label
                drive != null -> drive.label
                else -> folders.firstOrNull()?.label?.substringBefore(" › ").orEmpty()
            }
            val free = choice ?: list.firstOrNull()
            Place(
                key = key,
                label = label,
                freeBytes = free?.freeBytes ?: drive?.let { runCatching { it.root.usableSpace }.getOrDefault(0L) } ?: 0L,
                totalBytes = free?.totalBytes ?: drive?.let { runCatching { it.root.totalSpace }.getOrDefault(0L) } ?: 0L,
                choice = choice,
                appFolder = app,
                folders = folders
            )
        }
        // This device first, the network folder last.
        return out.sortedBy { if (it.isDevice) 0 else if (it.isNetwork) 2 else 1 }
    }

    /** The folder name to show for a picked folder ("Nuvio Recordings"), or null for the drive's top level. */
    fun folderName(c: Choice): String? = DriveFolders.parse(c.id)?.path?.takeIf { it.isNotEmpty() }?.substringAfterLast('/')

    /** A drive Android can see but recordings can't go to, and why (shown in the drive list). */
    data class Problem(val label: String, val reason: String)

    /**
     * Drives plugged in that can't be used, with the reason, so the drive list can say why one
     * is missing instead of just leaving it out.
     */
    fun problems(context: Context): List<Problem> {
        val displayContext = context.inAppLanguage()
        val sm = context.getSystemService(Context.STORAGE_SERVICE) as? StorageManager
        val usable = choices(context).flatMap { c ->
            // A drive with a picked folder on it is usable too.
            listOfNotNull(c.id, DriveFolders.parse(c.id)?.drive)
        }.toSet()
        return volumes(sm).filter { it.isRemovable && !it.isPrimary && (it.uuid == null || it.uuid !in usable) && DriveFolders.idOf(it) !in usable }
            .mapNotNull { vol ->
                val label = runCatching { vol.getDescription(context) }.getOrNull()?.takeIf { it.isNotBlank() } ?: displayContext.getString(R.string.iptv_storage_usb_drive)
                val reason = when (vol.state) {
                    Environment.MEDIA_MOUNTED_READ_ONLY ->
                        displayContext.getString(R.string.iptv_storage_read_only)
                    Environment.MEDIA_UNMOUNTABLE, Environment.MEDIA_NOFS ->
                        displayContext.getString(R.string.iptv_storage_unsupported_format)
                    Environment.MEDIA_CHECKING, Environment.MEDIA_UNMOUNTED, Environment.MEDIA_EJECTING ->
                        displayContext.getString(R.string.iptv_storage_not_ready)
                    // Shown in the list as a drive to pick a folder on (Android 11 and newer).
                    Environment.MEDIA_MOUNTED ->
                        if (DriveFolders.supported()) null else displayContext.getString(R.string.iptv_storage_no_app_folder)
                    Environment.MEDIA_REMOVED, Environment.MEDIA_BAD_REMOVAL -> null
                    else -> displayContext.getString(R.string.iptv_storage_unusable_state, vol.state)
                } ?: return@mapNotNull null
                Problem(label, reason)
            }
    }

    private fun volumes(sm: StorageManager?): List<android.os.storage.StorageVolume> =
        runCatching { sm?.storageVolumes.orEmpty() }.getOrDefault(emptyList())

    /** The app's own folder on a drive (no permission needed), made if it isn't there yet. */
    private fun appFolderOn(context: Context, vol: android.os.storage.StorageVolume): File? {
        // Asking again often makes the folder the first ask didn't.
        appFolders(context).forEach { base ->
            if (base != null && runCatching { (context.getSystemService(Context.STORAGE_SERVICE) as StorageManager).getStorageVolume(base)?.uuid }.getOrNull() == vol.uuid) {
                return base
            }
        }
        if (android.os.Build.VERSION.SDK_INT < 30) return null
        val root = runCatching { vol.directory }.getOrNull() ?: return null
        val dir = File(root, "Android/data/${context.packageName}/files")
        return dir.takeIf { runCatching { (it.isDirectory || it.mkdirs()) && it.canWrite() }.getOrDefault(false) }
    }

    /** The place for [id], or this device if that drive isn't plugged in. */
    fun resolve(context: Context, id: String): Choice {
        if (id.isEmpty()) return device(context)
        val all = choices(context)
        return all.firstOrNull { it.id == id } ?: all.first { it.isDevice }
    }

    fun sizeLabel(bytes: Long): String = sizeLabel(bytes, Locale.US)

    /** UI callers may use the app locale; existing callers retain their US-format output. */
    fun sizeLabel(bytes: Long, locale: Locale): String = when {
        bytes >= 1024L * 1024 * 1024 -> String.format(locale, "%.1f GB", bytes / (1024.0 * 1024 * 1024))
        bytes >= 1024L * 1024 -> String.format(locale, "%.0f MB", bytes / (1024.0 * 1024))
        else -> String.format(locale, "%d KB", bytes / 1024)
    }

    /** UI callers: the units come from resources, in the app's language. */
    fun sizeLabel(context: Context, bytes: Long): String {
        val c = context.inAppLanguage()
        return when {
            bytes >= 1024L * 1024 * 1024 -> c.inAppLanguage().getString(R.string.iptv_size_gb, bytes / (1024.0 * 1024 * 1024))
            bytes >= 1024L * 1024 -> c.inAppLanguage().getString(R.string.iptv_size_mb, bytes / (1024.0 * 1024))
            else -> c.inAppLanguage().getString(R.string.iptv_size_kb, bytes / 1024)
        }
    }
}

/**
 * Where you'd got to in each recording, so it carries on from there next time (saved by Nuvio's
 * player while a recording plays; kept out of Continue Watching and your watch history).
 *
 * Each entry also records when it last changed, and a copy is kept in Live TV's synced settings
 * ("recording_watched"), so the newest spot (or watched tick) follows the recording to every TV and
 * phone on the same account. Stored value: "position,length,time", "W,time" (watched) or
 * "X,time" (cleared, kept so the clearing syncs too).
 */
object RecordingResume {
    private const val PREFS = "livetv_recording_resume"
    const val CONTENT_TYPE = "recording"
    private const val PREFIX = "rec:"
    /** Synced copy of the saved spots (a JSON object: recording id → value). */
    const val SYNC_KEY = "recording_watched"
    private const val WATCHED = "W"
    private const val CLEARED = "X"
    private const val MIRROR_DELAY_MS = 60_000L
    private const val FORGET_CLEARED_AFTER_MS = 90L * 24 * 3600 * 1000

    fun contentIdFor(recordingId: String) = PREFIX + recordingId
    fun isRecording(contentType: String?) = contentType.equals(CONTENT_TYPE, ignoreCase = true)

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO)
    private val mirrorLock = Any()
    private val mirrorPending = HashSet<String>()
    @Volatile private var syncStarted = false

    /** When an entry last changed (0 for entries saved before times were kept). */
    private fun stamp(v: String?): Long {
        val p = v?.split(',') ?: return 0L
        // "position,length,time", or "W,time" / "X,time"; the older "position,length" has no time.
        val needed = if (p[0] == WATCHED || p[0] == CLEARED) 2 else 3
        return if (p.size >= needed) p[needed - 1].toLongOrNull() ?: 0L else 0L
    }

    fun save(context: Context, contentId: String?, positionMs: Long, durationMs: Long) {
        val id = contentId?.removePrefix(PREFIX) ?: return
        // Near the end counts as watched: start from the beginning next time.
        val done = durationMs > 0 && positionMs >= durationMs - 60_000L
        val now = System.currentTimeMillis()
        runCatching {
            prefs(context).edit().apply {
                if (done) putString(id, "$WATCHED,$now") else putString(id, "$positionMs,$durationMs,$now")
            }.apply()
        }
        mirror(context, id, now = done)
    }

    /** Watched to the end (or marked as watched). */
    fun isWatched(context: Context, recordingId: String): Boolean =
        runCatching { prefs(context).getString(recordingId, null)?.substringBefore(',') == WATCHED }.getOrDefault(false)

    fun markWatched(context: Context, recordingId: String) {
        runCatching { prefs(context).edit().putString(recordingId, "$WATCHED,${System.currentTimeMillis()}").apply() }
        mirror(context, recordingId, now = true)
    }

    /** Position and length, or null if not started (or finished). */
    fun load(context: Context, contentId: String?): Pair<Long, Long>? {
        val id = contentId?.removePrefix(PREFIX) ?: return null
        val v = runCatching { prefs(context).getString(id, null) }.getOrNull() ?: return null
        val p = v.split(',')
        val pos = p.getOrNull(0)?.toLongOrNull() ?: return null
        return pos to (p.getOrNull(1)?.toLongOrNull() ?: 0L)
    }

    fun clear(context: Context, recordingId: String) {
        runCatching { prefs(context).edit().putString(recordingId, "$CLEARED,${System.currentTimeMillis()}").apply() }
        mirror(context, recordingId, now = true)
    }

    // ---------------------------------------------------------------- sync with other devices

    /**
     * Starts keeping this device's spots and the synced copy the same (once). The synced copy comes
     * from, and goes to, the other TVs and phones on the account through Live TV's account sync.
     */
    fun startSync(context: Context, synced: kotlinx.coroutines.flow.Flow<String>, write: suspend ((String) -> String) -> Unit) {
        if (syncStarted) return
        syncStarted = true
        writeSynced = write
        val app = context.applicationContext
        scope.launch {
            var first = true
            synced.collect { raw ->
                val changedHere = runCatching { applySynced(app, raw) }.getOrDefault(false)
                // Spots this device has that the synced copy lacks (or has older): send them up.
                if (first || changedHere) runCatching { write { current -> merged(app, current) } }
                first = false
            }
        }
    }

    /** Takes in the synced copy: whatever changed later than this device's own entry wins. */
    private fun applySynced(context: Context, raw: String): Boolean {
        if (raw.isBlank()) return false
        val remote = runCatching { org.json.JSONObject(raw) }.getOrNull() ?: return false
        val p = prefs(context)
        var edit: android.content.SharedPreferences.Editor? = null
        remote.keys().forEach { id ->
            val r = remote.optString(id).takeIf { it.isNotBlank() } ?: return@forEach
            val l = p.getString(id, null)
            if (stamp(r) > stamp(l) && r != l) {
                if (edit == null) edit = p.edit()
                edit!!.putString(id, r)
            }
        }
        edit?.apply()
        return edit != null
    }

    /** The synced copy [current] with this device's newer entries added (old entries get a time now). */
    private fun merged(context: Context, current: String): String {
        val out = runCatching { org.json.JSONObject(current.ifBlank { "{}" }) }.getOrDefault(org.json.JSONObject())
        val p = prefs(context)
        val now = System.currentTimeMillis()
        var upgraded: android.content.SharedPreferences.Editor? = null
        p.all.forEach { (id, any) ->
            var v = any as? String ?: return@forEach
            if (stamp(v) == 0L) {
                // Saved before times were kept: it counts as changed now, so it syncs up once.
                v = "$v,$now"
                if (upgraded == null) upgraded = p.edit()
                upgraded!!.putString(id, v)
            }
            if (stamp(v) > stamp(out.optString(id))) out.put(id, v)
        }
        upgraded?.apply()
        // Cleared entries stop being kept after a while (they only exist so the clearing syncs).
        out.keys().asSequence().toList().forEach { id ->
            val v = out.optString(id)
            if (v.substringBefore(',') == CLEARED && now - stamp(v) > FORGET_CLEARED_AFTER_MS) out.remove(id)
        }
        return out.toString()
    }

    /** Puts [id]'s entry in the synced copy: at once for watched/cleared, within a minute for a position. */
    private fun mirror(context: Context, id: String, now: Boolean) {
        val app = context.applicationContext
        if (!syncStarted) return
        if (!now) {
            synchronized(mirrorLock) { if (!mirrorPending.add(id)) return }
        }
        scope.launch {
            if (!now) kotlinx.coroutines.delay(MIRROR_DELAY_MS)
            synchronized(mirrorLock) { mirrorPending.remove(id) }
            runCatching {
                val value = prefs(app).getString(id, null) ?: return@launch
                writeSynced?.invoke { current ->
                    val o = runCatching { org.json.JSONObject(current.ifBlank { "{}" }) }.getOrDefault(org.json.JSONObject())
                    if (stamp(value) > stamp(o.optString(id))) o.put(id, value)
                    o.toString()
                }
            }
        }
    }

    @Volatile private var writeSynced: (suspend ((String) -> String) -> Unit)? = null
}
