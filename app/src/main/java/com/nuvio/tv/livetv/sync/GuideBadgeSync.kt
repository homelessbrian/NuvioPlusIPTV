/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.tv.livetv.sync

import org.json.JSONObject

/**
 * Older Mobile builds apply their layout copy after importing the shared badge preference.
 * If those disagree, the next sync can send the layout value back as a new edit. Keep an
 * existing copy in step with the winning shared value before sending the setup to Mobile.
 */
internal object GuideBadgeSync {
    private const val KEY = "show_quality_badges"
    private const val LAYOUT = "mobile_setting_v1_layout_"
    private val profileKey = Regex("""${KEY}_p[1-9]\d*""")

    /**
     * Only [shared] can supply a choice. [outgoing] can also include settings whose sync
     * is off. Return the original snapshot when no repair is needed.
     */
    fun forMobile(shared: JSONObject, outgoing: JSONObject): JSONObject {
        var result = outgoing
        outgoing.keys().forEach { alias ->
            if (!alias.startsWith(LAYOUT + KEY)) return@forEach
            // Explicit profile routing can block the phone copy independently of the TV key.
            if (!shared.has(alias)) return@forEach
            val key = alias.removePrefix(LAYOUT)
            if (key != KEY && !profileKey.matches(key)) return@forEach
            val choice = shared.optJSONObject(key)?.booleanValue() ?: return@forEach
            if (outgoing.optJSONObject(key)?.booleanValue() != choice) return@forEach
            val previous = outgoing.optJSONObject(alias) ?: return@forEach
            val oldValue = previous.booleanValue() ?: return@forEach
            if (choice == oldValue) return@forEach

            // Keep opaque entries and nested objects intact, including on a repair-only sync.
            if (result === outgoing) {
                result = JSONObject()
                outgoing.keys().forEach { name -> result.put(name, outgoing.get(name)) }
            }
            result.put(alias, JSONObject(previous.toString()).put("v", choice))
        }
        return result
    }

    private fun JSONObject.booleanValue(): Boolean? =
        if (opt("t") == "b") opt("v") as? Boolean else null
}
