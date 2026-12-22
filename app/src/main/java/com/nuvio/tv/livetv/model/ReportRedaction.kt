package com.nuvio.tv.livetv.model

// Error messages from network clients can contain signed paths, query parameters or headers.
private val reportUrl = Regex("""(?i)\b(?:https?|rtsp|rtmp|udp|stalker)://[^\s<>"']+""")
private val reportHeader = Regex("""(?i)\b(?:authorization|proxy-authorization|cookie|set-cookie)\s*[:=][^\r\n]*""")
private val reportSecret = Regex("""(?i)\b(?:password|passwd|username|token|api[_-]?key|access[_-]?token|refresh[_-]?token)["']?\s*[:=]\s*(?:"[^"]*"|'[^']*'|[^\s,;&\]\r\n]+)""")

internal fun redactReportText(text: String): String =
    text.replace(reportUrl, "[redacted URL]")
        .replace(reportHeader, "[redacted header]")
        .replace(reportSecret, "[redacted credential]")
