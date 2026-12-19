package app.rewake

import android.content.Context
import android.util.Log
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.concurrent.Executors
import kotlin.concurrent.thread

/**
 * Minimal HTTP server for remote control. Only accepts connections from the tailnet
 * (100.64.0.0/10 and fd7a:115c:a1e0::/48), localhost and, if allowed, the local network.
 */
object RemoteServer {
    private const val TAG = "Remote"
    private var server: ServerSocket? = null
    private var port = 0
    private val pool = Executors.newFixedThreadPool(8)

    @Synchronized
    fun start(ctx: Context, p: Int) {
        if (server != null && port == p && server?.isClosed == false) return
        stop()
        try {
            val ss = ServerSocket()
            ss.reuseAddress = true
            ss.bind(InetSocketAddress(p))
            server = ss
            port = p
            val app = ctx.applicationContext
            thread(name = "http-$p", isDaemon = true) {
                while (!ss.isClosed) {
                    try {
                        val s = ss.accept()
                        pool.execute { handle(app, s) }
                    } catch (_: IOException) {
                    }
                }
            }
            Log.i(TAG, "listening on $p")
            Discovery.register(app, p)
        } catch (e: Exception) {
            Log.e(TAG, "start", e)
        }
    }

    @Synchronized
    fun stop() {
        runCatching { server?.close() }
        Discovery.unregister()
        server = null
    }

