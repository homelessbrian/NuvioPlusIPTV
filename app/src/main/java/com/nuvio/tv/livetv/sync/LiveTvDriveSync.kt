package com.nuvio.tv.livetv.sync

import com.nuvio.tv.settings.sharing.SharedLists
import com.nuvio.tv.settings.sharing.SharingTransfer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import android.content.Context
import androidx.annotation.StringRes
import com.nuvio.tv.R
import com.nuvio.tv.core.util.withAppLocale
import android.os.Build
import android.util.Base64
import android.util.Log
import com.nuvio.tv.BuildConfig
import com.nuvio.tv.livetv.data.LiveTvPreferences
import com.nuvio.tv.livetv.data.LiveTvRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import com.nuvio.tv.livetv.data.ForkHttp

/** What the settings screen shows. */
data class DriveSyncState(
    val available: Boolean = false,
    val connected: Boolean = false,
    val email: String? = null,
    val autoSync: Boolean = true,
    val busy: Boolean = false,
    val message: String? = null,
    val lastSyncMs: Long = 0L,
    /** Set while signing in: show this code and address to the user. */
    val signIn: SignInPrompt? = null
)

/** [qrUrl] is what the QR code opens: a link with the code filled in if Google gives one. */
data class SignInPrompt(val userCode: String, val url: String, val qrUrl: String, val expiresAtMs: Long)

/**
 * Syncs the Live TV setup through the user's own Google Drive.
 *
 * The data goes in Drive's hidden app data folder (scope drive.appdata): it lives in the user's
 * Drive, only this app can read it, and nothing is stored anywhere else. Sign-in uses Google's
 * "TVs and limited input devices" flow: the TV shows a code, the user approves on their phone.
 * Sync is "newest wins": changes are backed up shortly after they happen, and a newer copy from
 * another TV is applied when the app starts or when you tap Restore.
 */
