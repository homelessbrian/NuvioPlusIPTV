package com.nuvio.tv.livetv.sync

import com.nuvio.tv.livetv.model.PlaylistSource
import org.json.JSONArray
import org.json.JSONObject

/** Backup hosts belong to Setup Sync. Other backup formats retain the ordinary playlist fields. */
internal fun projectXtreamBackupHosts(
    data: JSONObject,
    localPlaylists: List<PlaylistSource> = emptyList(),
): JSONObject {
    val entry = data.optJSONObject("playlists") ?: return data
    val raw = entry.optString("v")
    if (raw.isBlank()) return data
    val records = JSONArray(raw)
    val local = localPlaylists.filter { it.xtreamBackupHosts.isNotEmpty() }.associateBy { it.id }
    var changed = false
    for (i in 0 until records.length()) {
        val record = records.optJSONObject(i) ?: continue
        val retained = local[record.optString("id")]?.takeIf {
            it.xtreamServer == record.optString("xtreamServer") &&
                it.xtreamUsername == record.optString("xtreamUsername") &&
                it.xtreamPassword == record.optString("xtreamPassword")
        }
        if (record.remove("xtreamBackupHosts") != null) changed = true
        if (retained != null) {
            record.put("xtreamBackupHosts", JSONArray(retained.xtreamBackupHosts))
            changed = true
        }
    }
    if (!changed) return data
    return JSONObject(data.toString()).apply { getJSONObject("playlists").put("v", records.toString()) }
}
