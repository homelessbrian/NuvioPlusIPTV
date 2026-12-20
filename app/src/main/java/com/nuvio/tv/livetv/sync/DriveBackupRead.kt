/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.tv.livetv.sync

import org.json.JSONObject

/** Only an empty file listing means that a new backup should be created. */
internal object DriveBackupRead {
    fun fileId(response: String): String? {
        val files = parse(response).optJSONArray("files") ?: error("Invalid Drive file list")
        if (files.length() == 0) return null
        val id = files.optJSONObject(0)?.opt("id") as? String
        return id?.takeIf { it.isNotBlank() } ?: error("Missing Drive file ID")
    }

    suspend fun read(id: String?, download: suspend (String) -> String): JSONObject? {
        if (id == null) return null
        val envelope = parse(download(id))
        check(envelope.optJSONObject("data") != null) { "Invalid Drive backup" }
        return envelope
    }

    // Never include the contents of a malformed backup in an error message.
    private fun parse(response: String): JSONObject =
        runCatching { JSONObject(response) }.getOrNull() ?: error("Invalid Drive response")
}
