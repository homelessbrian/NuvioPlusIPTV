package com.nuvio.tv.livetv.thumbs

import android.content.Context
import android.text.TextUtils
import com.nuvio.tv.R
import fi.iki.elonen.NanoHTTPD
import java.util.UUID

/**
 * A one-field page on the home network for sending the Seekr key from a phone, open only while the
 * TV shows its QR code. The address carries a random word, so only someone who can see the screen
 * can use it, and the page never shows a saved key.
 */
class SeekrKeyServer private constructor(
    private val context: Context,
    private val onKey: (String) -> Unit,
    port: Int,
) : NanoHTTPD(port) {

    val path: String = "/" + UUID.randomUUID().toString().take(8)

    override fun serve(session: IHTTPSession): Response {
        if (session.uri != path) return newFixedLengthResponse(Response.Status.NOT_FOUND, MIME_PLAINTEXT, "Not found")
        if (session.method != Method.POST) return page(null)
        val length = session.headers["content-length"]?.toIntOrNull() ?: 0
        if (length !in 1..2_000) return page(R.string.iptv_seekr_page_invalid)
        val form = HashMap<String, String>()
        runCatching { session.parseBody(form) }
        @Suppress("DEPRECATION")
        val key = seekrKey(session.parms["key"]) ?: return page(R.string.iptv_seekr_page_invalid)
        onKey(key)
        return page(R.string.iptv_seekr_page_saved)
    }

    private fun text(res: Int): String = TextUtils.htmlEncode(context.getString(res))

    private fun page(message: Int?): Response = newFixedLengthResponse(
        Response.Status.OK,
        "text/html; charset=utf-8",
        """<!DOCTYPE html><html><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>${text(R.string.iptv_seekr_page_label)}</title>
<style>body{font-family:sans-serif;background:#0e1218;color:#fff;margin:24px;text-align:start}
input,button{box-sizing:border-box;width:100%;font-size:18px;padding:14px;margin-top:12px;border-radius:8px;border:0}</style></head>
<body><h2>${text(R.string.iptv_seekr_page_label)}</h2>
${message?.let { "<p>${text(it)}</p>" }.orEmpty()}
<form method="post" action="$path"><input name="key" autocomplete="off" autocapitalize="off" spellcheck="false">
<button type="submit">${text(R.string.action_save)}</button></form></body></html>""",
    )

    companion object {
        /** Null when no port could be opened. [context] is the one whose language the page uses. */
        fun start(context: Context, onKey: (String) -> Unit): SeekrKeyServer? {
            for (port in 8130 until 8140) {
                try {
                    return SeekrKeyServer(context, onKey, port).apply { start(SOCKET_READ_TIMEOUT, false) }
                } catch (_: Exception) {
                }
            }
            return null
        }
    }
}
