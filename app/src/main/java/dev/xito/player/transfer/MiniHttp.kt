package dev.xito.player.transfer

import java.io.BufferedInputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * Servidor HTTP mínimo para la red de casa: el móvil lo usa para dar sus archivos a ZeroPlayer TV y la tele para
 * recibir órdenes del móvil. Solo atiende direcciones de la red local.
 */
class MiniHttp(private val name: String, private val handler: (Req) -> Resp) {
    class Req(
        val method: String, val path: String, val query: Map<String, String>, val headers: Map<String, String>,
        val body: ByteArray, val remote: InetAddress,
    ) {
        fun header(n: String) = headers[n.lowercase()]
        val text: String get() = String(body, Charsets.UTF_8)
    }

    class Resp(
        val status: Int = 200,
        val type: String = "application/json; charset=utf-8",
        val body: ByteArray? = null,
        val headers: Map<String, String> = emptyMap(),
        /** Cuerpo grande (un vídeo): se escribe directamente, con [length] bytes. */
        val length: Long = -1,
        val writer: ((OutputStream) -> Unit)? = null,
    ) {
        companion object {
            /** [length] para una emisión sin fin (la pantalla del móvil): sin tamaño y se cierra al acabar. */
            const val STREAM = -2L
            fun json(s: String, status: Int = 200) = Resp(status, body = s.toByteArray())
            fun text(s: String, status: Int) = Resp(status, "text/plain; charset=utf-8", s.toByteArray())
        }
    }

    private var server: ServerSocket? = null
    private val pool = Executors.newCachedThreadPool { r -> Thread(r, "$name-http").apply { isDaemon = true } }
    private val open = AtomicInteger(0)
    val port: Int get() = server?.localPort ?: -1
    val running: Boolean get() = server?.isClosed == false

    /** Arranca en [preferred] o, si está ocupado, en cualquier puerto libre. Devuelve el puerto. */
    fun start(preferred: Int = 0): Int {
        server?.let { if (!it.isClosed) return it.localPort }
        val s = runCatching { ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(preferred)) } }
            .getOrElse { ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(0)) } }
        server = s
        Thread({
            while (!s.isClosed) {
                val c = runCatching { s.accept() }.getOrNull() ?: break
                if (open.get() > 32) { runCatching { c.close() }; continue }
                pool.execute { serve(c) }
            }
        }, "$name-accept").apply { isDaemon = true }.start()
        return s.localPort
    }

    fun stop() { runCatching { server?.close() }; server = null }

    private fun local(a: InetAddress) = a.isLoopbackAddress || a.isSiteLocalAddress || a.isLinkLocalAddress ||
        (a.address.size == 16 && (a.address[0].toInt() and 0xfe) == 0xfc)

    private fun serve(c: Socket) {
        open.incrementAndGet()
        try {
            c.soTimeout = 20_000
            c.tcpNoDelay = true
            val input = BufferedInputStream(c.getInputStream())
            val out = c.getOutputStream()
            if (!local(c.inetAddress)) { write(out, Resp.text("forbidden", 403), false); return }
            // Varias peticiones por conexión (el reproductor de la tele pide trozos del vídeo seguidos).
            var count = 0
            while (count++ < 200) {
                val req = read(input, c.inetAddress) ?: break
                val resp = runCatching { handler(req) }.getOrElse { Resp.text("error", 500) }
                val keep = req.header("connection")?.equals("close", true) != true
                val stream = resp.length == Resp.STREAM
                write(out, resp, req.method == "HEAD", keep && !stream)
                if (!keep || stream) break
            }
        } catch (_: Throwable) {
        } finally {
            open.decrementAndGet()
            runCatching { c.close() }
        }
    }

    private fun readLine(i: InputStream): String? {
        val sb = StringBuilder()
        while (true) {
            val b = i.read()
            if (b < 0) return if (sb.isEmpty()) null else sb.toString()
            if (b == '\n'.code) return sb.toString().trimEnd('\r')
            if (sb.length > 8192) return null
            sb.append(b.toChar())
        }
    }

    private fun read(i: InputStream, remote: InetAddress): Req? {
        val first = readLine(i)?.takeIf { it.isNotBlank() } ?: return null
        val parts = first.split(' ')
        if (parts.size < 2) return null
        val headers = HashMap<String, String>()
        while (true) {
            val l = readLine(i) ?: return null
            if (l.isEmpty()) break
            val k = l.substringBefore(':', "").trim().lowercase()
            if (k.isNotEmpty() && headers.size < 64) headers[k] = l.substringAfter(':').trim()
        }
        val len = headers["content-length"]?.toIntOrNull() ?: 0
        if (len < 0 || len > 256 * 1024) return null
        val body = ByteArray(len)
        var got = 0
        while (got < len) { val n = i.read(body, got, len - got); if (n < 0) return null; got += n }
        val target = parts[1]
        val path = URLDecoder.decode(target.substringBefore('?'), "UTF-8")
        val query = target.substringAfter('?', "").split('&').filter { it.contains('=') }.associate {
            URLDecoder.decode(it.substringBefore('='), "UTF-8") to URLDecoder.decode(it.substringAfter('='), "UTF-8")
        }
        return Req(parts[0].uppercase(), path, query, headers, body, remote)
    }

    private fun write(out: OutputStream, r: Resp, head: Boolean, keep: Boolean = false) {
        val len = r.body?.size?.toLong() ?: r.length.coerceAtLeast(0)
        val sb = StringBuilder()
        sb.append("HTTP/1.1 ${r.status} ${reason(r.status)}\r\n")
        sb.append("Content-Type: ${r.type}\r\n")
        if (r.body != null || r.length != Resp.STREAM) sb.append("Content-Length: $len\r\n")
        sb.append("Cache-Control: no-store\r\n")
        sb.append("Connection: ${if (keep) "keep-alive" else "close"}\r\n")
        r.headers.forEach { (k, v) -> sb.append("$k: $v\r\n") }
        sb.append("\r\n")
        out.write(sb.toString().toByteArray())
        if (!head) {
            if (r.body != null) out.write(r.body) else r.writer?.invoke(out)
        }
        out.flush()
    }

    private fun reason(s: Int) = when (s) {
        200 -> "OK"; 204 -> "No Content"; 206 -> "Partial Content"; 400 -> "Bad Request"; 401 -> "Unauthorized"
        403 -> "Forbidden"; 404 -> "Not Found"; 409 -> "Conflict"; 416 -> "Range Not Satisfiable"; else -> "Error"
    }
}
