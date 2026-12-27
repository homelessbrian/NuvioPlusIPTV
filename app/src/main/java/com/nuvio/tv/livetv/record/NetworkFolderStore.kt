package com.nuvio.tv.livetv.record

import android.content.Context
import android.net.Uri
import com.nuvio.tv.core.profile.ProtectedProfilePreferences
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File

/**
 * The network folder set up for recordings (Settings › Live TV › Recordings). Kept here with
 * the password stored encrypted. The first one set up anywhere is synced (Live TV sync, Logins
 * part, like playlist logins) so other TVs and the phone app start off with it; once a folder
 * is saved on a device, that device keeps its own address (a phone reaching home through
 * Tailscale uses a different one from the TVs). Which storage each TV records to stays its own
 * choice.
 */
object NetworkFolderStore {
    /** The "Save recordings to" choice for the network folder. */
    const val STORAGE_ID = "network"
    /**
     * On the network folder: each recording's details, playlists and join index (and the pieces
     * of one that couldn't be joined). The joined files themselves go in a folder per show.
     */
    const val META_DIR = ".nuvio/recordings"
    /** How much a recording may keep on this device while it waits to be copied, in MB. */
    val BUFFER_CHOICES_MB = listOf(100, 500, 1024, 2048, 4096)
    const val DEFAULT_BUFFER_MB = 1024

    private const val INFO_PREFS = "livetv_network_folder_info"
    /** In [INFO_PREFS]: a folder was saved on this TV, so it keeps its own address. */
    private const val OWN = "own_address"

    @Volatile private var appContext: Context? = null
    @Volatile private var loaded = false
    @Volatile private var cached: NetworkFolderConfig? = null
    @Volatile private var folder: SmbFolder? = null
    @Volatile private var rootPath: String? = null
    @Volatile private var syncPrefs: com.nuvio.tv.livetv.data.LiveTvPreferences? = null
    @Volatile private var syncScope: kotlinx.coroutines.CoroutineScope? = null

    /** The app, once [init] has run (for the recordings server, which has none of its own). */
    internal fun appContext(): Context? = appContext

    fun init(context: Context) {
        if (appContext == null) {
            appContext = context.applicationContext
            // A Full app VPN lets the network folder through (in case it was set up before that existed).
            runCatching { tellVpn(context, config(context)) }
        }
    }

    /** Back to the saved folder's address for the VPN (a Test of another address was left unsaved). */
    fun restoreVpn(context: Context) { runCatching { tellVpn(context, config(context)) } }

    /** The VPN's Full app mode reaches this address directly (home network only; see VpnHomeBypass). */
    internal fun tellVpn(context: Context, config: NetworkFolderConfig?) {
        val host = config?.activeHost?.trim()?.let { h -> if (h.count { it == ':' } == 1) h.substringBefore(':') else h }
        com.nuvio.vpn.android.VpnHomeBypass.set(context.applicationContext, listOfNotNull(host))
    }

    private fun secure(context: Context) =
        ProtectedProfilePreferences(context.applicationContext, "livetv_network_folder", "livetv_network_folder_key")

    private fun info(context: Context) = context.applicationContext.getSharedPreferences(INFO_PREFS, Context.MODE_PRIVATE)

    /** The folder set up, or null. */
    fun config(context: Context): NetworkFolderConfig? {
        init(context)
        if (!loaded) synchronized(this) {
            if (!loaded) {
                cached = runCatching { secure(context).read(0) }.getOrNull()?.let { fromJson(it) }
                loaded = true
            }
        }
        return cached
    }

    /**
     * Keeps the folder in step with the synced copy (once, from the recorder). A folder set up
     * here before it was synced goes into the synced copy; one set up, changed or removed on
     * another device comes in from it.
     */
    fun bindSync(context: Context, prefs: com.nuvio.tv.livetv.data.LiveTvPreferences, scope: kotlinx.coroutines.CoroutineScope) {
        if (syncPrefs != null) return
        syncPrefs = prefs
        syncScope = scope
        val app = context.applicationContext
        scope.launch {
            runCatching {
                if (prefs.networkFolderJson.first() == null) config(app)?.let { prefs.setNetworkFolderJson(toJson(it, includeLocations = false)) }
            }
            prefs.networkFolderJson.collect { json ->
                if (json == null) return@collect
                // Saved on this TV: its own address stays, whatever another device saved.
                if (ownHere(app)) return@collect
                val synced = if (json.isBlank()) null else fromJson(json)
                if (json.isNotBlank() && synced == null) return@collect
                if (synced != config(app)) runCatching { store(app, synced) }
            }
        }
    }

