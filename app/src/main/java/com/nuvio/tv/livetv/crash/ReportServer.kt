package com.nuvio.tv.livetv.crash

import android.content.Context
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket

/**
 * Shows a report as a small web page on the home network, so it can be copied or downloaded on a
 * phone on the same Wi-Fi. Nothing leaves the home network, there is no size limit (a QR code
 * holds very little), and it only runs while the report screen is open. The address includes a
 * random code, so only someone given the address can read it.
 */
object ReportServer {

    class Handle(val url: String, private val socket: ServerSocket) {
        fun stop() { runCatching { socket.close() } }
    }

    /**
     * Starts serving [text] (read again on every page load); null when there's no home network.
     * [short]: a version that fits one Discord message, offered first when given.
     * [context]: when given, the page's wording comes from resources; otherwise English.
     */
    fun start(title: String, short: (() -> String)? = null, text: () -> String, context: Context? = null): Handle? {
        val ip = localAddress() ?: return null
        val server = bind() ?: return null
        val token = randomToken()
        Thread {
            while (!server.isClosed) {
                val client = try { server.accept() } catch (e: Exception) { break }
                Thread { serve(client, token, title, short, text, context) }.apply { isDaemon = true; start() }
            }
        }.apply { isDaemon = true; name = "report-server"; start() }
        return Handle("http://$ip:${server.localPort}/$token", server)
    }

    private fun bind(): ServerSocket? {
        val anyIpv4 = runCatching { java.net.InetAddress.getByName("0.0.0.0") }.getOrNull()
        for (port in 8080..8090) {
            val s = runCatching {
                if (anyIpv4 != null) ServerSocket(port, 50, anyIpv4) else ServerSocket(port)
            }.getOrNull()
            if (s != null) return s
        }
        return runCatching {
            if (anyIpv4 != null) ServerSocket(0, 50, anyIpv4) else ServerSocket(0)
        }.getOrNull()
    }

    private fun randomToken(): String {
        val chars = "abcdefghjkmnpqrstuvwxyz23456789"
        val r = java.security.SecureRandom()
        return (1..6).map { chars[r.nextInt(chars.length)] }.joinToString("")
    }

    /** This device's address on the home network (Wi-Fi or cable), or null. */
    private fun localAddress(): String? = runCatching {
        val found = NetworkInterface.getNetworkInterfaces().toList()
            .filter {
                it.isUp && !it.isLoopback &&
                    !it.name.startsWith("tun") && !it.name.startsWith("tap") &&
                    !it.name.startsWith("wg") && !it.name.startsWith("ppp")
            }
            .flatMap { nif -> nif.inetAddresses.toList().filter { it is Inet4Address && it.isSiteLocalAddress }.map { nif.name to it.hostAddress } }
        (found.firstOrNull { it.first.startsWith("wlan") || it.first.startsWith("eth") } ?: found.firstOrNull())?.second
    }.getOrNull()

