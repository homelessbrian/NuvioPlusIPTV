package com.nuvio.tv.settings.sharing

import kotlinx.serialization.json.*

internal object SharingLiveMap {
    private fun fields(profile:Int)=SharingLiveRouting.fields(profile)
    fun project(raw: Map<String,JsonElement>, profile: Int): Map<String,JsonElement> {
        val out = raw.toMutableMap()
        for ((key,group) in fields(profile).groupBy { it.key }) {
            val values=group.groupBy { SharingLiveRouting.slot(key,profile,SharingPolicy.current.scope(it,profile)) }
                .flatMap { (at,leaves) -> SharingSnapshot.readMany(raw[at],leaves).entries.map {it.toPair()} }.toMap()
            val value = SharingSnapshot.patch(raw[key],group,values)
            if (value == null) out.remove(key) else out[key] = value
        }
        return out
    }
    fun route(raw: Map<String,JsonElement>, visible: Map<String,JsonElement>, edited: Map<String,JsonElement>, profile: Int): Map<String,JsonElement> {
        val out = edited.toMutableMap()
        fun put(key: String,value: JsonElement?) { if(value == null) out.remove(key) else out[key]=value }
        for ((key,group) in fields(profile).groupBy { it.key }) {
            val original=SharingSnapshot.readMany(raw[key],group)
            val before=SharingSnapshot.readMany(visible[key],group)
            val after=SharingSnapshot.readMany(edited[key],group)
            put(key,SharingSnapshot.patch(edited[key],group,original))
            for((target,changed) in group.filter { before[it.id]!=after[it.id] }.groupBy { SharingLiveRouting.slot(key,profile,SharingPolicy.current.scope(it,profile)) }) {
                put(target,SharingSnapshot.patch(out[target],changed,after))
            }
        }
        return out
    }
}
