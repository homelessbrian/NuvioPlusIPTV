package com.nuvio.tv.livetv.data

import com.nuvio.tv.livetv.model.LiveChannel

/** Order-independent, allocation-free guide inputs; playback URLs and artwork do not match EPG. */
internal fun guideChannelSignature(channels: List<LiveChannel>): String {
    var sum = 0L
    var xor = 0L
    for (c in channels) {
        var h = -3750763034362895579L
        h = h.guideField(c.key).guideField(c.sourceId).guideField(c.groupId)
        h = h.guideField(c.name).guideField(c.tvgId).guideField(c.tvgName)
        h = (h xor c.tvgShiftMinutes.toLong()) * 1099511628211L
        sum += h
        xor = xor xor h
    }
    return "${channels.size}:$sum:$xor"
}

private fun Long.guideField(value: String?): Long {
    var hash = (this xor (value?.length?.toLong() ?: -1L)) * 1099511628211L
    value?.forEach { hash = (hash xor it.code.toLong()) * 1099511628211L }
    return hash
}
