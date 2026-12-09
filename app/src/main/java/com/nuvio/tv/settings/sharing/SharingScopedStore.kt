package com.nuvio.tv.settings.sharing

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Routes only explicitly shared fields. Unconfigured stores retain their existing behavior. */
internal class SharingScopedStore(
    private val own: DataStore<Preferences>, private val shared: () -> DataStore<Preferences>,
    private val profile: Int, private val owner: String, private val lock: Mutex,
) : DataStore<Preferences> {
    private fun fields() = SharingCatalog.byOwner[owner].orEmpty().filter {
        it.path.isEmpty() && it.canCopy && SharingPolicy.current.isExplicit(it, profile) &&
            SharingPolicy.current.scope(it, profile) == SharingScope.ALL_PROFILES
    }
    private fun view(local: Preferences, common: Preferences): Preferences {
        val out = local.toMutablePreferences()
        for (field in fields()) SharingPreferenceValues.put(out, field.key,
            common.asMap().entries.firstOrNull { it.key.name == field.key }?.value?.let(SharingValue::encode))
        return out.toPreferences()
    }
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    override val data: Flow<Preferences> = SharingPolicy.state.map {fields()}.distinctUntilChanged().flatMapLatest {
        if (fields().isEmpty()) own.data
        else combine(own.data, shared().data) { local, common -> view(local, common) }
    }.distinctUntilChanged()
    override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences = lock.withLock {
        if (fields().isEmpty()) return@withLock own.updateData(transform)
        val common = shared().data.first()
        val changed = linkedMapOf<String, kotlinx.serialization.json.JsonElement?>()
        val result = own.updateData { raw ->
            val before = view(raw, common)
            val after = transform(before)
            val out = after.toMutablePreferences()
            for (field in fields()) {
                fun get(p: Preferences) = p.asMap().entries.firstOrNull { it.key.name == field.key }?.value?.let(SharingValue::encode)
                if (get(before) != get(after)) changed[field.key] = get(after)
                SharingPreferenceValues.put(out, field.key, get(raw))
            }
            out.toPreferences()
        }
        if (changed.isNotEmpty()) shared().edit { out -> changed.forEach { (key, value) -> SharingPreferenceValues.put(out, key, value) } }
        view(result, shared().data.first())
    }
}

/** Explicit views preserve every untouched raw key, including legacy matched-profile data. */
internal class SharingLiveStore(private val raw:DataStore<Preferences>,private val profile:StateFlow<Int>):DataStore<Preferences> {
    private data class Projection(val raw:Preferences,val visible:Preferences,val profile:Int,val revision:Long)
    @Volatile private var last:Projection?=null
    private fun encode(p:Preferences,id:Int):Map<String,kotlinx.serialization.json.JsonElement> {
        val keys=SharingLiveRouting.keys(id)
        return p.asMap().entries.mapNotNull { (key,value) -> if(key.name in keys) key.name to SharingValue.encode(value) else null }.toMap()
    }
    fun view(p:Preferences,id:Int):Preferences {
        val revision=SharingPolicy.current.revision
        last?.takeIf {it.profile==id && it.revision==revision && (it.raw===p || it.visible===p)}?.let {return it.visible}
        val before=encode(p,id)
        if(before.isEmpty() && SharingLiveRouting.fields(id).isEmpty()) return p
        val projected=SharingLiveMap.project(before,id)
        val out=p.toMutablePreferences()
        for(key in before.keys+projected.keys) if(before[key]!=projected[key]) SharingPreferenceValues.put(out,key,projected[key])
        return out.toPreferences().also {last=Projection(p,it,id,revision)}
    }
    override val data:Flow<Preferences> = combine(raw.data,SharingPolicy.state,profile) {p,_,id->view(p,id)}.distinctUntilChanged()
    override suspend fun updateData(transform:suspend (Preferences)->Preferences):Preferences {
        val id=profile.value
        val result=raw.updateData { before ->
            val visible=view(before,id)
            val edited=transform(visible)
            val original=encode(before,id);val display=encode(visible,id);val next=encode(edited,id)
            val routed=SharingLiveMap.route(original,display,next,id)
            val out=edited.toMutablePreferences()
            for(key in original.keys+display.keys+next.keys+routed.keys) if(next[key]!=routed[key]) SharingPreferenceValues.put(out,key,routed[key])
            out.toPreferences()
        }
        return view(result,id)
    }
}