    private fun serve(client: Socket, token: String, title: String, short: (() -> String)?, text: () -> String, context: Context? = null) {
        runCatching {
            client.use { c ->
                c.soTimeout = 5_000
                val reader = c.getInputStream().bufferedReader()
                val request = reader.readLine().orEmpty()
                while (true) { val l = reader.readLine() ?: break; if (l.isEmpty()) break }
                val path = request.split(' ').getOrNull(1).orEmpty().substringBefore('?').trim('/')
                val out = c.getOutputStream()
                fun send(status: String, type: String, content: String, extraHeaders: String = "") {
                    val body = content.toByteArray(Charsets.UTF_8)
                    out.write(
                        ("HTTP/1.1 $status\r\nContent-Type: $type; charset=utf-8\r\nContent-Length: ${body.size}\r\n" +
                            "Cache-Control: no-store\r\n${extraHeaders}Connection: close\r\n\r\n").toByteArray()
                    )
                    out.write(body)
                }
                when {
                    path == token -> send("200 OK", "text/html", page(token, title, short?.invoke(), text(), context))
                    path == "$token/report.txt" && request.startsWith("GET ") -> send(
                        "200 OK", "text/plain", text(),
                        "Content-Disposition: attachment; filename=\"nuvio-iptv-report.txt\"\r\n"
                    )
                    else -> send("404 Not Found", "text/plain", "Not found")
                }
                out.flush()
            }
        }
    }

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    private fun page(token: String, title: String, short: String?, text: String, context: Context? = null): String {
        // The page's wording, in the app's language when a Context was given.
        fun label(res: Int, english: String): String = context?.getString(res) ?: english
        fun labelArgs(res: Int, english: String, vararg args: Any): String =
            context?.getString(res, *args) ?: String.format(java.util.Locale.US, english, *args)
        val copyShort = label(com.nuvio.tv.R.string.iptv_report_copy_short, "Copy short report")
        val shortHint = label(com.nuvio.tv.R.string.iptv_report_short_hint, "fits in one Discord message and keeps everything important. Send the full one only if you're asked for it.")
        val copyFull = label(com.nuvio.tv.R.string.iptv_report_copy_full, "Copy full report")
        val copyReport = label(com.nuvio.tv.R.string.iptv_report_copy, "Copy report")
        // The hint names the button in bold; %1$s is the button's own label.
        val copyHint = labelArgs(com.nuvio.tv.R.string.iptv_report_copy_hint, "Tap %1\$s, then paste it into your message to the developer.", "<b>${esc(copyReport)}</b>")
        val download = label(com.nuvio.tv.R.string.iptv_report_download, "Download full report (.txt)")
        val reload = label(com.nuvio.tv.R.string.iptv_report_reload, "Reload")
        val showFull = label(com.nuvio.tv.R.string.iptv_report_show_full, "Show the full report")
        // For the copy feedback in the script: %1$d is the character count, filled in by JS.
        val copiedTemplate = label(com.nuvio.tv.R.string.iptv_report_copied, "Copied (%1\$d characters). Now paste it into your message.")
        val copyManually = label(com.nuvio.tv.R.string.iptv_report_copy_manually, "Press and hold the text, choose Select all, then Copy.")
        // Inside a JS single-quoted string: escape backslashes and quotes (a translation may
        // carry an apostrophe).
        fun js(s: String) = s.replace("\\", "\\\\").replace("'", "\\'")
        return """<!doctype html>
<html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
<title>${esc(title)}</title>
<style>
body{font-family:-apple-system,Roboto,sans-serif;background:#111;color:#eee;margin:0;padding:16px}
h1{font-size:20px;margin:0 0 6px}
p{color:#aaa;font-size:14px;margin:6px 0 12px}
button,.download{font-size:17px;padding:13px 18px;border:0;border-radius:10px;background:#fff;color:#111;font-weight:600;margin:0 8px 8px 0}
button.alt,.download{background:#2a2d35;color:#eee}
.download{display:inline-block;text-decoration:none}
a{color:#8cf;font-size:15px}
textarea{width:100%;box-sizing:border-box;margin-top:10px;height:55vh;background:#1b1b1f;color:#ddd;border:1px solid #333;border-radius:8px;font-family:monospace;font-size:12px;padding:8px}
#msg{color:#7f7;font-size:15px;min-height:20px}
#full{display:none}
</style></head><body>
<h1>${esc(title)}</h1>
${if (short != null) """<p><b>${esc(copyShort)}</b> ${esc(shortHint)}</p>
<button onclick="copyIt('s')">${esc(copyShort)}</button><button class="alt" onclick="copyIt('r')">${esc(copyFull)}</button>""" else """<p>${copyHint}</p>
<button onclick="copyIt('r')">${esc(copyReport)}</button>"""}
<a class="download" href="/$token/report.txt" download>${esc(download)}</a> <a href="">${esc(reload)}</a>
<div id="msg"></div>
${if (short != null) """<textarea id="s" readonly>${esc(short)}</textarea>
<p><a href="#" onclick="document.getElementById('full').style.display='block';this.style.display='none';return false">${esc(showFull)}</a></p>
<div id="full"><textarea id="r" readonly>${esc(text)}</textarea></div>""" else """<textarea id="r" readonly>${esc(text)}</textarea>"""}
<script>
var copiedTemplate='${js(copiedTemplate)}';
var copyManually='${js(copyManually)}';
function copyIt(id){
  var t=document.getElementById(id);var box=document.getElementById('full');
  if(id=='r'&&box)box.style.display='block';
  t.focus();t.select();t.setSelectionRange(0,t.value.length);
  var ok=false;try{ok=document.execCommand('copy')}catch(e){}
  if(navigator.clipboard&&!ok){navigator.clipboard.writeText(t.value).then(function(){document.getElementById('msg').textContent=copiedTemplate.replace('%1${'$'}d',t.value.length)});return}
  document.getElementById('msg').textContent=ok?copiedTemplate.replace('%1${'$'}d',t.value.length):copyManually;
}
</script></body></html>"""
    }
}
