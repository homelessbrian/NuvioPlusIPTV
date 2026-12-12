package com.nuvio.tv.livetv.model

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal object XtreamBackupHosts {
    private const val MAX_HOSTS = 5

    fun parse(text: String, primary: String): List<String>? {
        val entries = text.split(',', '\n').map(String::trim).filter(String::isNotEmpty)
        if (entries.size > MAX_HOSTS) return null
        val bases = entries.map { base(it) ?: return null }
        val primaryBase = base(PlaylistSource.cleanXtreamServer(primary))
        return bases.filter { it != primaryBase }.distinct()
    }

    private fun base(input: String): String? {
        if (input.isBlank()) return null
        val raw = if ("://" in input) input else "http://$input"
        if (raw.any(Char::isWhitespace) || raw.any { it in "?#@\\" }) return null
        return raw.toHttpUrlOrNull()?.toString()?.trimEnd('/')
    }
}
