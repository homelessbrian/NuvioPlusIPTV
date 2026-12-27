package com.nuvio.tv.core.network

/**
 * True only for local-network hosts. Those are the only hosts allowed a self-signed certificate
 * when the normal check fails (home NAS, media servers, routers).
 */
internal fun isLocalNetworkHost(host: String): Boolean {
    val h = host.lowercase().trimEnd('.')
    if (h == "localhost" || h == "::1") return true
    if (':' in h) return h.startsWith("fe80:") || h.startsWith("fc") || h.startsWith("fd")
    val octets = h.split('.').map { it.toIntOrNull() }
    if (octets.size == 4 && octets.all { it != null && it in 0..255 }) {
        val a = octets[0]!!
        val b = octets[1]!!
        return a == 10 || a == 127 || (a == 172 && b in 16..31) || (a == 192 && b == 168) ||
            (a == 169 && b == 254) || (a == 100 && b in 64..127)
    }
    return '.' !in h || h.endsWith(".local") || h.endsWith(".lan") || h.endsWith(".home.arpa")
}
