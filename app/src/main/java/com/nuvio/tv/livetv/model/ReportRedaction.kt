package com.nuvio.tv.livetv.model

// Error messages from network clients can contain signed paths, query parameters or headers.
private val reportUrl = Regex("""(?i)\b(?:https?|rtsp|rtmp|udp|stalker)://[^\s<>"']+""")
private val reportHeader = Regex("""(?i)\b(?:authorization|proxy-authorization|cookie|set-cookie)\s*[:=][^\r\n]*""")
private val reportSecret = Regex("""(?i)\b(?:password|passwd|username|token|api[_-]?key|access[_-]?token|refresh[_-]?token)["']?\s*[:=]\s*(?:"[^"]*"|'[^']*'|[^\s,;&\]\r\n]+)""")

/** File names that say nothing about the account. */
private val plainFiles = setOf("index", "playlist", "master", "manifest", "video", "mono", "stream", "get", "player_api", "xmltv", "portal", "load")
/** Folders that say which kind of link it is. */
private val plainFolders = setOf("live", "timeshift", "movie", "series", "hls", "streaming", "play", "api", "c")
private val plainQueries = setOf("type", "output", "action")

/** The server, the kind of link and the file type stay (they show what went wrong); logins, keys and everything else are hidden. */
private fun redactReportUrl(found: String): String {
    val url = found.trimEnd('.', ',', ';', ':', ')', ']', '}')
    val scheme = url.substringBefore("://")
    if (scheme.equals("stalker", ignoreCase = true)) return "[Stalker stream]" + found.drop(url.length)
    val rest = url.substringAfter("://").substringBefore('#')
    val address = rest.substringBefore('?')
    val host = address.substringBefore('/').substringAfterLast('@')
    val parts = address.substringAfter('/', "").split('/')
    var hidden = 0
    val path = parts.mapIndexed { i, part ->
        val name = part.substringBefore('.')
        val ending = part.substringAfterLast('.', "").takeIf { it.length in 2..5 && i == parts.lastIndex }
        when {
            part.isEmpty() || part.lowercase() in plainFolders -> part
            ending != null && name.lowercase() in plainFiles -> part
            // Numbers after the username and password: the channel, or a catch-up time.
            hidden >= 2 && name.all { it.isDigit() || it == ':' || it == '-' || it == '_' } -> part
            else -> { hidden++; if (ending != null) "***.$ending" else "***" }
        }
    }.joinToString("/")
    val query = if ('?' !in rest) "" else "?" + rest.substringAfter('?').split('&').joinToString("&") { q ->
        val key = q.substringBefore('=')
        if ('=' !in q) "***" else if (key.lowercase() in plainQueries) q else "$key=***"
    }
    return "$scheme://$host" + (if ('/' in address) "/$path" else "") + query + found.drop(url.length)
}

internal fun redactReportText(text: String): String {
    val safe = text.replace(reportHeader, "[redacted header]")
    // Links are read whole; everything between them is searched for logins.
    fun outside(part: String) = part.replace(reportSecret, "[redacted credential]")
    return buildString {
        var from = 0
        for (link in reportUrl.findAll(safe)) {
            append(outside(safe.substring(from, link.range.first)))
            append(redactReportUrl(link.value))
            from = link.range.last + 1
        }
        append(outside(safe.substring(from)))
    }
}
