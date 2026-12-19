package com.nuvio.tv.settings.sharing

import android.content.Context
import android.content.SharedPreferences
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import com.nuvio.tv.core.torrent.torrentDataStore
import com.nuvio.tv.data.local.*
import com.nuvio.tv.updater.updateStoreForSetupSync
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.serialization.json.*
import javax.inject.Inject
import javax.inject.Singleton

/** Raw, explicitly registered settings owners. No active-profile switch or server copy is used. */
@Singleton
internal class SharingNative @Inject constructor(
    @ApplicationContext private val context: Context,
    private val factory: ProfileDataStoreFactory,
    private val profiles: ProfileDataStore,
    devicePlayer: DeviceLocalPlayerPreferences,
    private val playbackSettings: com.nuvio.tv.livetv.sync.PlaybackSettingsBackup,
    private val sharedSettings: com.nuvio.tv.livetv.sync.TvSharedSettingsSync,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val policyStore = context.getSharedPreferences("settings_sharing", Context.MODE_PRIVATE)
    private val global = buildMap<String, DataStore<Preferences>> {
        put("device_player", devicePlayer.store)
        put("profile_preferences", context.profileDataStore)
        put("diagnostic_preferences", context.debugDataStore)
        put("sentry", context.sentrySettingsDataStore)
        put("torrent", context.torrentDataStore)
        context.updateStoreForSetupSync()?.let { put("updates", it) }
    }
    private val revision = MutableStateFlow(0L)
    val changes: StateFlow<Long> = revision
    private val listeners = ArrayList<Pair<SharedPreferences, SharedPreferences.OnSharedPreferenceChangeListener>>()

    init {
        if(!SharingPolicy.initialized) SharingPolicy.install(policyStore.getString(SharingPolicy.KEY, null)) {
            policyStore.edit().putString(SharingPolicy.KEY, it).commit()
        }
        SharingPolicy.legacyChoice={field ->
            val wire=SharingTransfer.legacyWire(field)
            if(wire==null) null else {
                val part=com.nuvio.tv.livetv.sync.SyncParts.partOf(wire)
                if(part==null) null else AccountSwitches.part(SharingPolicy.current, part.name) ?: listOf("livetv_cloud_sync","livetv_drive_sync").firstNotNullOfOrNull {file ->
                    val old=context.getSharedPreferences(file,Context.MODE_PRIVATE)
                    val key="sync_part_${part.name}"
                    if(old.contains(key)) old.getBoolean(key,part.defaultOn) else null
                }
            }
        }
        for (owner in SharingCatalog.byOwner.keys.filter { it.startsWith("shared:") }) {
            val prefs = shared(owner)
            val keys = SharingCatalog.byOwner.getValue(owner).mapTo(HashSet()) { it.key }
            val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                if (key == null || key in keys) revision.update { it + 1 }
            }
            prefs.registerOnSharedPreferenceChangeListener(listener)
            listeners += prefs to listener
        }
        // Observe only owners with bridge-managed keys, not every store on every profile.
        scope.launch {
            combine(SharingPolicy.state,profiles.activeProfileId) { rules,id ->
                SharingCatalog.fields.asSequence()
                    .filter { rules.isManaged(it, id) || it.directBridge }
                    .filterNot { it.owner == "live" || it.owner.startsWith("shared:") }
                    .map { field ->
                        val shared = field.profiled && rules.scope(field, id) == SharingScope.ALL_PROFILES
                        Triple(if (shared) 0 else id, field.owner, field.key)
                    }.groupBy { it.first to it.second }
            }.distinctUntilChanged().collectLatest { selected ->
                kotlinx.coroutines.coroutineScope {
                    for ((entry, keys) in selected) launch {
                        if (MediaSharing.owns(entry.second)) {
                            val store = MediaSharing.store(context, entry.second, entry.first)
                            val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                                if (key == null || keys.any { it.third == key }) revision.update { it + 1 }
                            }
                            store.registerOnSharedPreferenceChangeListener(listener)
                            try {
                                kotlinx.coroutines.awaitCancellation()
                            } finally {
                                store.unregisterOnSharedPreferenceChangeListener(listener)
                            }
                        }
                        dataStore(entry.second,if(entry.first==0) 1 else entry.first,entry.first==0).data.map { p -> p.asMap().filterKeys { k -> keys.any { it.third == k.name } } }
                            .distinctUntilChanged().drop(1).collect { revision.update { it+1 } }
                    }
                }
            }
        }
    }

    suspend fun profileList(): List<SharingProfile> = profiles.profilesList.first()
        .filterNot { factory.isProfileDeleted(it.id) }.map { SharingProfile(it.id, it.name,it.name) }
    fun alive(id: Int): Boolean = id in 1..com.nuvio.tv.core.profile.ProfileManager.MAX_PROFILES && !factory.isProfileDeleted(id)

    private fun shared(owner: String) = context.getSharedPreferences(owner.removePrefix("shared:"), Context.MODE_PRIVATE)
    private fun dataStore(owner: String, profile: Int,shared:Boolean=false): DataStore<Preferences> = when {
        owner.startsWith("profile:") -> if(shared) factory.getShared(owner.removePrefix("profile:")) else factory.getRaw(profile, owner.removePrefix("profile:"))
        owner.startsWith("global:") -> global.getValue(owner.removePrefix("global:"))
        else -> error("Unknown settings owner")
    }
    suspend fun raw(owner: String, profile: Int,shared:Boolean=false): Map<String, JsonElement> {
        val keys = SharingCatalog.byOwner.getValue(owner).mapTo(HashSet()) { it.key }
        val values = when {
            MediaSharing.owns(owner) -> MediaSharing.store(context, owner, if (shared) 0 else profile).all
            owner.startsWith("shared:") -> sharedSettings.sharingValues(owner.removePrefix("shared:"))
            else -> dataStore(owner, profile, shared).data.first().asMap().entries.associate { it.key.name to it.value }
        }
        return values.filterKeys { it in keys }.mapNotNull { (key, value) ->
            value?.let { runCatching { key to SharingValue.encode(it) }.getOrNull() }
        }.toMap()
    }
    suspend fun read(profile: Int, fields: List<SharingField>): Map<String, JsonElement> {
        val result = LinkedHashMap<String, JsonElement>()
        for ((owner, group) in fields.groupBy { it.owner }) {
            val ownRoots=raw(owner,profile)
            var sharedRoots: Map<String,JsonElement>?=null
            group.forEach { field ->
                val roots=if(field.profiled && SharingPolicy.current.scope(field,profile)==SharingScope.ALL_PROFILES) {
                    sharedRoots ?: raw(owner,profile,true).also { sharedRoots=it }
                } else ownRoots
                SharingSnapshot.read(roots[field.key],field)?.let { result[field.id]=it }
            }
        }
        return result
    }
    suspend fun write(profile: Int, fields: List<SharingField>, values: Map<String, JsonElement>,guard:()->Unit={},shared:Boolean=false) {
        if(fields.isEmpty()) return
        check(alive(profile)) { "This profile was removed." }
        require(fields.all { it.owner != "live" && !it.ownerManaged && SharingCatalog.byId[it.id] == it })
        require(values.filterKeys { it in fields.map(SharingField::id) }.values.all(SharingSnapshot::valid))
        for ((owner, group) in fields.groupBy { it.owner }) {
            guard()
            val before = raw(owner, profile,shared)
            val changes = group.groupBy { it.key }.mapValues { (key, leaves) -> SharingSnapshot.patch(before[key], leaves, values) }
            check(alive(profile)) { "This profile was removed." }
            if(changes.all {(key,value)->before[key]==value}) continue
            if (MediaSharing.owns(owner)) {
                val editor = MediaSharing.store(context, owner, if (shared) 0 else profile).edit()
                changes.forEach { (key, value) -> put(editor, key, value) }
                guard()
                check(alive(profile)) { "This profile was removed." }
                check(editor.commit()) { "Settings could not be saved." }
                if (owner == MediaSharing.NUTUBE && "continue_watching_home" in changes) {
                    com.nuvio.tv.youtube.YouTubeSettings.notifyHomeRowChanged()
                }
            } else if (owner.startsWith("shared:")) {
                val refresh=sharedSettings.sharingEntries(owner.removePrefix("shared:"),changes)
                sharedSettings.validate(refresh)
                val subtitle=org.json.JSONObject()
                val subtitleNames=mapOf("automatic_subtitle_sync_enabled" to "subtitle_sync_enabled","automatic_subtitle_sync_aggressive_mode" to "subtitle_sync_aggressive_mode","automatic_subtitle_sync_tolerance_ms" to "subtitle_sync_tolerance_ms","audio_sync_fallback_enabled" to "subtitle_sync_audio_fallback_enabled","audio_sync_sampling_mode" to "subtitle_sync_audio_sampling_mode")
                if(owner in setOf("shared:nuvio_tv_autosync","shared:nuvio_audio_sync_settings")) for((key,value) in changes) if(value!=null) subtitleNames[key]?.let {subtitle.put(it,org.json.JSONObject(value.toString()))}
                playbackSettings.validate(subtitle)
                val editor = shared(owner).edit()
                changes.forEach { (key, value) -> put(editor, key, value) }
                guard()
                check(editor.commit()) { "Settings could not be saved." }
                sharedSettings.restoreFrom(refresh)
                playbackSettings.restoreFrom(subtitle)
                if(owner=="shared:livetv_network_folder_info") changes["buffer_mb"]?.jsonObject?.get("v")?.jsonPrimitive?.int?.let {com.nuvio.tv.livetv.record.NetworkFolderStore.setBufferMb(context,it)}
                if (owner == "shared:seek_thumbnails") {
                    val saved = shared(owner)
                    com.nuvio.tv.livetv.thumbs.SeekThumbSettings.restore(context,
                        saved.getBoolean("enabled", false), saved.getBoolean("include_4k", false),
                        runCatching { com.nuvio.tv.livetv.thumbs.SeekThumbSettings.When.valueOf(saved.getString("when", "SEEKING")!!) }.getOrNull(),
                        saved.getInt("storage_mb", 50))
                }
            } else dataStore(owner, profile,shared).edit { prefs ->
                guard()
                check(alive(profile)) { "This profile was removed." }
                changes.forEach { (key, value) -> put(prefs, key, value) }
            }
        }
        revision.update { it + 1 }
    }

    companion object {
        fun put(prefs:MutablePreferences,key:String,value:JsonElement?)=SharingPreferenceValues.put(prefs,key,value)
        fun put(editor: SharedPreferences.Editor, key: String, value: JsonElement?) {
            if (value == null) { editor.remove(key); return }
            require(SharingSnapshot.valid(value))
            val obj = value.jsonObject; val v = obj.getValue("v")
            when (obj.getValue("t").jsonPrimitive.content) {
                "b" -> editor.putBoolean(key, v.jsonPrimitive.boolean)
                "i" -> editor.putInt(key, v.jsonPrimitive.int)
                "l" -> editor.putLong(key, v.jsonPrimitive.long)
                "f" -> editor.putFloat(key, v.jsonPrimitive.float)
                "str" -> editor.putString(key, v.jsonPrimitive.content)
                "s" -> editor.putStringSet(key, v.jsonArray.map { it.jsonPrimitive.content }.toSet())
                else -> error("Unsupported preference setting")
            }
        }
    }
}
