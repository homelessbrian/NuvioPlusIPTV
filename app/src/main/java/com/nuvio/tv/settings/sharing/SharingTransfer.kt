package com.nuvio.tv.settings.sharing

import kotlinx.serialization.json.*

/** Granular masks run before a transport can replace any local settings. */
internal object SharingTransfer {
    const val PREFIX="settings_share_v1_"
    private val suffix=Regex("_p(\\d+)$")
    private const val PLATFORM="tv"
    fun isShared(key:String)=key.startsWith(PREFIX+PLATFORM+"_shared/")
    fun bridge(key:String):Pair<SharingField,Int>? {
        if(!key.startsWith(PREFIX+PLATFORM+"_")) return null
        val profile=if(isShared(key)) 1 else key.substringAfter(PREFIX+PLATFORM+"_p","").substringBefore('/').toIntOrNull() ?: return null
        return SharingCatalog.byId[key.substringAfter('/')]?.let {it to profile}
    }
    /** A group has one value; a detached main profile must not overwrite that value on sync. */
    fun wire(field:SharingField,profile:Int,scope:SharingScope=SharingPolicy.current.scope(field,profile)) =
        PREFIX+PLATFORM+(if(field.profiled && scope==SharingScope.ALL_PROFILES) "_shared/" else "_p$profile/")+field.id
    fun legacyWire(field:SharingField):String? {
        // These never used the old transport; an old category switch cannot opt them in.
        if(field.key in setOf("remote_buttons_v1","playback_brightness","include_4k") || field.owner in setOf("shared:image_performance","shared:livetv_network_folder_info")) return null
        if(field.owner=="live") return field.key
        if(field.owner.endsWith(":seek_thumbnails")) return "seek_thumbs_${field.key}"
        if(field.coreFeature!=null) return null
        if(field.owner.startsWith("shared:")) return "tv_setting_v1_${field.owner.removePrefix("shared:")}_${field.key}"
        if(field.owner.startsWith("native:")) return "mobile_setting_v1_${when(field.owner) {"native:livetv_dns"->"dns_choice";"native:nuvio_sentry_settings"->"crash_reports_enabled";else->field.key}}"
        return null
    }
    var profileSlot: (String) -> Int? = { null }
    internal data class Alias(val fields:List<SharingField>,val profile:Int?)
    internal fun alias(key:String):Alias? {
        var owner:String?=null; var name:String?=null; var profile:Int?=1
        when {
            key.startsWith("tv_setting_v1_datastore_") -> {
                val tail=key.removePrefix("tv_setting_v1_datastore_")
                val slot=tail.substringBefore('_'); val feature=tail.substringAfter('_').substringBefore('.')
                owner=if(slot=="global") "global:$feature" else "profile:$feature"
                name=tail.substringAfter('.');profile=slot.removePrefix("p").toIntOrNull() ?: 1
            }
            key.startsWith("seek_thumbs_") -> {
                owner="shared:seek_thumbnails";name=key.removePrefix("seek_thumbs_")
            }
            key.startsWith("mobile_setting_v1_layout_") -> {
                name=key.removePrefix("mobile_setting_v1_layout_").replace(suffix,"")
                owner="live";profile=suffix.find(key)?.groupValues?.get(1)?.toIntOrNull() ?: 1
            }
            key.startsWith("mobile_setting_v1_") -> {
                val tail=key.removePrefix("mobile_setting_v1_")
                name=tail.substringBefore("_profile_")
                if("_profile_" in tail) profile=profileSlot(tail.substringAfter("_profile_"))
                if(name=="crash_reports_enabled") {owner="native:nuvio_sentry_settings";name="enabled"}
                else if(name=="dns_choice") {owner="native:livetv_dns";name="choice"}
            }
            else -> {
                val subtitle=mapOf("subtitle_sync_enabled" to ("nuvio_tv_autosync" to "automatic_subtitle_sync_enabled"),
                    "subtitle_sync_aggressive_mode" to ("nuvio_tv_autosync" to "automatic_subtitle_sync_aggressive_mode"),
                    "subtitle_sync_tolerance_ms" to ("nuvio_tv_autosync" to "automatic_subtitle_sync_tolerance_ms"),
                    "subtitle_sync_audio_fallback_enabled" to ("nuvio_audio_sync_settings" to "audio_sync_fallback_enabled"),
                    "subtitle_sync_audio_sampling_mode" to ("nuvio_audio_sync_settings" to "audio_sync_sampling_mode"))
                subtitle[key]?.let {owner="shared:${it.first}";name=it.second}
                if(owner==null) for(field in SharingCatalog.fields.filter {it.owner.startsWith("shared:")}) {
                    if(key=="tv_setting_v1_${field.owner.removePrefix("shared:")}_${field.key}") {owner=field.owner;name=field.key;break}
                }
            }
        }
        val fields=SharingCatalog.fields.filter {it.key==name && (if(owner!=null) it.owner==owner else it.owner.startsWith("native:"))}
        return fields.takeIf {it.isNotEmpty()}?.let {Alias(it,profile)}
    }
    /** Also used when a UUID-bound legacy entry is adopted after profiles finish loading. */
    fun nativeAlias(key:String,incoming:JsonElement?,previous:JsonElement?,strip:Boolean=false):JsonElement? {
        val entry=alias(key) ?: return incoming
        val profile=entry.profile ?: return incoming // Kept opaque until its original profile is known.
        val values=entry.fields.mapNotNull { field ->
            val allowed = field.ownerManaged || ((AccountSwitches.sharedSeek(field) ||
                !SharingPolicy.current.isManaged(field, profile)) && SharingPolicy.current.canSync(field, profile))
            SharingSnapshot.read(if(allowed) incoming else if(strip) null else previous,field)?.let {field.id to it}
        }.toMap()
        return SharingSnapshot.patch(incoming ?: previous,entry.fields,values)
    }
    fun live(view: JsonObject, from: JsonObject=JsonObject(emptyMap()), legacy: (String)->Boolean={true}, strip: Boolean=false): JsonObject {
        val out=linkedMapOf<String,JsonElement>()
        for(key in view.keys+from.keys) {
            val bridge=bridge(key)
            if(bridge!=null) {
                val (field,profile)=bridge
                if (AccountSwitches.sharedSeek(field)) continue
                val allowed=if(isShared(key)) SharingPolicy.current.canSyncShared(field) else SharingPolicy.current.canSync(field,profile)
                (if(allowed) view[key] else if(strip) null else from[key])?.let { out[key]=it }
                continue
            }
            if(key=="tv_setting_v1_usenet_performance") {
                val fields=SharingCatalog.byOwner["shared:usenet_performance"].orEmpty().map { it.copy(path=listOf(it.key)) }
                val values=fields.mapNotNull { leaf ->
                    val original=SharingCatalog.byId[leaf.id.substringBefore('#')] ?: return@mapNotNull null
                    val allowed=!SharingPolicy.current.isManaged(original,1) && SharingPolicy.current.canSync(original,1)
                    SharingSnapshot.read(if(allowed) view[key] else if(strip) null else from[key],leaf)?.let { leaf.id to it }
                }.toMap()
                SharingSnapshot.patch(view[key] ?: from[key],fields,values)?.let { out[key]=it }
                continue
            }
            if(alias(key)!=null) {
                nativeAlias(key,view[key],from[key],strip)?.let {out[key]=it}
                continue
            }
            val match=suffix.find(key); val id=match?.groupValues?.get(1)?.toIntOrNull() ?: 1
            val sharedSlot=key.endsWith("_all")
            val base=if(sharedSlot) key.removeSuffix("_all") else key.replace(suffix,"")
            val fields=SharingCatalog.byOwner["live"].orEmpty().filter { it.key==base }
            if(fields.isEmpty()) { (if(legacy(key)) view[key] else if(strip) null else from[key])?.let { out[key]=it }; continue }
            val values=fields.mapNotNull { field ->
                val legacyChoice=SharingPolicy.legacyChoice(field)
                val allowed=if(field.ownerManaged) legacy(key) else if(sharedSlot || (match==null && field.defaultAllProfiles)) SharingPolicy.current.canSyncShared(field,legacyChoice) else SharingPolicy.current.canSync(field,id,legacyChoice)
                val root=if(allowed) view[key] else if(strip) null else from[key]
                SharingSnapshot.read(root,field)?.let { field.id to it }
            }.toMap()
            SharingSnapshot.patch(view[key] ?: from[key],fields,values)?.let { out[key]=it }
        }
        return JsonObject(out)
    }
    private fun allowed(field:SharingField,profile:Int,sourceProfile:Int?,respectDeviceSync:Boolean):Boolean {
        val rules=SharingPolicy.current
        if(sourceProfile!=null && (!field.canCopy || rules.isExplicit(field,profile) || rules.isExplicit(field,sourceProfile))) return false
        if(field.ownerManaged) return sourceProfile==null
        if(!respectDeviceSync) return true
        // "Applies to" must not take a setting away from Nuvio's account; only "Only this TV" does.
        if(rules.handledByNuvio(field,profile)) return rules.canSync(field,profile)
        return !rules.isManaged(field,profile) && rules.canSync(field,profile)
    }
    fun coreAllowed(feature:String,key:String,profile:Int,sourceProfile:Int?=null,respectDeviceSync:Boolean=true):Boolean =
        SharingCatalog.fields.filter {it.coreFeature==feature && it.key==key}.all {allowed(it,profile,sourceProfile,respectDeviceSync)}
    /**
     * The keys a pull must not overwrite: held back until now (see [SharingRules.heldBefore]), or just shared
     * from this TV. One this TV never changed counts too, so its usual value isn't replaced by an old one.
     */
    fun keepOnce(feature:String,localKeys:Collection<String>,profile:Int):Set<String> {
        val rules=SharingPolicy.current
        return SharingCatalog.fields.filter { it.coreFeature==feature &&
            (rules.mustSend(it,profile) || (it.key in localKeys && rules.heldBefore(it,profile))) }.mapTo(HashSet()) { it.key }
    }
    /** Shared by another TV and not fetched yet: a push from here leaves the account's value alone. */
    private fun awaited(feature:String,key:String,profile:Int):Boolean {
        val rules=SharingPolicy.current
        return SharingCatalog.fields.any { it.coreFeature==feature && it.key==key && rules.mustFetch(it,profile) }
    }
    /** After an ordinary push: what was shared from here went up with it. */
    fun sent(ids:Set<String>) {
        if(!SharingPolicy.initialized || ids.isEmpty()) return
        runCatching { val rules=SharingPolicy.current; SharingPolicy.saveNow(rules.settled(ids),rules.revision) }
    }
    /** After a pull (and the push it may need) went through. [exchanged] is what was waiting when it began. */
    fun handedBack(profile:Int,exchanged:Set<String>) {
        if(!SharingPolicy.initialized) return
        // A choice made at the same moment wins; the next pull tries again.
        runCatching { val rules=SharingPolicy.current; SharingPolicy.saveNow(rules.handBack(profile).settled(exchanged),rules.revision) }
    }
    /** Keep blocked fields and unknown future fields in the server blob during replacement pushes. */
    fun core(view: JsonObject,from: JsonObject,profile: Int,preserveUnknown: Boolean=false,sourceProfile:Int?=null,respectDeviceSync:Boolean=true): JsonObject {
        val out=if(preserveUnknown) from.toMutableMap() else view.toMutableMap()
        for(feature in view.keys+from.keys) {
            val group=SharingCatalog.fields.filter { it.coreFeature==feature }
            if(group.isEmpty()) { view[feature]?.let { out[feature]=it }; continue }
            val v=view[feature]; val f=from[feature]
            if(v is JsonObject || f is JsonObject) {
                val incoming=(v as? JsonObject).orEmpty(); val previous=(f as? JsonObject).orEmpty()
                val merged=if(preserveUnknown) previous.toMutableMap() else incoming.toMutableMap()
                for(key in incoming.keys+previous.keys) {
                    if(coreAllowed(feature,key,profile,sourceProfile,respectDeviceSync) && !(preserveUnknown && awaited(feature,key,profile))) { if(key in incoming) merged[key]=incoming.getValue(key) else if(!preserveUnknown || group.any { it.key==key }) merged.remove(key) }
                    else { if(key in previous) merged[key]=previous.getValue(key) else merged.remove(key) }
                }
                out[feature]=JsonObject(merged)
            } else {
                val allowed=group.all { allowed(it,profile,sourceProfile,respectDeviceSync) }
                val value=if(allowed) v else f
                if(value==null) out.remove(feature) else out[feature]=value
            }
        }
        return JsonObject(out)
    }
    fun entry(field: SharingField,profile: Int,value: JsonElement?,identity:String?=null): JsonElement = buildJsonObject {
        put("t","str")
        put("v",buildJsonObject { put("version",1); identity?.let { put("profileIdentity",it) }; put("scope",SharingPolicy.current.scope(field,profile).name); put("value",value ?: JsonNull) }.toString())
    }
    data class Incoming(val field: SharingField,val profile: Int,val scope: SharingScope,val value: JsonElement?,val identity:String?=null,val shared:Boolean=false)
    fun incoming(key: String,entry: JsonElement,force:Boolean=false): Incoming? {
        val (field,profile)=bridge(key) ?: return null
        if(profile !in 1..20 || (if(force) field.ownerManaged || (field.owner=="live" && !field.profiled) else !field.canBridge) || (!force && !(if(isShared(key)) SharingPolicy.current.canSyncShared(field) else SharingPolicy.current.canSync(field,profile)))) return null
        val outer=entry as? JsonObject ?: return null
        if(outer["t"]?.jsonPrimitive?.content!="str") return null
        val text=outer["v"]?.jsonPrimitive?.content ?: return null
        require(text.length<=4*1024*1024) { "Settings entry is too large." }
        val obj=Json.parseToJsonElement(text).jsonObject
        require(obj["version"]?.jsonPrimitive?.intOrNull==1)
        val scope=SharingScope.valueOf(obj.getValue("scope").jsonPrimitive.content)
        // An older version on another TV may still send what Nuvio's account now carries. Backups still restore it.
        if(!force && !isShared(key) && SharingPolicy.current.handledByNuvio(field,profile)) return null
        val value=obj["value"].takeUnless { it==JsonNull }
        require(value==null || SharingSnapshot.valid(value))
        if(value!=null && field.valueType!=null && field.path.isEmpty()) require(value.jsonObject["t"]?.jsonPrimitive?.content==field.valueType) { "Invalid settings value type." }
        if (MediaSharing.owns(field.owner)) {
            require(isShared(key) == (scope == SharingScope.ALL_PROFILES))
            if (value != null) MediaSharing.validate(field, value)
        }
        require(!isShared(key) || field.profiled && scope==SharingScope.ALL_PROFILES)
        return Incoming(field,profile,scope,value,obj["profileIdentity"]?.jsonPrimitive?.content,isShared(key))
    }
}