    /**
     * Saves (or with null, forgets) the folder on this TV, which keeps it from then on (another
     * device's address doesn't replace it). The synced copy only starts new devices off: the
     * first folder saved goes into it, and removing the folder it holds empties it. False if it
     * couldn't be saved.
     */
    fun save(context: Context, config: NetworkFolderConfig?): Boolean {
        val before = config(context)
        if (!store(context, config, owned = true)) return false
        val prefs = syncPrefs
        val scope = syncScope
        if (prefs != null && scope != null) scope.launch {
            runCatching {
                val synced = prefs.networkFolderJson.first()
                if (config != null) {
                    if (synced.isNullOrBlank()) prefs.setNetworkFolderJson(toJson(config, includeLocations = false))
                } else if (!synced.isNullOrBlank() && fromJson(synced)?.let { before != null && sameFolder(it, before) } == true) {
                    prefs.setNetworkFolderJson("")
                }
            }
        }
        return true
    }

    /** Restore the device's folder without changing the portable sync seed. */
    internal fun restoreFromBackup(context: Context, config: NetworkFolderConfig): Boolean =
        store(context, config, owned = true)

    /** Switch within the same share while this device keeps both addresses. */
    fun selectLocation(context: Context, away: Boolean): Boolean = synchronized(this) {
        val current = config(context) ?: return@synchronized false
        if (away && current.awayHost.isBlank()) return@synchronized false
        if (away == current.awaySelected) return@synchronized true
        save(context, current.copy(useAway = away))
    }

    /** A folder was saved on this TV (so it keeps its own address). */
    private fun ownHere(context: Context): Boolean = info(context).getBoolean(OWN, false)

    /** The same shared folder (address, share and folder; the login can differ). */
    private fun sameFolder(a: NetworkFolderConfig, b: NetworkFolderConfig): Boolean =
        a.host.trim().equals(b.host.trim(), true) && a.share.trim().equals(b.share.trim(), true) && a.path.trim().equals(b.path.trim(), true)

    /** Saves (or forgets) the folder on this TV only. */
    private fun store(context: Context, config: NetworkFolderConfig?, owned: Boolean = false): Boolean {
        synchronized(this) {
            if (!owned && ownHere(context)) return false
            if (runCatching { secure(context).write(0, config?.let { toJson(it) }) }.isFailure) return false
            if (owned) info(context).edit().putBoolean(OWN, true).apply()
            cached = config
            loaded = true
            folder?.let { old -> if (old.config != config) { closeSoon(old); folder = null } }
            if (config == null) info(context).edit().remove("free").remove("total").apply()
        }
        runCatching { tellVpn(context, config) }
        return true
    }

    /**
     * Closes a connection that's no longer used, on its own thread: closing waits for a connection
     * try under way (seconds when the computer doesn't answer), and the screen must not.
     */
    private fun closeSoon(old: SmbFolder) {
        Thread({ runCatching { old.close() } }, "network-folder-close").start()
    }

    /** The connection to the folder set up, or null when there isn't one. */
    fun folder(context: Context): SmbFolder? {
        init(context)
        synchronized(this) {
            val c = config(context) ?: return null
            folder?.takeIf { it.config == c }?.let { return it }
            folder?.let { closeSoon(it) }
            return SmbFolder(c).also { folder = it }
        }
    }

    fun bufferMb(context: Context): Int = info(context).getInt("buffer_mb", DEFAULT_BUFFER_MB)
    fun setBufferMb(context: Context, mb: Int) { info(context).edit().putInt("buffer_mb", mb).apply() }
    fun bufferBytes(context: Context): Long = bufferMb(context).toLong() * 1024 * 1024

    /** The free space and size last read from the folder (null: not known). */
    fun cachedSpace(context: Context): Pair<Long, Long>? {
        val p = info(context)
        val total = p.getLong("total", 0L)
        return if (total > 0) p.getLong("free", 0L) to total else null
    }

    fun rememberSpace(context: Context, space: Pair<Long, Long>?) {
        val e = info(context).edit()
        if (space == null) e.remove("free").remove("total") else e.putLong("free", space.first).putLong("total", space.second)
        e.apply()
    }

    /**
     * Where network recordings are kept on this device: each one's details and playlists (small),
     * and its newest pieces until they're copied across.
     */
    fun root(context: Context): File {
        val base = RecordingStorage.deviceFolder(context) ?: runCatching { context.getExternalFilesDir(null) }.getOrNull() ?: context.filesDir
        return File(base, "recordings-network").also { rootPath = it.absolutePath }
    }