    fun addresses(): List<String> = runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList() }
            .filterIsInstance<Inet4Address>()
            .map { it.hostAddress ?: "" }
            .sortedBy { if (it.startsWith("100.")) 0 else 1 }
    }.getOrDefault(emptyList())

    private fun allowed(a: InetAddress): Boolean {
        if (a.isLoopbackAddress) return true
        val b = a.address.map { it.toInt() and 255 }
        val lan = Store.s.settings.allowLan
        if (a is Inet4Address) {
            if (b[0] == 100 && b[1] in 64..127) return true
            if (lan && a.isSiteLocalAddress) return true
        } else if (a is Inet6Address) {
            if (b[0] == 0xfd && b[1] == 0x7a && b[2] == 0x11 && b[3] == 0x5c && b[4] == 0xa1 && b[5] == 0xe0) return true
            if (lan && (a.isSiteLocalAddress || a.isLinkLocalAddress || (b[0] and 0xfe) == 0xfc)) return true
        }
        return false
    }

    class Req(val method: String, val path: String, val query: Map<String, String>, val headers: Map<String, String>, val body: String)
    class Res(val code: Int, val type: String, val body: ByteArray) {
        companion object {
            fun json(o: Any, code: Int = 200) = Res(code, "application/json; charset=utf-8", o.toString().toByteArray())
            fun text(t: String, code: Int) = Res(code, "text/plain; charset=utf-8", t.toByteArray())
        }
    }

    private fun readLine(i: InputStream): String? {
        val bo = ByteArrayOutputStream()
        while (true) {
            val c = i.read()
            if (c == -1) return if (bo.size() == 0) null else bo.toString("UTF-8")
            if (c == '\n'.code) break
            if (c != '\r'.code) bo.write(c)
            if (bo.size() > 16384) throw IOException("line too long")
        }
        return bo.toString("UTF-8")
    }

    private fun decode(s: String) = runCatching { URLDecoder.decode(s, "UTF-8") }.getOrDefault(s)

    private fun handle(ctx: Context, s: Socket) {
        s.use { sock ->
            try {
                sock.soTimeout = 15000
                val input = BufferedInputStream(sock.getInputStream())
                val out = sock.getOutputStream()
                val res = if (!allowed(sock.inetAddress)) {
                    Res.text(tr("Access only from Tailscale", "Acceso solo desde Tailscale"), 403)
                } else {
                    val first = readLine(input) ?: return
                    val parts = first.split(' ')
                    if (parts.size < 2) return
                    val headers = HashMap<String, String>()
                    while (true) {
                        val l = readLine(input) ?: break
                        if (l.isEmpty()) break
                        val c = l.indexOf(':')
                        if (c > 0) headers[l.substring(0, c).trim().lowercase()] = l.substring(c + 1).trim()
                        if (headers.size > 100) break
                    }
                    val len = headers["content-length"]?.toIntOrNull()?.coerceIn(0, 1_000_000) ?: 0
                    val body = ByteArray(len)
                    var read = 0
                    while (read < len) {
                        val n = input.read(body, read, len - read)
                        if (n < 0) break
                        read += n
                    }
                    val target = parts[1]
                    val path = target.substringBefore('?')
                    val query = target.substringAfter('?', "").split('&').filter { it.contains('=') }
                        .associate { decode(it.substringBefore('=')) to decode(it.substringAfter('=')) }
                    route(ctx, Req(parts[0].uppercase(), path, query, headers, String(body, 0, read, Charsets.UTF_8)))
                }
                val head = "HTTP/1.1 ${res.code} ${if (res.code < 400) "OK" else "Error"}\r\n" +
                    "Content-Type: ${res.type}\r\nContent-Length: ${res.body.size}\r\n" +
                    "Cache-Control: ${if (res.type == "font/ttf") "max-age=604800" else "no-store"}\r\nX-Content-Type-Options: nosniff\r\nConnection: close\r\n\r\n"
                out.write(head.toByteArray())
                out.write(res.body)
                out.flush()
            } catch (e: Exception) {
                Log.w(TAG, "handle", e)
            }
        }
    }

    private fun route(ctx: Context, r: Req): Res {
        if (r.method == "GET" && (r.path == "/" || r.path == "/index.html")) {
            val html = ctx.assets.open("web/index.html").use { it.readBytes() }
            return Res(200, "text/html; charset=utf-8", html)
        }
        if (r.method == "GET" && r.path == "/remote.apk") {
            return Res(200, "application/vnd.android.package-archive", ctx.assets.open("web/remote.apk").use { it.readBytes() })
        }
        if (r.method == "GET" && (r.path == "/manifest.json" || r.path == "/icon.svg")) {
            val f = r.path.removePrefix("/")
            return Res(200, if (f.endsWith(".svg")) "image/svg+xml" else "application/manifest+json",
                ctx.assets.open("web/$f").use { it.readBytes() })
        }
        if (r.method == "GET" && r.path.startsWith("/f/")) {
            // the tablet's own Inter, so the panel looks like the clock
            val id = when (r.path.removePrefix("/f/")) {
                "inter-400.ttf" -> R.font.inter_regular; "inter-500.ttf" -> R.font.inter_medium
                "inter-600.ttf" -> R.font.inter_semibold; "inter-700.ttf" -> R.font.inter_bold
                "display-200.ttf" -> R.font.interdisplay_thin; "display-300.ttf" -> R.font.interdisplay_light
                else -> 0
            }
            if (id != 0) return Res(200, "font/ttf", ctx.resources.openRawResource(id).use { it.readBytes() })
        }
        if (!r.path.startsWith("/api/") && r.path != "/mcp") return Res.text(tr("Not found", "No encontrado"), 404)
        val token = Store.s.settings.token
        val bearer = r.headers["authorization"]?.removePrefix("Bearer ")?.trim()
        val authed = token.isBlank() || r.headers["x-token"] == token || r.query["token"] == token || bearer == token
        // the remote app's list of clocks: who this is, and (with the token) a short status
        if (r.path == "/api/info" && r.method == "GET") return Res.json(Api.info(ctx, authed))
        if (!authed) {
            return Res.json(JSONObject().put("error", "token"), 401)
        }
        if (r.path == "/mcp") {
            if (r.method != "POST") return Res.text(tr("Use POST (MCP streamable HTTP)", "Usa POST (MCP streamable HTTP)"), 405)
            val out = try { Mcp.handle(ctx, r.body) } catch (e: Exception) {
                JSONObject().put("jsonrpc", "2.0").put("id", JSONObject.NULL)
                    .put("error", JSONObject().put("code", -32700).put("message", tr("Invalid JSON", "JSON inválido"))).toString()
            }
            return if (out == null) Res(202, "application/json", ByteArray(0)) else Res(200, "application/json", out.toByteArray())
        }
        return try {
            val body = if (r.body.isBlank()) JSONObject() else JSONObject(r.body)
            Api.handle(ctx, r.method, r.path.removePrefix("/api/"), r.query, body)
        } catch (e: Exception) {
            Res.json(JSONObject().put("error", e.message ?: "error"), 400)
        }
    }
}
