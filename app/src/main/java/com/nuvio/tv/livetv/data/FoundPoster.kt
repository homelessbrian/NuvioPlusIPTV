package com.nuvio.tv.livetv.data

import org.json.JSONObject

/**
 * A poster found for a guide title, as it's remembered: the title's own picture ([raw]) and the
 * ids a poster provider's picture is made from. [type] is "movie" or "series".
 */
internal data class FoundPoster(val raw: String, val id: String, val imdbId: String?, val type: String) {
    fun encode(): String = JSONObject().put("p", raw).put("i", id).put("m", imdbId ?: "").put("t", type).toString()

    companion object {
        /** Null for "nothing found" and for what older versions saved (only the picture's address). */
        fun decode(saved: String): FoundPoster? {
            if (!saved.startsWith("{")) return null
            return runCatching {
                val o = JSONObject(saved)
                FoundPoster(o.getString("p"), o.getString("i"), o.optString("m").ifBlank { null }, o.optString("t", "movie"))
            }.getOrNull()
        }
    }
}
