package com.nuvio.tv.core.server

import android.content.Context
import com.nuvio.tv.R
import fi.iki.elonen.NanoHTTPD
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Base of the setup pages opened on a phone. The address in the QR code (and shown under it) ends in a random code, so
 * only someone who can see the TV gets in. Opening it sets a cookie, which everything else on the page needs.
 */
abstract class PhonePageServer(port: Int, private val pageContext: Context?) : NanoHTTPD(port) {
    private val code: String = SecureRandom().let { r -> (1..CODE_LENGTH).map { CODE_CHARS[r.nextInt(CODE_CHARS.length)] }.joinToString("") }
    private val cookie: String = ByteArray(16).also(SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) }

    fun address(ip: String): String = "http://$ip:$listeningPort/$code"

    final override fun serve(session: IHTTPSession): Response {
        val path = session.uri.trim('/')
        if (session.method == Method.GET && same(path, code)) {
            return page().apply {
                addHeader("Set-Cookie", "${cookieName()}=$cookie; Path=/; HttpOnly; SameSite=Strict")
                addHeader("Cache-Control", "no-store")
                addHeader("Referrer-Policy", "no-referrer")
            }
        }
        if (same(cookieOf(session), cookie)) return answer(session)
        // Close it: an unread body would corrupt the next request on this connection.
        return newFixedLengthResponse(
            Response.Status.FORBIDDEN,
            "text/plain; charset=utf-8",
            pageContext?.getString(R.string.usenet_phone_link_expired) ?: "This link is no longer valid. Scan the QR code on the TV again."
        ).apply { closeConnection(true) }
    }

    /** The page itself. */
    internal abstract fun page(): Response

    /** Everything the page asks for; only reached by a phone that opened it with the code. */
    internal abstract fun answer(session: IHTTPSession): Response

    /** Cookies are shared between ports, so each page has its own name. */
    private fun cookieName() = "nuvio_page_$listeningPort"

    private fun cookieOf(session: IHTTPSession): String? = session.headers["cookie"]
        ?.split(';')
        ?.map { it.trim() }
        ?.firstOrNull { it.startsWith("${cookieName()}=") }
        ?.substringAfter('=')

    private fun same(given: String?, wanted: String) =
        given != null && MessageDigest.isEqual(given.toByteArray(), wanted.toByteArray())

    private companion object {
        const val CODE_LENGTH = 8
        /** Without letters and digits that look alike, for typing it from the TV. */
        const val CODE_CHARS = "abcdefghjkmnpqrstuvwxyz23456789"
    }
}
