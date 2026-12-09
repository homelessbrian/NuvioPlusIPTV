package com.nuvio.tv.settings.sharing

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Local choices, separated by account; preference values remain with their native owners. */
internal object SharingPolicy {
    const val KEY="settings_sharing_v1"
    private val lock=Any()
    var legacyChoice:(SharingField)->Boolean?={null}
    private val mutable=MutableStateFlow(SharingRules())
    val state:StateFlow<SharingRules> = mutable
    val current:SharingRules get()=synchronized(lock) { selectAccount();mutable.value }
    private val event=MutableStateFlow(0L)
    val events:StateFlow<Long> = event
    fun changed() {synchronized(lock) {event.value=event.value+1}}
    private var write:(String)->Boolean={false}
    private var encoded:String?=null
    var initialized=false
        private set
    private var identity:(()->String)?=null
    private var account:String?=null
    private var readAccount:((String)->String?)?=null
    private var writeAccount:((String,String)->Boolean)?=null
    private fun selectAccount() {
        val next=identity?.invoke() ?: return
        if(next==account) return
        val raw=readAccount?.invoke(next)
        account=next;encoded=raw
        mutable.value=SharingRules.decode(raw).copy(revision=mutable.value.revision+1)
    }
    fun bindAccount(current:()->String,read:(String)->String?,persist:(String,String)->Boolean)=synchronized(lock) {
        identity=current;readAccount=read;writeAccount=persist;account=null;selectAccount()
    }
    fun ensureAccount()=synchronized(lock) {selectAccount()}
    fun install(saved:String?,persist:(String)->Boolean)=synchronized(lock) {
        identity=null;account=null;readAccount=null;writeAccount=null
        write=persist;initialized=true
        encoded=saved;mutable.value=SharingRules.decode(saved).copy(revision=mutable.value.revision+1)
    }
    fun reload(text:String?)=synchronized(lock) {
        if(encoded!=text) {encoded=text;mutable.value=SharingRules.decode(text).copy(revision=mutable.value.revision+1)}
    }
    suspend fun save(next:SharingRules,expectedRevision:Long=current.revision)=saveNow(next,expectedRevision)
    fun saveNow(next:SharingRules,expectedRevision:Long=current.revision)=synchronized(lock) {
        selectAccount()
        check(mutable.value.revision==expectedRevision) {"Sharing choices changed. Try again."}
        val raw=next.encode()
        if(raw!=encoded) {
            val id=account
            check(if(id!=null) writeAccount?.invoke(id,raw)==true else write(raw)) {"The sharing choices could not be saved on this device."}
            encoded=raw;mutable.value=next.copy(revision=expectedRevision+1)
        }
    }
    fun field(owner:String,key:String):SharingField? = SharingCatalog.byOwner[owner]?.firstOrNull {it.key==key && it.path.isEmpty()}
    fun canSync(owner:String,key:String,profile:Int,legacy:Boolean?=null):Boolean = field(owner,key)?.let {current.canSync(it,profile,legacy)} ?: true
}

/** Typed raw-owner values; nested JSON settings remain independent of their siblings. */
internal object SharingValue {
    fun encode(value: Any): kotlinx.serialization.json.JsonElement = when (value) {
        is Boolean -> entry("b", kotlinx.serialization.json.JsonPrimitive(value))
        is Int -> entry("i", kotlinx.serialization.json.JsonPrimitive(value))
        is Long -> entry("l", kotlinx.serialization.json.JsonPrimitive(value))
        is Float -> entry("f", kotlinx.serialization.json.JsonPrimitive(value))
        is Double -> entry("d", kotlinx.serialization.json.JsonPrimitive(value))
        is String -> entry("str", kotlinx.serialization.json.JsonPrimitive(value))
        is Set<*> -> entry("s", kotlinx.serialization.json.JsonArray(value.filterIsInstance<String>().sorted().map { kotlinx.serialization.json.JsonPrimitive(it) }))
        else -> error("Unsupported setting type")
    }
    private fun entry(type: String, value: kotlinx.serialization.json.JsonElement) =
        kotlinx.serialization.json.JsonObject(mapOf("t" to kotlinx.serialization.json.JsonPrimitive(type), "v" to value))
}