    /** True for a recording folder that belongs to the network folder. */
    fun isNetworkDir(dir: File): Boolean {
        val r = rootPath ?: appContext?.let { root(it).absolutePath } ?: return false
        return dir.parentFile?.absolutePath == r
    }

    /**
     * A recording's playlist whose pieces aren't all files of their own any more (joined into one
     * file, or on the network folder): the link to play it through the recordings server, which
     * finds each piece. Null for any other file.
     */
    fun playUriFor(uri: Uri): Uri? {
        if (uri.scheme != "file") return null
        val file = File(uri.path ?: return null)
        val dir = file.parentFile ?: return null
        if (!isNetworkDir(dir) && !JoinIndex.exists(dir)) return null
        val url = LiveTvRecordingServer.urlFor(dir.name, dir)
        return Uri.parse(url.substringBeforeLast('/') + "/" + Uri.encode(file.name))
    }

    internal fun toJson(c: NetworkFolderConfig, includeLocations: Boolean = true) = JSONObject().apply {
        put("host", c.host); put("share", c.share); put("path", c.path)
        put("username", c.username); put("password", c.password); put("domain", c.domain)
        if (includeLocations && c.awayHost.isNotBlank()) {
            put("awayHost", c.awayHost)
            put("useAway", c.awaySelected)
        }
    }.toString()

    internal fun fromJson(s: String): NetworkFolderConfig? = runCatching {
        val o = JSONObject(s)
        NetworkFolderConfig(
            host = o.getString("host"), share = o.getString("share"), path = o.optString("path"),
            username = o.optString("username"), password = o.optString("password"), domain = o.optString("domain"),
            awayHost = o.optString("awayHost"), useAway = o.optBoolean("useAway"),
        ).takeIf { it.host.isNotBlank() && it.share.isNotBlank() }
    }.getOrNull()
}

/**
 * network.json in a network recording's folder here: how many bytes of it are on the network
 * folder, how new its details and playlists there are, which network folder it's on, and
 * whether it's another TV's recording (a copy of its details, kept in step with the folder).
 */
internal object NetworkMarker {
    const val NAME = "network.json"

    @Synchronized
    private fun read(dir: File): JSONObject = runCatching { JSONObject(File(dir, NAME).readText()) }.getOrDefault(JSONObject())

    fun bytes(dir: File): Long = read(dir).optLong("bytes")
    fun metaAt(dir: File): Long = read(dir).optLong("metaAt")
    fun folder(dir: File): String = read(dir).optString("folder")
    /** Checksum of the info.json last sent to the network folder (-1: not known, sent before this was kept). */
    fun infoCrc(dir: File): Long = read(dir).optLong("infoCrc", -1L)
    /** Another TV's recording: when its details were last fetched, and when they last changed. */
    fun mirrorCheckedAt(dir: File): Long = read(dir).optLong("checkedAt")
    fun mirrorChangedAt(dir: File): Long = read(dir).optLong("changedAt")
    /** Another TV's recording (this TV only shows it). */
    fun isMirror(dir: File): Boolean = File(dir, NAME).isFile && read(dir).optBoolean("mirror")

    @Synchronized
    fun add(dir: File, n: Long) = write(dir, read(dir).put("bytes", read(dir).optLong("bytes") + n))

    @Synchronized
    fun set(dir: File, bytes: Long) = write(dir, read(dir).put("bytes", bytes))

    @Synchronized
    fun setMetaAt(dir: File, at: Long, folder: String, infoCrc: Long) =
        write(dir, read(dir).put("metaAt", at).put("folder", folder).put("infoCrc", infoCrc))

    @Synchronized
    fun mirrorChecked(dir: File, changed: Boolean) {
        val now = System.currentTimeMillis()
        val o = read(dir).put("checkedAt", now)
        if (changed || o.optLong("changedAt") <= 0L) o.put("changedAt", now)
        write(dir, o)
    }

    @Synchronized
    fun setMirror(dir: File, folder: String) = write(dir, read(dir).put("mirror", true).put("folder", folder))

    @Synchronized
    private fun write(dir: File, o: JSONObject) {
        runCatching {
            val tmp = File(dir, "$NAME.tmp")
            tmp.writeText(o.toString())
            val f = File(dir, NAME)
            if (!tmp.renameTo(f)) { tmp.copyTo(f, overwrite = true); tmp.delete() }
        }
    }
}
