package com.nuvio.tv.settings.sharing

import kotlinx.serialization.json.*

internal object SharingLiveRouting {
    fun own(key: String, profile: Int): String = if (profile <= 1) key else "${key}_p$profile"
    fun slot(key:String,profile:Int,scope:SharingScope)=if(scope==SharingScope.ALL_PROFILES) "${key}_all" else "${key}_p$profile"
    fun key(key:String,profile:Int,fallback:String):String {
        val field=SharingPolicy.field("live",key) ?: return fallback
        val rules=SharingPolicy.current
        return if(rules.isExplicit(field,profile)) slot(key,profile,rules.scope(field,profile)) else fallback
    }
    fun fields(profile:Int):List<SharingField> {
        val rules=SharingPolicy.current
        val ids=rules.allProfiles+rules.individual.filter { it.endsWith("@$profile") }.map {it.removeSuffix("@$profile")}
        return ids.mapNotNull(SharingCatalog.byId::get).filter {it.owner=="live" && it.canCopy}
    }
    fun keys(profile:Int):Set<String> = fields(profile).flatMap { listOf(it.key,slot(it.key,profile,SharingPolicy.current.scope(it,profile))) }.toSet()
    /** Overlay explicit slots; unconfigured legacy profile groups retain their behavior. */
    fun project(profile:Int,raw:(String)->JsonElement?,effective:(String)->JsonElement?,put:(String,JsonElement?)->Unit) {
        for((key,group) in fields(profile).groupBy {it.key}) {
            val values=group.groupBy {slot(key,profile,SharingPolicy.current.scope(it,profile))}
                .flatMap { (at,leaves) -> SharingSnapshot.readMany(raw(at),leaves).entries.map {it.toPair()} }.toMap()
            put(key,SharingSnapshot.patch(effective(key),group,values))
        }
    }

}