@Singleton
class LiveTvDriveSync @Inject constructor(
    @ApplicationContext private val context: Context,
    private val prefs: LiveTvPreferences,
    private val repository: LiveTvRepository
) {
    private fun text(@StringRes id: Int, vararg args: Any): String = context.withAppLocale().getString(id, *args)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val store = context.applicationContext.getSharedPreferences("livetv_drive_sync", Context.MODE_PRIVATE)
    private val mutex = Mutex()
    private val http = ForkHttp.builder()
        // IPv4 first, like Nuvio's own connections: many VPNs (and some routers) leave IPv6
        // half working, and each Google address then hung until it timed out.
        .dns(com.nuvio.tv.core.network.IPv4FirstDns(com.nuvio.tv.livetv.data.ForkDns.app))
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    private val clientId = BuildConfig.GOOGLE_DRIVE_CLIENT_ID
    private val clientSecret = BuildConfig.GOOGLE_DRIVE_CLIENT_SECRET

    private val _state = MutableStateFlow(loadState())
    val state: StateFlow<DriveSyncState> = _state.asStateFlow()

    private var started = false
    private var signInJob: Job? = null
    // A late Drive response belongs only to the sign-in that started the operation.
    @kotlin.concurrent.Volatile private var connection = Any()
    private var accessToken: String? = null
    private var accessTokenExpiresAt = 0L
    /** True while a restored setup is being written, so it isn't backed up straight back. */
    @Volatile private var applying = false
    /** When a restore or sync last wrote this TV's setup (its own changes come after that). */
    @Volatile private var appliedAtMs = 0L
    /** True while Google sign-in is only to bring the backup over to the Nuvio account (not to keep Drive synced). */
    @Volatile private var importOnly = false
    /** Called when an import-only sign-in finishes: the Nuvio account sync takes the backup from here. */
    @Volatile var importListener: (() -> Unit)? = null

    /** The copy in Google Drive: when it was saved, on which TV, and whether that was this one. */
    data class BackupInfo(val savedAtMs: Long, val device: String, val fromThisTv: Boolean)

    /** About the saved copy, for the restore prompt (null: none, or Drive couldn't be reached). */
    suspend fun backupInfo(): BackupInfo? = withContext(Dispatchers.IO) {
        runCatching {
            val token = token() ?: return@runCatching null
            val fileId = fileId(token) ?: return@runCatching null
            val json = JSONObject(execute(
                Request.Builder()
                    .url("https://www.googleapis.com/drive/v3/files/$fileId?alt=media")
                    .header("Authorization", "Bearer $token")
                    .get()
                    .build()
            ))
            BackupInfo(json.optLong("savedAt"), json.optString("device").ifBlank { "another TV" }, json.optString("deviceId") == deviceId)
        }.getOrNull()
    }

    /** When this TV's setup was last changed on this TV (0: not since this version). */
    fun localChangedAt(): Long = store.getLong(KEY_LOCAL_CHANGED_AT, 0L)

    private val deviceId: String
        get() = store.getString(KEY_DEVICE_ID, null) ?: UUID.randomUUID().toString().also {
            store.edit().putString(KEY_DEVICE_ID, it).apply()
        }

    private fun loadState() = DriveSyncState(
        available = clientId.isNotBlank() && clientSecret.isNotBlank(),
        connected = store.getString(KEY_REFRESH, null) != null,
        email = store.getString(KEY_EMAIL, null),
        autoSync = store.getBoolean(KEY_AUTO, true),
        lastSyncMs = store.getLong(KEY_LAST_SYNC, 0L)
    )

    /** Starts automatic sync: check Drive for a newer setup, then back up local changes. */
    @Synchronized
    fun start() {
        if (started) return
        started = true
        scope.launch {
            if (_state.value.connected && _state.value.autoSync) pull(force = false)
        }
        // Portable setup (including native VPN storage), not watch history/download status.
        // The restore prompt warns when the saved copy predates those local setup changes.
        scope.launch {
            prefs.changes.drop(1).collect {
                val now = System.currentTimeMillis()
                if (!applying && now - appliedAtMs > 20_000) store.edit().putLong(KEY_LOCAL_CHANGED_AT, now).apply()
            }
        }
        scope.launch {
            prefs.changes.drop(1).debounce(8_000).collect {
                val s = _state.value
                if (s.connected && s.autoSync && !applying) push(force = false)
            }
        }
    }

    // ------------------------------------------------------------------ sign-in

    fun beginSignIn(forImport: Boolean = false) {
        if (!_state.value.available) return
        importOnly = forImport
        signInJob?.cancel()
        signInJob = scope.launch {
            _state.value = _state.value.copy(busy = true, message = null, signIn = null)
            // Ask for the private app folder (plus the email, to show which account is connected).
            // If Google won't allow that set for this project, fall back step by step, ending with
            // a normal Drive file the app creates ("Nuvio Live TV backup").
            var codes = JSONObject()
            var mode = MODE_APPDATA
            for ((scopes, m) in SCOPE_ATTEMPTS) {
                codes = runCatching {
                    postForm("https://oauth2.googleapis.com/device/code", mapOf("client_id" to clientId, "scope" to scopes))
                }.getOrElse {
                    _state.value = _state.value.copy(busy = false, message = text(R.string.iptv_status_google_unreachable))
                    return@launch
                }
                mode = m
                if (codes.optString("error") != "invalid_scope") break
                Log.w(TAG, "Scopes refused ($scopes): ${codes.optString("error_description")}")
            }
            val deviceCode = codes.optString("device_code")
            val userCode = codes.optString("user_code")
            if (deviceCode.isBlank() || userCode.isBlank()) {
                _state.value = _state.value.copy(busy = false, message = googleError(codes))
                return@launch
            }
            val url = codes.optString("verification_url").ifBlank { "https://www.google.com/device" }
            val qrUrl = codes.optString("verification_uri_complete").ifBlank { url }
            val expiresAt = System.currentTimeMillis() + codes.optLong("expires_in", 1800) * 1000
            var interval = codes.optLong("interval", 5).coerceAtLeast(5)
            _state.value = _state.value.copy(busy = false, signIn = SignInPrompt(userCode, url, qrUrl, expiresAt))

            while (System.currentTimeMillis() < expiresAt) {
                delay(interval * 1000)
                val token = runCatching {
                    postForm(
                        "https://oauth2.googleapis.com/token",
                        mapOf(
                            "client_id" to clientId,
                            "client_secret" to clientSecret,
                            "device_code" to deviceCode,
                            "grant_type" to "urn:ietf:params:oauth:grant-type:device_code"
                        )
                    )
                }.getOrNull() ?: continue
                when (token.optString("error")) {
                    "" -> {
                        store.edit().putString(KEY_MODE, mode).apply()
                        onSignedIn(token)
                        return@launch
                    }
                    "authorization_pending" -> Unit
                    "slow_down" -> interval += 5
                    "access_denied" -> {
                        _state.value = _state.value.copy(signIn = null, message = text(R.string.iptv_status_sign_in_declined))
                        return@launch
                    }
                    else -> {
                        _state.value = _state.value.copy(signIn = null, message = googleError(token))
                        return@launch
                    }
                }
            }
            _state.value = _state.value.copy(signIn = null, message = text(R.string.iptv_status_sign_in_code_expired))
        }
    }

    fun cancelSignIn() {
        importOnly = false
        signInJob?.cancel()
        _state.value = _state.value.copy(signIn = null, busy = false)
    }

    private suspend fun onSignedIn(token: JSONObject) {
        val refresh = token.optString("refresh_token")
        if (refresh.isBlank()) {
            _state.value = _state.value.copy(signIn = null, message = text(R.string.iptv_status_google_no_sign_in))
            return
        }
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        resetConnection()
        val current = connection
        accessToken = token.optString("access_token")
        accessTokenExpiresAt = System.currentTimeMillis() + token.optLong("expires_in", 3600) * 1000
        val email = emailFromIdToken(token.optString("id_token"))
        store.edit().putString(KEY_REFRESH, refresh).putString(KEY_EMAIL, email).apply()
        _state.value = _state.value.copy(connected = true, email = email, signIn = null, busy = false, lastSyncMs = 0L, message = null)
        if (importOnly) {
            // Only here to hand the backup over: don't restore it onto this TV or back anything up.
            importOnly = false
            importListener?.invoke()
            return
        }
        // First connection: use the Drive copy if there is one, otherwise back this TV up.
        if (pull(force = true, onlyIfExists = true) == null && current === connection) push(force = true)
    }

    // Do not carry a file ID, comparison baseline or sync timestamps to another account.
    private fun resetConnection() {
        connection = Any()
        accessToken = null
        accessTokenExpiresAt = 0L
        store.edit().remove(KEY_REFRESH).remove(KEY_EMAIL).remove(KEY_FILE_ID).remove(KEY_LAST_HASH)
            .remove(KEY_LAST_SYNC).remove(KEY_APPLIED_AT).putBoolean(KEY_BASE_VALID, false).apply()
        runCatching { baseFile().delete() }
    }

    private suspend fun <T> withConnection(stale: T, action: suspend (Any) -> T): T {
        val current = connection
        return mutex.withLock { if (current === connection) action(current) else stale }
    }

    fun disconnect() {
        val refresh = store.getString(KEY_REFRESH, null)
        cancelSignIn()
        resetConnection()
        store.edit().remove(KEY_MODE).apply()
        _state.value = _state.value.copy(connected = false, email = null, busy = false, lastSyncMs = 0L, message = text(R.string.iptv_status_drive_disconnected))
        if (refresh != null) scope.launch {
            runCatching { postForm("https://oauth2.googleapis.com/revoke", mapOf("token" to refresh)) }
        }
    }

    fun setAutoSync(enabled: Boolean) {
        store.edit().putBoolean(KEY_AUTO, enabled).apply()
        _state.value = _state.value.copy(autoSync = enabled)
    }

    fun backUpNow() { scope.launch { push(force = true, explicitBackup = true) } }
    @Volatile private var emptyRefused = false
    fun restoreNow() { scope.launch { pull(force = true) } }

    // ------------------------------------------------------------------ backup / restore

    /** Uploads this TV's setup. Skips the upload when nothing changed since the last one. */
    private suspend fun push(force: Boolean, explicitBackup: Boolean = false) = withConnection(Unit) { current ->
        val token = token() ?: return@withConnection
        if (current !== connection) return@withConnection
        emptyRefused = false
        _state.value = _state.value.copy(busy = true, message = if (force) text(R.string.iptv_status_backing_up) else null)
        val result = runCatching {
            // This TV's setup as the merge below knows it (see withLaterEdits).
            val read = prefs.exportForSync()
            var data = if (force) prefs.exportForBackup(includeNetworkFolder = explicitBackup) else prefs.exportForSync()
            if (!explicitBackup) data = DeviceSettingsBackup.withoutRecordingOptimization(data, stripDeviceSnapshot = true)
            val removedHere = prefs.removedSourceIds()
            val hash0 = sha(data.toString())
            if (!force && hash0 == store.getString(KEY_LAST_HASH, null)) return@runCatching false
            // Another TV saved since we last synced: combine its changes with ours first, so
            // neither TV overwrites the other (that made favorites and names flip back and forth).
            // Decided by what's in the copy, not by the TVs' clocks: a TV whose clock ran ahead
            // took the other TVs' newer copy for an older one, skipped it, and then saved over it
            // without the playlists they had added (which then vanished from every TV).
            // Resolve once. A failed read must abort the upload, never authorize a blind replacement.
            if (current !== connection) return@runCatching false
            val fileId = fileId(token)
            remoteCopy(token, fileId)?.let { remote ->
                val remoteData = checkNotNull(remote.optJSONObject("data"))
                if (!force || (!explicitBackup && remoteData.has(DeviceSettingsBackup.KEY))) {
                    DeviceSettingsBackup.keepSaved(data, remoteData)
                }
                remoteData.keys().forEach { key ->
                    if (TvSharedSettingsSync.isFamily(key) && !data.has(key)) data.put(key, remoteData.get(key))
                }
                // An unreadable comparison cache uses the same merge as a first sync.
                val base = readBase()
                if (remoteData.toString() != base?.toString()) {
                    var merged = merge(base, local = data, remote = remoteData, localWinsWithoutBase = true, removedHere = removedHere)
                    // Back up now means this TV's device choices, even when another TV saved
                    // different choices since our last agreed copy.
                    if (force) DeviceSettingsBackup.keepSaved(merged, data)
                    if (current !== connection) return@runCatching false
                    if (merged.toString() != data.toString()) {
                        merged = withLaterEdits(merged, read)
                        applyLocally(merged)
                    }
                    data = merged
                }
            }
            // No playlists and no guides here (signed out, a fresh install, everything removed):
            // never write that over the backup. Automatic sync just skips it; Back up now says why.
            if (!(if (force) prefs.canRestoreBackup(data) else prefs.syncHasSources(data))) {
                if (force) emptyRefused = true
                return@runCatching false
            }
            data = DeviceSettingsBackup.withoutRecordingOptimization(data)
            // Automatic Drive sync carries the phone's layout alongside the shared choices.
            if (!explicitBackup) data = GuideBadgeSync.forMobile(data, data)
            val hash = sha(data.toString())
            val now = System.currentTimeMillis()
            val body = JSONObject()
                .put("format", 1)
                .put("savedAt", now)
                .put("deviceId", deviceId)
                .put("device", Build.MODEL ?: "TV")
                .put("data", data)
                .toString()
            if (current !== connection) return@runCatching false
            if (fileId == null) {
                val meta = JSONObject().put("name", FILE_NAME)
                if (isAppDataMode) meta.put("parents", org.json.JSONArray().put("appDataFolder"))
                val multipart = MultipartBody.Builder().setType("multipart/related".toMediaType())
                    .addPart(meta.toString().toRequestBody(JSON))
                    .addPart(body.toRequestBody(JSON))
                    .build()
                val created = execute(
                    Request.Builder()
                        .url("https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart&fields=id")
                        .header("Authorization", "Bearer $token")
                        .post(multipart)
                        .build()
                )
                store.edit().putString(KEY_FILE_ID, JSONObject(created).optString("id")).apply()
            } else {
                execute(
                    Request.Builder()
                        .url("https://www.googleapis.com/upload/drive/v3/files/$fileId?uploadType=media")
                        .header("Authorization", "Bearer $token")
                        .patch(body.toRequestBody(JSON))
                        .build()
                )
            }
            if (current !== connection) return@runCatching false
            store.edit().putString(KEY_LAST_HASH, hash).putLong(KEY_LAST_SYNC, now).putLong(KEY_APPLIED_AT, now).apply()
            writeBase(data)
            // Those removals are in the saved copy now.
            prefs.forgetRemovedSources(removedHere)
            true
        }
        if (current !== connection) return@withConnection
        _state.value = _state.value.copy(
            busy = false,
            lastSyncMs = store.getLong(KEY_LAST_SYNC, 0L),
            message = when {
                result.isFailure -> text(R.string.iptv_status_backup_failed, result.exceptionOrNull()?.message ?: text(R.string.iptv_status_network_error))
                emptyRefused -> text(R.string.iptv_status_backup_empty)
                force -> text(R.string.iptv_status_drive_backed_up)
                else -> _state.value.message
            }
        )
    }

    /**
     * Applies the Drive copy if it's newer than what this TV has (or always, when [force]).
     * True means applied. Only a successful listing with no file returns null.
     * A failed or skipped restore must never trigger the initial upload.
     */
    private suspend fun pull(force: Boolean, onlyIfExists: Boolean = false): Boolean? = withConnection<Boolean?>(false) { current ->
        val token = token() ?: return@withConnection false
        if (current !== connection) return@withConnection false
        _state.value = _state.value.copy(busy = true, message = if (force && !onlyIfExists) text(R.string.iptv_status_restoring) else null)
        val result = runCatching {
            val json = remoteCopy(token, fileId(token)) ?: return@runCatching null
            if (current !== connection) return@runCatching false
            val savedAt = json.optLong("savedAt")
            val fromThisTv = json.optString("deviceId") == deviceId
            val remoteData = json.optJSONObject("data") ?: return@runCatching false
            // Nothing new: saved by this TV, or the same as what this TV last synced. (Not judged
            // by the time it was saved: TVs' clocks differ, and a newer copy was skipped.)
            // An explicit restore replaces the setup and does not depend on an old local cache.
            val base = if (force) null else readBase()
            if (!force && (fromThisTv || remoteData.toString() == base?.toString())) return@runCatching false
            // A saved copy with no playlists or guides (made by an older version after signing
            // out): never let it empty this TV or overwrite a settings-only backup.
            if (!(if (force && !onlyIfExists) prefs.canRestoreBackup(remoteData) else prefs.syncHasSources(remoteData))) return@runCatching if (onlyIfExists) false else null
            // "Restore" replaces this TV's setup; automatic sync keeps changes made on this TV
            // since the last sync and takes everything else from the other TV.
            val data = if (force) remoteData
            else merge(base, local = prefs.exportForSync(), remote = remoteData, localWinsWithoutBase = false, removedHere = prefs.removedSourceIds())
            if (current !== connection) return@runCatching false
            // The first restore after signing in replaces this TV's setup: keep a copy of it first.
            // "First" also covers a sign-in whose restore failed and is tried again on a later start.
            if (onlyIfExists || store.getLong(KEY_LAST_SYNC, 0L) == 0L) {
                val saved = runCatching {
                    val own = prefs.exportForBackup()
                    withContext(Dispatchers.IO) { LiveTvBackupFile.saveAuto(context, own) }
                }.getOrElse { if (it is kotlinx.coroutines.CancellationException) throw it else null }
                if (current !== connection) return@runCatching false
                if (saved == null) {
                    // Stay signed out, so that no later sync changes the setup without that copy.
                    resetConnection()
                    store.edit().remove(KEY_MODE).apply()
                    _state.value = _state.value.copy(connected = false, email = null, busy = false, lastSyncMs = 0L, message = text(R.string.iptv_status_drive_no_local_backup))
                    return@runCatching false
                }
            }
            applyLocally(data, includeDeviceSettings = force && !onlyIfExists)
            if (current !== connection) return@runCatching false
            store.edit()
                .putLong(KEY_APPLIED_AT, savedAt)
                .putLong(KEY_LAST_SYNC, System.currentTimeMillis())
                .putString(KEY_LAST_HASH, sha(remoteData.toString()))
                .apply()
            writeBase(remoteData)
            // Our own changes were kept on top: send the combined setup back up.
            if (data.toString() != remoteData.toString()) scope.launch { delay(2_000); if (current === connection) push(force = false) }
            true
        }
        if (current !== connection) return@withConnection false
        val applied = result.getOrNull() == true
        _state.value = _state.value.copy(
            busy = false,
            lastSyncMs = store.getLong(KEY_LAST_SYNC, 0L),
            message = when {
                result.isFailure -> text(R.string.iptv_status_restore_failed, result.exceptionOrNull()?.message ?: text(R.string.iptv_status_network_error))
                result.getOrNull() == null && force && !onlyIfExists -> text(R.string.iptv_status_drive_no_backup)
                applied && force -> text(R.string.iptv_status_drive_restored)
                applied -> text(R.string.iptv_status_updated_other_tv)
                else -> _state.value.message
            }
        )
        if (result.isFailure) false else result.getOrNull()
    }

    // ------------------------------------------------------------------ merging

    /**
     * [merged] was made from this TV's setup as it was at [read], and downloading the other copy
     * takes a while: anything changed here since then is put on top, or applying it would undo it.
     */
    private suspend fun withLaterEdits(merged: JSONObject, read: JSONObject): JSONObject {
        val now = prefs.exportForSync()
        if (now.toString() == read.toString()) return merged
        return merge(read, local = now, remote = merged, localWinsWithoutBase = true, removedHere = prefs.removedSourceIds())
    }

    internal suspend fun applyLocally(data: JSONObject, includeDeviceSettings: Boolean = false) {
        applying = true
        appliedAtMs = System.currentTimeMillis()
        try {
            val before = if (includeDeviceSettings) prefs.exportForBackup() else prefs.exportForSync()
            val playlistsBefore = prefs.currentPlaylists()
            val changed = if (includeDeviceSettings) prefs.importFromBackup(data)
                else prefs.importFromSync(data)
            forgetPlaylistsGoneSince(playlistsBefore)
            val after = if (includeDeviceSettings) prefs.exportForBackup() else prefs.exportForSync()
            com.nuvio.tv.livetv.model.PlaylistServerChanges.lines(playlistsBefore, prefs.currentPlaylists())
                .forEach { com.nuvio.tv.livetv.model.LiveTvLoadReport.add(it) }
            // What really changed here. Nothing: no reload at all (it used to reload Live TV,
            // reading the guide again, on every sync, often twice at start-up).
            val keys = (before.keys().asSequence() + after.keys().asSequence()).toSet()
                .filter { k -> before.opt(k)?.toString() != after.opt(k)?.toString() }
            if (keys.isEmpty() && changed.isEmpty()) {
                com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Sync: other TV's setup is the same as this one; nothing to reload")
                return
            }
            com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Sync: applied changes from your other TV (${keys.take(6).joinToString()}${if (keys.size > 6) "…" else ""})")
            // Download any playlists or guides this TV doesn't have yet, playlists whose address
            // or login changed on the other TV, and rebuild the guide.
            repository.reloadAfterSync(changed)
            delay(500)
        } finally {
            applying = false
            appliedAtMs = System.currentTimeMillis()
        }
    }

    /** Playlists this setup took away (deleted on another device): what was kept for their channels goes too. */
    private suspend fun forgetPlaylistsGoneSince(before: List<com.nuvio.tv.livetv.model.PlaylistSource>) {
        val now = prefs.currentPlaylists().mapTo(HashSet()) { it.id }
        val gone = before.mapTo(HashSet()) { it.id } - now
        if (now.isNotEmpty() && gone.isNotEmpty()) prefs.forgetDeletedPlaylists(gone)
    }

    /** The Live TV setup saved in Google Drive, or null if there isn't one or it can't be read. Changes nothing. */
    suspend fun backupData(): JSONObject? = withContext(Dispatchers.IO) {
        val token = token() ?: return@withContext null
        runCatching { remoteCopy(token, fileId(token))?.optJSONObject("data") }.getOrNull()
    }

    private suspend fun remoteCopy(token: String, fileId: String?): JSONObject? =
        DriveBackupRead.read(fileId) { id ->
            execute(
                Request.Builder()
                    .url("https://www.googleapis.com/drive/v3/files/$id?alt=media")
                    .header("Authorization", "Bearer $token")
                    .get()
                    .build()
            )
        }

    /**
     * Combines two setups setting by setting: whatever this TV changed since the last sync
     * ([base]) is kept, everything else comes from the other TV. Without a base, [localWinsWithoutBase]
     * decides.
     */
    internal fun merge(
        base: JSONObject?,
        local: JSONObject,
        remote: JSONObject,
        localWinsWithoutBase: Boolean,
        removedHere: Set<String>
    ): JSONObject {
        if (base == null) {
            // Nothing synced on this TV yet (or since an older version): one side's settings win,
            // but playlists and guides from both are kept. Taking one TV's whole list lost the
            // playlists only the other TVs had.
            val (first, second) = if (localWinsWithoutBase) local to remote else remote to local
            val out = JSONObject(first.toString())
            // Older backups and devices can lack newer external settings. An absent family
            // must not erase the copy held by the other device on the first reconciliation.
            second.keys().forEach { key ->
                if (!out.has(key) && (UsenetBackup.isKey(key) || PlaybackSettingsBackup.isKey(key) || TvSharedSettingsSync.isFamily(key) || key == DeviceSettingsBackup.KEY)) {
                    out.put(key, second.get(key))
                }
            }
            for (k in SOURCE_LISTS) {
                val a = first.optJSONObject(k)
                val b = second.optJSONObject(k)
                val shell = a ?: b ?: continue
                runCatching { unionSources(a?.optString("v") ?: "[]", b?.optString("v") ?: "[]", removedHere, local.optJSONObject(k)?.optString("v")) }.getOrNull()
                    ?.let { out.put(k, JSONObject(shell.toString()).put("v", it)) }
            }
            // Favorites, your own groups, copies and hidden lists are combined item by item, never
            // one side's list replacing the other's: signing in on a TV that already had groups
            // used to lose them (or the saved copy's) on the first sync.
            HashSet<String>().apply { local.keys().forEach { add(it) }; remote.keys().forEach { add(it) } }.forEach { k ->
                if (k.replace(PROFILE_SUFFIX, "") !in ITEM_KEYS) return@forEach
                val l = local.optJSONObject(k); val r = remote.optJSONObject(k)
                if (l == null || r == null) { (l ?: r)?.let { out.put(k, it) }; return@forEach }
                runCatching { mergeItems(k, null, l, r) }.getOrNull()?.let { out.put(k, it) }
            }
            keepStricterLocks(out, local, remote)
            combineSharedLists(out, null, local, remote)
            return DeviceSettingsBackup.withoutRecordingOptimization(out)
        }
        val out = JSONObject(remote.toString())
        val keys = HashSet<String>().apply {
            local.keys().forEach { add(it) }
            base.keys().forEach { add(it) }
        }
        keys.forEach { k ->
            if (UsenetBackup.isKey(k) || PlaybackSettingsBackup.isKey(k) || TvSharedSettingsSync.isFamily(k) || k == DeviceSettingsBackup.KEY) {
                // An older app omits settings it cannot store. Explicit empty source
                // configurations reset them; absence alone is never a credential deletion.
                if (!local.has(k)) return@forEach
                if (!remote.has(k)) { out.put(k, local.get(k)); return@forEach }
            }
            // On an upgrade both peers can have settings unknown to the common base. Prefer the
            // saved setting until this TV has observed it, just as it would on a new installation.
            if (TvSharedSettingsSync.isFamily(k) && !base.has(k) && remote.has(k)) return@forEach
            // Favorites, your own groups, copies and hidden lists: a list missing on one side is
            // never "everything was removed". Only items someone actually removed go (a profile's
            // whole list missing from one device's copy used to wipe it on every device).
            if (k.replace(PROFILE_SUFFIX, "") in ITEM_KEYS) {
                if (!local.has(k) && base.has(k)) return@forEach
                if (!remote.has(k) && local.has(k)) { out.put(k, local.get(k)); return@forEach }
            }
            val l = local.opt(k)?.toString()
            val b = base.opt(k)?.toString()
            // An older app can omit the lineup or backup servers even when this device made no edits.
            val reconcileOmitted = k == "playlists" && local.has(k) && remote.has(k) && l != remote.opt(k)?.toString()
            if (l != b || reconcileOmitted) {
                // Playlists and guides are lists: combine them source by source, setting by
                // setting. Taking this TV's whole list whenever anything in it had changed (a
                // playlist switched off, the server's time zone learned) threw away the other
                // TV's edits, like a provider's new server address, and then sent the old one back.
                // A list missing on one side counts as empty (never "remove everything").
                val listMerged = if (k in SOURCE_LISTS && (local.has(k) || remote.has(k))) {
                    runCatching {
                        mergeSources(
                            base.optJSONObject(k)?.optString("v"),
                            local.optJSONObject(k)?.optString("v") ?: "[]",
                            remote.optJSONObject(k)?.optString("v") ?: "[]",
                            removedHere
                        )
                    }.getOrNull()
                } else null
                val shell = (local.optJSONObject(k) ?: remote.optJSONObject(k))
                // Favorites, hidden channels and groups, your own groups: combined item by item, so
                // a favorite added on the phone and another added on a TV are both kept.
                val itemsMerged = if (listMerged == null) runCatching {
                    mergeItems(k, base.optJSONObject(k), local.optJSONObject(k), remote.optJSONObject(k))
                }.getOrNull() else null
                when {
                    itemsMerged != null -> out.put(k, itemsMerged)
                    listMerged != null && shell != null -> out.put(k, JSONObject(shell.toString()).put("v", listMerged))
                    local.has(k) -> out.put(k, local.get(k))
                    else -> out.remove(k)
                }
            }
        }
        // Saved by this TV and in the setup without ever having been compared: the setup's choice is used.
        local.keys().forEach { k ->
            if (k.replace(PROFILE_SUFFIX, "") in NEWLY_SHARED && !base.has(k) && remote.has(k)) out.put(k, remote.get(k))
        }
        combineSharedLists(out, base, local, remote)
        return DeviceSettingsBackup.withoutRecordingOptimization(out)
    }

    /** The item lists someone picked "who is it for" for (see SharedLists). */
    private fun combineSharedLists(out: JSONObject, base: JSONObject?, local: JSONObject, remote: JSONObject) {
        fun has(data: JSONObject) = data.keys().asSequence().any { it.startsWith(SharingTransfer.PREFIX + "tv_") }
        if (!has(local) && !has(remote)) return
        fun json(data: JSONObject) = Json.parseToJsonElement(data.toString()) as JsonObject
        SharedLists.combine(base?.let(::json), json(local), json(remote),
            read = { k -> out.optJSONObject(k)?.let(::json) },
            write = { k, v -> out.put(k, JSONObject(v.toString())) },
            isList = { it in ITEM_KEYS },
            merge = { name, b, l, r ->
                mergeItems(name, b?.let { JSONObject(it.toString()) }, JSONObject(l.toString()), JSONObject(r.toString()))?.let(::json)
            })
    }

    /**
     * Combining two setups for the first time never loosens parental controls: a PIN either side
     * has stays (this TV's if both do), groups locked on either stay locked, and adult content
     * stays locked unless every side with a PIN had that turned off. The phone does the same.
     */
    private fun keepStricterLocks(out: JSONObject, local: JSONObject, remote: JSONObject) {
        val sides = listOf(local, remote)
        val suffixes = LinkedHashSet<String>()
        sides.forEach { side ->
            side.keys().forEach { key ->
                val name = key.replace(PROFILE_SUFFIX, "")
                if (name == "parental_pin" || name == "locked_groups") suffixes += key.removePrefix(name)
            }
        }
        for (suffix in suffixes) {
            val pinKey = "parental_pin$suffix"
            val withPin = sides.filter { !it.optJSONObject(pinKey)?.optString("v").isNullOrBlank() }
            withPin.firstOrNull()?.let { out.put(pinKey, it.get(pinKey)) }
            val adultKey = "lock_adult_content$suffix"
            if (withPin.isNotEmpty() && withPin.any { it.optJSONObject(adultKey)?.optBoolean("v", true) != false }) {
                out.put(adultKey, JSONObject().put("t", "b").put("v", true))
            }
            val lockedKey = "locked_groups$suffix"
            val lists = sides.mapNotNull { it.optJSONObject(lockedKey) }
            if (lists.isNotEmpty()) {
                val all = LinkedHashSet<String>()
                lists.forEach { list -> list.optJSONArray("v")?.let { a -> for (i in 0 until a.length()) all += a.optString(i) } }
                out.put(lockedKey, JSONObject(lists.first().toString()).put("v", org.json.JSONArray(all.toList())))
            }
        }
    }

    /**
     * Older apps leave these out of what they save, so one missing is never "cleared here" (an
     * explicit empty value is): this side's stays while the login is the same.
     */
    private fun keepOmitted(incoming: JSONObject, local: JSONObject): JSONObject {
        val missing = OMITTED_BY_OLDER_APPS.filter { !incoming.has(it) && local.has(it) }
        if (missing.isEmpty()) return incoming
        if (local.optString("xtreamServer").isBlank() || local.optString("xtreamServer") != incoming.optString("xtreamServer") ||
            local.optString("xtreamUsername") != incoming.optString("xtreamUsername") ||
            local.optString("xtreamPassword") != incoming.optString("xtreamPassword")
        ) return incoming
        return JSONObject(incoming.toString()).apply { missing.forEach { put(it, local.get(it)) } }
    }

    /**
     * Three-way merge of two source lists (JSON arrays of objects with an "id"): sources added
     * or removed on either TV are added or removed, and within a source each setting changed on
     * this TV since the last sync is kept, everything else comes from the other TV.
     */
    private fun mergeSources(baseRaw: String?, localRaw: String, remoteRaw: String, removedHere: Set<String>): String {
        fun read(raw: String?) = readSources(raw)
        val base = read(baseRaw)
        val local = read(localRaw)
        val remote = read(remoteRaw)
        val merged = LinkedHashMap<String, JSONObject>()
        // The other TV's order, with its additions and edits.
        for ((id, r) in remote) {
            val l = local[id]
            val b = base[id]
            when {
                // Removed on this TV (by you) since the last sync: stays removed.
                l == null && id in removedHere -> continue
                // Missing here but never removed here (this TV didn't get it yet, or lost it):
                // kept. Only a removal someone actually made takes a source off the other TVs.
                l == null -> merged[id] = r
                b == null -> merged[id] = keepOmitted(r, l)
                else -> {
                    val m = JSONObject(r.toString())
                    l.keys().forEach { f ->
                        if (l.opt(f)?.toString() != b.opt(f)?.toString()) m.put(f, l.get(f))
                    }
                    // A setting cleared on this TV since the last sync. Some are only saved while
                    // they're set (a playlist's switched-off guides: turning the last one back on
                    // leaves nothing saved), so the other TV's old value kept coming back.
                    b.keys().forEach { f -> if (!l.has(f) && f !in OMITTED_BY_OLDER_APPS) m.remove(f) }
                    merged[id] = keepOmitted(m, l)
                }
            }
        }
        // Added on this TV since the last sync.
        for ((id, l) in local) {
            if (id !in remote && id !in base) merged[id] = l
        }
        // Moved on this TV since the last sync: that order is kept (it used to be dropped, so a
        // reorder came back undone and was never saved). Sources only the other TV has follow after.
        val baseOrder = base.keys.filter { it in local }
        val localOrder = local.keys.filter { it in base }
        val out = org.json.JSONArray()
        if (baseOrder != localOrder) {
            local.keys.forEach { id -> merged.remove(id)?.let { out.put(it) } }
            merged.values.forEach { out.put(it) }
        } else {
            merged.values.forEach { out.put(it) }
        }
        return out.toString()
    }

    /**
     * Three-way merge of one of the item lists in [ITEM_KEYS] (per profile too, "favorites_p2"):
     * items added or removed on this device since the last sync are added or removed, everything
     * else comes from the other device. Null (whole-value rules apply) for any other key, or when
     * the other device has no value for it.
     */
    private fun mergeItems(k: String, b: JSONObject?, l: JSONObject?, r: JSONObject?): JSONObject? {
        val name = k.replace(PROFILE_SUFFIX, "")
        if (name !in ITEM_KEYS || r == null) return null
        val shell = JSONObject((l ?: r).toString())
        return when (name) {
            in SET_ITEM_KEYS -> {
                fun set(e: JSONObject?) = e?.optJSONArray("v")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()
                shell.put("t", "s").put("v", org.json.JSONArray(mergeList(set(b), set(l), set(r))))
            }
            "favorites" -> {
                fun list(e: JSONObject?) = strings(e?.optString("v"))
                shell.put("v", org.json.JSONArray(mergeList(list(b), list(l), list(r))).toString())
            }
            "channel_copies" -> {
                fun map(e: JSONObject?): Map<String, List<String>> {
                    val raw = e?.optString("v"); if (raw.isNullOrBlank()) return emptyMap()
                    val o = JSONObject(raw)
                    return o.keys().asSequence().associateWith { g -> o.optJSONArray(g)?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty() }
                }
                val bm = map(b); val lm = map(l); val rm = map(r)
                val out = JSONObject()
                mergeList(bm.keys.toList(), lm.keys.toList(), rm.keys.toList()).forEach { g ->
                    val v = mergeList(bm[g].orEmpty(), lm[g].orEmpty(), rm[g].orEmpty())
                    if (v.isNotEmpty()) out.put(g, org.json.JSONArray(v))
                }
                shell.put("v", out.toString())
            }
            "epg_overrides" -> {
                // Guides picked in Assign EPG, channel by channel: a pick made, changed or taken back
                // on this device since the last sync is kept, the others come from the other device.
                fun map(e: JSONObject?) = JSONObject(e?.optString("v").orEmpty().ifBlank { "{}" })
                val bm = map(b); val lm = map(l)
                val out = map(r)
                (bm.keys().asSequence() + lm.keys().asSequence()).toSet().forEach { channel ->
                    val here = lm.optString(channel)
                    when {
                        here == bm.optString(channel) -> Unit
                        here.isEmpty() -> out.remove(channel)
                        // Nothing synced before: a pick the other device has too stays as it is there.
                        b != null || !out.has(channel) -> out.put(channel, here)
                    }
                }
                shell.put("v", out.toString())
            }
            "custom_groups" -> {
                fun groups(e: JSONObject?) = readSources(e?.optString("v"))
                fun keys(o: JSONObject?) = o?.optJSONArray("keys")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()
                val bg = groups(b); val lg = groups(l); val rg = groups(r)
                val out = org.json.JSONArray()
                mergeList(bg.keys.toList(), lg.keys.toList(), rg.keys.toList()).forEach { id ->
                    val lo = lg[id]; val bo = bg[id]; val ro = rg[id]
                    val g = JSONObject((ro ?: lo)!!.toString())
                    if (lo != null && ro != null) {
                        // A group on both sides: channels combined (with nothing synced before, both
                        // sides' channels are kept).
                        if (bo != null && lo.optString("name") != bo.optString("name")) g.put("name", lo.optString("name"))
                        g.put("keys", org.json.JSONArray(mergeList(keys(bo), keys(lo), keys(ro))))
                    }
                    out.put(g)
                }
                shell.put("v", out.toString())
            }
            // What you follow in Sports: teams, leagues, names and reminders combined one by one (SportsFollowsSync).
            SportsFollowsSync.KEY -> SportsFollowsSync.merge(b?.optString("v"), l?.optString("v"), r.optString("v"))
                ?.let { shell.put("v", it) }
            "recording_watched" -> {
                // Where you'd got to in each recording: per recording, whichever side changed it last
                // wins (each entry ends with the time it changed; see RecordingResume).
                fun map(e: JSONObject?) = runCatching { JSONObject(e?.optString("v").orEmpty().ifBlank { "{}" }) }.getOrDefault(JSONObject())
                fun stamp(v: String): Long {
                    val p = v.split(',')
                    val needed = if (p[0] == "W" || p[0] == "X") 2 else 3
                    return if (p.size >= needed) p[needed - 1].toLongOrNull() ?: 0L else 0L
                }
                val lm = map(l); val rm = map(r)
                val out = JSONObject()
                (lm.keys().asSequence() + rm.keys().asSequence()).toSet().forEach { id ->
                    val lv = lm.optString(id); val rv = rm.optString(id)
                    out.put(id, if (rv.isBlank() || (lv.isNotBlank() && stamp(lv) > stamp(rv))) lv else rv)
                }
                shell.put("v", out.toString())
            }
            else -> null
        }
    }

    private fun strings(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        val a = org.json.JSONArray(raw)
        return (0 until a.length()).map { a.getString(it) }
    }

    /**
     * [remote] without what this device removed since [base], plus what it added. If this device
     * also reordered the items, its order is kept (the other device's additions go after).
     */
    internal fun mergeList(base: List<String>, local: List<String>, remote: List<String>): List<String> {
        val baseSet = base.toHashSet(); val localSet = local.toHashSet()
        val removedHere = base.filterTo(HashSet()) { it !in localSet }
        val kept = LinkedHashSet<String>()
        remote.forEach { if (it !in removedHere) kept += it }
        local.forEach { if (it !in baseSet) kept += it }
        val movedHere = base.filter { it in localSet } != local.filter { it in baseSet }
        if (!movedHere) return kept.toList()
        val out = LinkedHashSet<String>()
        local.forEach { if (it in kept) out += it }
        out += kept
        return out.toList()
    }

    private fun readSources(raw: String?): LinkedHashMap<String, JSONObject> {
        val out = LinkedHashMap<String, JSONObject>()
        if (raw.isNullOrBlank()) return out
        val arr = org.json.JSONArray(raw)
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id")
            if (id.isNotBlank()) out[id] = o
        }
        return out
    }

    /**
     * Two source lists combined with nothing synced to compare against: every source in [firstRaw]
     * (its versions win), then those only in [secondRaw], except ones removed on this TV.
     */
    private fun unionSources(firstRaw: String, secondRaw: String, removedHere: Set<String>, localRaw: String?): String {
        val first = readSources(firstRaw)
        val second = readSources(secondRaw)
        val presentHere = readSources(localRaw).keys
        val result = org.json.JSONArray()
        // A missing baseline must not resurrect an explicit removal when the remote side
        // wins settings. A source already re-added locally still wins its stale tombstone.
        first.forEach { (id, source) ->
            if (id !in removedHere || id in presentHere) {
                result.put(second[id]?.let { keepOmitted(source, it) } ?: source)
            }
        }
        for ((id, o) in second) {
            if (id !in first && (id !in removedHere || id in presentHere)) result.put(o)
        }
        return result.toString()
    }

    private fun baseFile() = java.io.File(context.filesDir, "livetv_drive_base.json")

    private fun readBase(): JSONObject? {
        if (!store.getBoolean(KEY_BASE_VALID, true)) return null
        return runCatching {
            baseFile().takeIf { it.exists() }?.let {
                JSONObject(com.nuvio.vpn.android.VpnBackup.openCache(it.readText()))
            }
        }.getOrNull()
    }

    private fun writeBase(data: JSONObject) {
        // A failed seal/write must not leave an older cache eligible for the next merge,
        // even if storage also refuses its deletion. Existing caches remain valid by default.
        store.edit().putBoolean(KEY_BASE_VALID, false).apply()
        val written = runCatching {
            baseFile().writeText(com.nuvio.vpn.android.VpnBackup.sealCache(data.toString()))
        }.isSuccess
        store.edit().putBoolean(KEY_BASE_VALID, written).apply()
        if (!written) runCatching { baseFile().delete() }
    }

    // ------------------------------------------------------------------ Google plumbing

    /** A valid access token, refreshed when needed. Null (and disconnected) if sign-in was revoked. */
    private suspend fun token(): String? {
        val current = connection
        val refresh = store.getString(KEY_REFRESH, null) ?: return null
        accessToken?.let { if (System.currentTimeMillis() < accessTokenExpiresAt - 60_000) return it }
        val res = runCatching {
            postForm(
                "https://oauth2.googleapis.com/token",
                mapOf(
                    "client_id" to clientId,
                    "client_secret" to clientSecret,
                    "refresh_token" to refresh,
                    "grant_type" to "refresh_token"
                )
            )
        }.getOrElse { e ->
            if (current !== connection) return null
            // The reason too (timeout, blocked, no route…), so a VPN or network problem shows.
            val why = when (e) {
                is java.net.SocketTimeoutException -> text(R.string.iptv_status_timed_out)
                is java.net.UnknownHostException -> text(R.string.iptv_status_google_lookup_failed)
                is javax.net.ssl.SSLException -> text(R.string.iptv_status_secure_connection_refused)
                is java.net.ConnectException -> text(R.string.iptv_status_connection_refused)
                else -> e.javaClass.simpleName
            }
            _state.value = _state.value.copy(message = text(R.string.iptv_status_drive_unreachable, why))
            return null
        }
        if (current !== connection) return null
        if (res.optString("error") == "invalid_grant") {
            resetConnection()
            _state.value = _state.value.copy(connected = false, email = null, busy = false, lastSyncMs = 0L, message = text(R.string.iptv_status_drive_access_removed))
            return null
        }
        val access = res.optString("access_token").ifBlank { return null }
        accessToken = access
        accessTokenExpiresAt = System.currentTimeMillis() + res.optLong("expires_in", 3600) * 1000
        return access
    }

    /** The backup file's id in the app data folder, or null if there isn't one yet. */
    private suspend fun fileId(token: String): String? {
        store.getString(KEY_FILE_ID, null)?.takeIf { it.isNotBlank() }?.let { return it }
        val text = execute(
            Request.Builder()
                .url(
                    "https://www.googleapis.com/drive/v3/files?spaces=${if (isAppDataMode) "appDataFolder" else "drive"}" +
                        "&q=" + java.net.URLEncoder.encode("name='$FILE_NAME' and trashed=false", "UTF-8").replace("+", "%20") +
                        "&fields=files(id)"
                )
                .header("Authorization", "Bearer $token")
                .get()
                .build()
        )
        val id = DriveBackupRead.fileId(text) ?: return null
        store.edit().putString(KEY_FILE_ID, id).apply()
        return id
    }

    private suspend fun postForm(url: String, fields: Map<String, String>): JSONObject = withContext(Dispatchers.IO) {
        val form = FormBody.Builder().apply { fields.forEach { (k, v) -> add(k, v) } }.build()
        http.newCall(Request.Builder().url(url).post(form).build()).execute().use { r ->
            val text = r.body?.string().orEmpty()
            runCatching { JSONObject(text) }.getOrElse { JSONObject().put("error", "http_${r.code}") }
        }
    }

    private suspend fun execute(request: Request): String = withContext(Dispatchers.IO) {
        val current = connection
        http.newCall(request).execute().use { r ->
            val text = r.body?.string().orEmpty()
            check(current === connection) { "Drive account changed" }
            if (r.code == 404) store.edit().remove(KEY_FILE_ID).apply()
            if (!r.isSuccessful) error("HTTP ${r.code}")
            text
        }
    }

    private val isAppDataMode: Boolean
        get() = store.getString(KEY_MODE, MODE_APPDATA) == MODE_APPDATA

    /** Localized reason, plus Google's own wording so problems can be tracked down. */
    private fun googleError(json: JSONObject): String {
        val e = json.optString("error").ifBlank { json.optString("error_code") }
        val detail = json.optString("error_description").takeIf { it.isNotBlank() }?.let { text(R.string.iptv_status_google_detail, it) }.orEmpty()
        return when (e) {
            "invalid_client" -> text(R.string.iptv_status_google_invalid_client, detail)
            "unauthorized_client" -> text(R.string.iptv_status_google_unauthorized_client, detail)
            "invalid_scope" -> text(R.string.iptv_status_google_invalid_scope, detail)
            "org_internal" -> text(R.string.iptv_status_google_org_internal, detail)
            "rate_limit_exceeded" -> text(R.string.iptv_status_google_rate_limited)
            else -> text(R.string.iptv_status_google_sign_in_failed, e, detail)
        }
    }

    private fun emailFromIdToken(idToken: String): String? = runCatching {
        val payload = idToken.split('.')[1]
        val json = String(Base64.decode(payload, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING))
        JSONObject(json).optString("email").ifBlank { null }
    }.onFailure { Log.w(TAG, "No email in sign-in") }.getOrNull()

    private fun sha(s: String) =
        MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    private companion object {
        const val TAG = "LiveTvDriveSync"
        /** Settings that are lists of sources, merged source by source. */
        val SOURCE_LISTS = setOf("playlists", "epg_sources")
        /**
         * How often lists and guides update (each TV kept its own until Dec 29), and what was part of
         * "Look and layout" until Dec 31, which a TV can have switched off.
         */
        val NEWLY_SHARED = setOf(
            "playlist_refresh_hours", "epg_refresh_hours",
            "clock_24h", "show_favorites_group", "show_recent_group", "show_all_group",
            "group_playlist_headings", "show_episode_numbers", "show_in_search"
        )
        val OMITTED_BY_OLDER_APPS = setOf("lineupM3uUrl", "xtreamBackupHosts")
        val SET_ITEM_KEYS = setOf("locked_groups", "hidden_channels", "hidden_groups", "vod_hidden_categories", "favorite_groups", "own_order_lists", "hidden_playlists")
        val ITEM_KEYS = SET_ITEM_KEYS + setOf("favorites", "custom_groups", "channel_copies", "epg_overrides", "recording_watched", SportsFollowsSync.KEY)
        val PROFILE_SUFFIX = Regex("""_p\d+$""")
        const val MODE_APPDATA = "appdata"
        const val MODE_FILE = "file"
        /** Tried in order until Google accepts one. */
        val SCOPE_ATTEMPTS = listOf(
            "openid email https://www.googleapis.com/auth/drive.appdata" to MODE_APPDATA,
            "https://www.googleapis.com/auth/drive.appdata" to MODE_APPDATA,
            "https://www.googleapis.com/auth/drive.file" to MODE_FILE
        )
        const val FILE_NAME = "Nuvio Live TV backup.json"
        val JSON = "application/json; charset=UTF-8".toMediaType()
        const val KEY_REFRESH = "refresh_token"
        const val KEY_EMAIL = "email"
        const val KEY_AUTO = "auto_sync"
        const val KEY_FILE_ID = "file_id"
        const val KEY_LAST_HASH = "last_hash"
        private const val KEY_BASE_VALID = "base_valid"
        const val KEY_LAST_SYNC = "last_sync"
        const val KEY_APPLIED_AT = "applied_at"
        const val KEY_LOCAL_CHANGED_AT = "local_changed_at"
        const val KEY_DEVICE_ID = "device_id"
        const val KEY_MODE = "mode"
    }
}
