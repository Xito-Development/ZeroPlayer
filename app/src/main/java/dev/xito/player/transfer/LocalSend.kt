package dev.xito.player.transfer

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.net.URLDecoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager

/**
 * Enviar y recibir archivos por la wifi, como LocalSend (y compatible con la app LocalSend: mismo protocolo v2).
 * Este archivo es igual en Android y en Windows; lo propio de cada uno va en [Host].
 */
class LocalSend(private val host: Host) {

    /** Lo que cambia según la plataforma. */
    interface Host {
        val alias: String
        val model: String
        val type: String                 // "mobile" o "desktop"
        val fingerprint: String
        /** Pregunta a la persona si acepta lo que llega (true = sí). */
        suspend fun accept(from: String, files: List<InFile>): Boolean
        /** Dónde se guarda un archivo que llega. */
        fun sink(file: InFile): Sink
        /** Se han recibido archivos (para que la biblioteca los vea). */
        fun received(paths: List<String>) {}
        fun beforeMulticast() {}
        fun afterMulticast() {}
    }

    interface Sink { val out: OutputStream; fun finish(ok: Boolean): String? }

    data class Device(
        val alias: String, val model: String?, val type: String, val fingerprint: String,
        val ip: String, val port: Int, val https: Boolean, val zero: Boolean, val seen: Long = System.currentTimeMillis(),
    )

    data class InFile(val id: String, val name: String, val size: Long, val mime: String)
    class OutFile(val id: String, val name: String, val size: Long, val mime: String, val open: () -> InputStream)

    /** Cómo va un envío o una recepción. */
    data class Progress(
        val peer: String, val incoming: Boolean, val fileName: String, val done: Long, val total: Long,
        val files: Int, val finished: Int, val state: State = State.RUNNING, val message: String? = null, val saved: List<String> = emptyList(),
    ) { enum class State { WAITING, RUNNING, DONE, FAILED, CANCELLED } }

    val devices = MutableStateFlow<List<Device>>(emptyList())
    val progress = MutableStateFlow<Progress?>(null)
    val running = MutableStateFlow(false)
    @Volatile var port = PORT
        private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    // Como mucho 16 conexiones a la vez (antes sin tope: muchas conexiones lentas podían agotar la memoria).
    private val pool = java.util.concurrent.ThreadPoolExecutor(2, 16, 30, java.util.concurrent.TimeUnit.SECONDS, java.util.concurrent.SynchronousQueue())
    private var server: ServerSocket? = null
    private var multicast: MulticastSocket? = null
    private val known = ConcurrentHashMap<String, Device>()

    // Recepción en curso (solo una a la vez, como en LocalSend).
    private class Session(val id: String, val from: String, val files: Map<String, InFile>, val tokens: Map<String, String>) {
        val received = ConcurrentHashMap<String, String>()
        var total = files.values.sumOf { it.size }
        @Volatile var done = 0L
    }
    @Volatile private var session: Session? = null
    // Hay una petición esperando a que aceptes (las demás se rechazan mientras tanto: así no se amontonan avisos).
    private val asking = java.util.concurrent.atomic.AtomicBoolean(false)
    @Volatile private var cancelSend = false

    // ---------------------------------------------------------------- Arranque

    fun start() {
        if (running.value) return
        running.value = true
        // Servidor HTTP (si el 53317 está cogido, por ejemplo por LocalSend en el mismo equipo, el siguiente libre).
        server = (PORT..PORT + 10).firstNotNullOfOrNull { p -> runCatching { ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(p)) } }.getOrNull() }
        port = server?.localPort ?: PORT
        pool.execute { acceptLoop() }
        scope.launch { multicastLoop() }
        scope.launch { while (isActive && running.value) { announce(); delay(5_000); prune() } }
    }

    fun stop() {
        running.value = false
        runCatching { server?.close() }; server = null
        runCatching { multicast?.close() }; multicast = null
        host.afterMulticast()
    }

    private fun prune() {
        val now = System.currentTimeMillis()
        known.entries.removeIf { now - it.value.seen > 30_000 }
        publish()
    }

    private fun publish() { devices.value = known.values.sortedBy { it.alias.lowercase() } }

    private fun info(announce: Boolean? = null) = JSONObject()
        .put("alias", host.alias).put("version", "2.1").put("deviceModel", host.model).put("deviceType", host.type)
        .put("fingerprint", host.fingerprint).put("port", port).put("protocol", "http").put("download", false)
        .put("zeroplayer", true)
        .apply { if (announce != null) { put("announce", announce); put("announcement", announce) } }

    private fun deviceFrom(o: JSONObject, ip: String) = Device(
        o.optString("alias", ip), o.optString("deviceModel").takeIf { it.isNotBlank() && it != "null" }, o.optString("deviceType", "desktop"),
        o.optString("fingerprint", ip), ip, o.optInt("port", PORT), o.optString("protocol", "https") == "https", o.optBoolean("zeroplayer"),
    )

    private fun remember(d: Device) {
        if (d.fingerprint == host.fingerprint) return
        if (known.size >= 64 && !known.containsKey(d.fingerprint)) return // tope: nadie puede llenar la lista
        known[d.fingerprint] = d
        publish()
    }

    // ---------------------------------------------------------------- Descubrir (multidifusión)

    /** Avisa a la red de que estamos aquí (los demás responden y aparecen en la lista). */
    fun announce() {
        scope.launch {
            runCatching {
                val data = info(true).toString().toByteArray(Charsets.UTF_8)
                MulticastSocket().use { s ->
                    s.timeToLive = 4
                    val group = InetAddress.getByName(GROUP)
                    // Por cada interfaz de red con IPv4 (wifi, cable…).
                    val ifaces = runCatching { NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback && it.supportsMulticast() && it.inetAddresses.toList().any { a -> a is Inet4Address } } }.getOrDefault(emptyList())
                    if (ifaces.isEmpty()) s.send(DatagramPacket(data, data.size, group, PORT))
                    else ifaces.forEach { nif -> runCatching { s.networkInterface = nif; s.send(DatagramPacket(data, data.size, group, PORT)) } }
                }
            }
        }
    }

    private suspend fun multicastLoop() = withContext(Dispatchers.IO) {
        host.beforeMulticast()
        runCatching {
            val s = MulticastSocket(null).apply { reuseAddress = true; bind(InetSocketAddress(PORT)) }
            multicast = s
            val group = InetAddress.getByName(GROUP)
            val ifaces = runCatching { NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback && it.supportsMulticast() } }.getOrDefault(emptyList())
            if (ifaces.isEmpty()) @Suppress("DEPRECATION") s.joinGroup(group)
            else ifaces.forEach { runCatching { s.joinGroup(InetSocketAddress(group, PORT), it) } }
            val buf = ByteArray(8192)
            while (running.value) {
                val p = DatagramPacket(buf, buf.size)
                s.receive(p)
                val o = runCatching { JSONObject(String(p.data, 0, p.length, Charsets.UTF_8)) }.getOrNull() ?: continue
                val ip = p.address.hostAddress ?: continue
                val d = deviceFrom(o, ip)
                if (d.fingerprint == host.fingerprint) continue
                remember(d)
                // Nos ha anunciado: le respondemos registrándonos en su servidor (o por multidifusión si falla).
                if (o.optBoolean("announce") || o.optBoolean("announcement")) scope.launch {
                    val ok = runCatching { request(d, "POST", "/api/localsend/v2/register", info().toString().toByteArray(Charsets.UTF_8)).first in 200..299 }.getOrDefault(false)
                    if (!ok) runCatching {
                        val data = info(false).toString().toByteArray(Charsets.UTF_8)
                        MulticastSocket().use { m -> m.send(DatagramPacket(data, data.size, group, PORT)) }
                    }
                }
            }
        }
        host.afterMulticast()
    }

    /** Añadir un dispositivo escribiendo su IP (si la red no deja descubrirlos solos). */
    suspend fun addByIp(ip: String, port: Int = PORT): Device? = withContext(Dispatchers.IO) {
        for (https in listOf(false, true)) {
            val probe = Device(ip, null, "desktop", "", ip, port, https, false)
            val r = runCatching { request(probe, "POST", "/api/localsend/v2/register", info().toString().toByteArray(Charsets.UTF_8), verify = false) }.getOrNull() ?: continue
            if (r.first in 200..299) {
                val d = deviceFrom(JSONObject(r.second.decodeToString()), ip).copy(port = port, https = https)
                remember(d); return@withContext d
            }
        }
        null
    }

    // ---------------------------------------------------------------- Enviar

    fun cancel() {
        cancelSend = true
        session?.let { session = null; progress.value = progress.value?.copy(state = Progress.State.CANCELLED) }
    }

    suspend fun send(d: Device, files: List<OutFile>): Boolean = withContext(Dispatchers.IO) {
        cancelSend = false
        val total = files.sumOf { it.size }
        progress.value = Progress(d.alias, false, files.firstOrNull()?.name.orEmpty(), 0, total, files.size, 0, Progress.State.WAITING)
        try {
            val body = JSONObject().put("info", info()).put("files", JSONObject().also { m ->
                files.forEach { f -> m.put(f.id, JSONObject().put("id", f.id).put("fileName", f.name).put("size", f.size).put("fileType", f.mime)) }
            })
            val (code, resp) = request(d, "POST", "/api/localsend/v2/prepare-upload", body.toString().toByteArray(Charsets.UTF_8), readTimeout = 180_000)
            when (code) {
                204 -> { progress.value = progress.value?.copy(state = Progress.State.DONE, done = total, finished = files.size); return@withContext true }
                403 -> throw IllegalStateException(T.rejected)
                409 -> throw IllegalStateException(T.busy)
                !in 200..299 -> throw IllegalStateException("HTTP $code")
            }
            val o = JSONObject(resp.decodeToString())
            val sid = o.getString("sessionId")
            val tokens = o.optJSONObject("files") ?: JSONObject()
            var sent = 0L
            var finished = 0
            for (f in files) {
                val token = tokens.optString(f.id).takeIf { it.isNotBlank() } ?: continue
                if (cancelSend) { runCatching { request(d, "POST", "/api/localsend/v2/cancel?sessionId=$sid", ByteArray(0)) }; throw CancelledError() }
                progress.value = progress.value?.copy(state = Progress.State.RUNNING, fileName = f.name)
                val base = sent
                val c = open(d, "/api/localsend/v2/upload?sessionId=${enc(sid)}&fileId=${enc(f.id)}&token=${enc(token)}", 30_000)
                c.requestMethod = "POST"; c.doOutput = true
                c.setRequestProperty("Content-Type", f.mime.ifBlank { "application/octet-stream" })
                c.setFixedLengthStreamingMode(f.size)
                // La huella del otro equipo se comprueba también aquí, no solo al preguntar.
                c.connect(); checkPin(c, d, true)
                c.outputStream.use { out ->
                    f.open().use { inp ->
                        val buf = ByteArray(256 * 1024)
                        var last = 0L
                        while (true) {
                            if (cancelSend) break
                            val n = inp.read(buf); if (n < 0) break
                            out.write(buf, 0, n); sent += n
                            if (sent - last > 512 * 1024) { last = sent; progress.value = progress.value?.copy(done = sent) }
                        }
                    }
                }
                if (cancelSend) { c.disconnect(); runCatching { request(d, "POST", "/api/localsend/v2/cancel?sessionId=$sid", ByteArray(0)) }; throw CancelledError() }
                val rc = c.responseCode
                c.disconnect()
                if (rc !in 200..299) throw IllegalStateException("HTTP $rc")
                sent = base + f.size
                finished++
                progress.value = progress.value?.copy(done = sent, finished = finished)
            }
            progress.value = progress.value?.copy(state = Progress.State.DONE, done = total)
            true
        } catch (e: CancelledError) {
            progress.value = progress.value?.copy(state = Progress.State.CANCELLED); false
        } catch (e: Exception) {
            progress.value = progress.value?.copy(state = Progress.State.FAILED, message = e.message ?: T.failed); false
        }
    }

    private class CancelledError : Exception()

    private fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8")

    /** Conexión al otro dispositivo. Con HTTPS se comprueba que el certificado es el suyo (su huella). */
    private fun open(d: Device, path: String, readTimeout: Int): HttpURLConnection {
        val c = URL("${if (d.https) "https" else "http"}://${d.ip}:${d.port}$path").openConnection() as HttpURLConnection
        c.connectTimeout = 6_000; c.readTimeout = readTimeout
        if (c is HttpsURLConnection) {
            c.sslSocketFactory = trustAll.socketFactory
            c.hostnameVerifier = javax.net.ssl.HostnameVerifier { _, _ -> true }
        }
        return c
    }

    private fun checkPin(c: HttpURLConnection, d: Device, verify: Boolean) {
        if (c !is HttpsURLConnection || !verify || d.fingerprint.isBlank()) return
        val cert = c.serverCertificates.firstOrNull() ?: throw IllegalStateException(T.failed)
        val hash = MessageDigest.getInstance("SHA-256").digest(cert.encoded).joinToString("") { "%02x".format(it) }
        if (!hash.equals(d.fingerprint.replace(":", ""), ignoreCase = true)) throw IllegalStateException(T.untrusted)
    }

    private fun request(d: Device, method: String, path: String, body: ByteArray, readTimeout: Int = 15_000, verify: Boolean = true): Pair<Int, ByteArray> {
        val c = open(d, path, readTimeout)
        c.requestMethod = method
        c.setRequestProperty("Content-Type", "application/json")
        if (method == "POST") { c.doOutput = true; c.setFixedLengthStreamingMode(body.size) }
        c.connect()
        checkPin(c, d, verify)
        if (method == "POST") c.outputStream.use { it.write(body) }
        val code = c.responseCode
        val data = runCatching { (if (code in 200..299) c.inputStream else c.errorStream)?.use { it.readBytes() } }.getOrNull() ?: ByteArray(0)
        c.disconnect()
        return code to data
    }

    // ---------------------------------------------------------------- Servidor (recibir)

    private fun acceptLoop() {
        val s = server ?: return
        while (running.value) {
            val sock = runCatching { s.accept() }.getOrNull() ?: break
            // Solo equipos de la red de casa (nunca desde internet).
            if (!local(sock.inetAddress)) { runCatching { sock.close() }; continue }
            try { pool.execute { runCatching { handle(sock) }; runCatching { sock.close() } } }
            catch (_: java.util.concurrent.RejectedExecutionException) { runCatching { sock.close() } }
        }
    }

    private class Req(val method: String, val path: String, val query: Map<String, String>, val headers: Map<String, String>, val input: InputStream)

    private fun local(a: java.net.InetAddress?): Boolean = a != null && (a.isSiteLocalAddress || a.isLoopbackAddress || a.isLinkLocalAddress ||
        (a is java.net.Inet6Address && (a.address[0].toInt() and 0xFE) == 0xFC) || a.hostAddress?.startsWith("::ffff:") == true && runCatching { java.net.InetAddress.getByName(a.hostAddress!!.removePrefix("::ffff:")) }.getOrNull()?.let { it.isSiteLocalAddress || it.isLoopbackAddress } == true)

    /** Los datos de una petición (JSON): como mucho 64 KB; si es más grande se descarta. */
    private fun readJson(r: Req): JSONObject? {
        val buf = java.io.ByteArrayOutputStream()
        val b = ByteArray(8192)
        while (true) { val n = r.input.read(b); if (n < 0) break; buf.write(b, 0, n); if (buf.size() > 65_536) return null }
        return runCatching { JSONObject(buf.toByteArray().decodeToString()) }.getOrNull()
    }

    private fun readLine(inp: InputStream): String? {
        val sb = StringBuilder()
        while (true) {
            val b = inp.read()
            if (b < 0) return if (sb.isEmpty()) null else sb.toString()
            if (b == '\n'.code) return String(sb.toString().toByteArray(Charsets.ISO_8859_1), Charsets.UTF_8).trimEnd('\r')
            sb.append(b.toChar())
            if (sb.length > 16_384) return null
        }
    }

    private fun handle(sock: Socket) {
        sock.soTimeout = 120_000
        val inp = BufferedInputStream(sock.getInputStream())
        val out = sock.getOutputStream()
        val first = readLine(inp) ?: return
        val parts = first.split(' ')
        if (parts.size < 2) return
        val headers = HashMap<String, String>()
        while (true) { val l = readLine(inp) ?: break; if (l.isEmpty()) break; val i = l.indexOf(':'); if (i > 0) headers[l.substring(0, i).trim().lowercase()] = l.substring(i + 1).trim() }
        val full = parts[1]
        val path = full.substringBefore('?')
        val query = full.substringAfter('?', "").split('&').filter { it.contains('=') }.associate { URLDecoder.decode(it.substringBefore('='), "UTF-8") to URLDecoder.decode(it.substringAfter('='), "UTF-8") }
        val body = bodyStream(inp, headers)
        val req = Req(parts[0].uppercase(), path, query, headers, body)
        val ip = (sock.inetAddress?.hostAddress ?: "").removePrefix("::ffff:")
        val (code, resp) = route(req, ip)
        val bytes = resp?.toString()?.toByteArray(Charsets.UTF_8) ?: ByteArray(0)
        out.write(("HTTP/1.1 $code ${reason(code)}\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n").toByteArray())
        out.write(bytes); out.flush()
    }

    private fun reason(c: Int) = when (c) { 200 -> "OK"; 204 -> "No Content"; 400 -> "Bad Request"; 403 -> "Forbidden"; 404 -> "Not Found"; 409 -> "Conflict"; else -> "Error" }

    /** Cuerpo de la petición: con longitud fija o por trozos. */
    private fun bodyStream(inp: InputStream, h: Map<String, String>): InputStream {
        h["content-length"]?.toLongOrNull()?.let { len -> return Limited(inp, len) }
        if (h["transfer-encoding"]?.contains("chunked", true) == true) return Chunked(inp)
        return Limited(inp, 0)
    }

    private class Limited(val inp: InputStream, var left: Long) : InputStream() {
        override fun read(): Int { if (left <= 0) return -1; val b = inp.read(); if (b >= 0) left--; return b }
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (left <= 0) return -1
            val n = inp.read(b, off, minOf(len.toLong(), left).toInt()); if (n > 0) left -= n; return n
        }
    }

    private inner class Chunked(val inp: InputStream) : InputStream() {
        var left = 0L; var end = false
        private fun next(): Boolean {
            if (end) return false
            if (left == 0L) {
                val line = readLine(inp) ?: return false.also { end = true }
                val l = line.ifEmpty { readLine(inp) ?: "0" }
                left = l.substringBefore(';').trim().toLongOrNull(16) ?: 0
                if (left == 0L) { end = true; return false }
            }
            return true
        }
        override fun read(): Int { if (!next()) return -1; val b = inp.read(); if (b >= 0) { left--; if (left == 0L) readLine(inp) }; return b }
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (!next()) return -1
            val n = inp.read(b, off, minOf(len.toLong(), left).toInt())
            if (n > 0) { left -= n; if (left == 0L) readLine(inp) }
            return n
        }
    }

    private fun route(r: Req, ip: String): Pair<Int, JSONObject?> {
        val p = r.path.removeSuffix("/")
        return when {
            p.endsWith("/info") && (p.startsWith("/api/localsend/v2") || p.startsWith("/api/localsend/v1")) -> 200 to info()
            p == "/api/localsend/v2/register" || p == "/api/localsend/v1/register" -> {
                runCatching { readJson(r)?.let { remember(deviceFrom(it, ip)) } }
                200 to info()
            }
            p == "/api/localsend/v2/prepare-upload" -> prepare(r, ip)
            p == "/api/localsend/v2/upload" -> upload(r)
            p == "/api/localsend/v2/cancel" -> {
                if (session?.id == r.query["sessionId"]) { session = null; progress.value = progress.value?.copy(state = Progress.State.CANCELLED) }
                200 to null
            }
            else -> 404 to null
        }
    }

    private fun prepare(r: Req, ip: String): Pair<Int, JSONObject?> {
        if (session != null) return 409 to JSONObject().put("message", "Blocked by another session")
        val o = readJson(r) ?: return 400 to null
        val inf = o.optJSONObject("info") ?: JSONObject()
        val from = inf.optString("alias", ip)
        runCatching { remember(deviceFrom(inf, ip)) }
        val fs = o.optJSONObject("files") ?: return 400 to null
        val files = fs.keys().asSequence().mapNotNull { k ->
            val f = fs.optJSONObject(k) ?: return@mapNotNull null
            InFile(f.optString("id", k), safeName(f.optString("fileName", k)), f.optLong("size").coerceAtLeast(0), f.optString("fileType"))
        }.toList()
        if (files.isEmpty()) return 204 to null
        if (!asking.compareAndSet(false, true)) return 409 to JSONObject().put("message", "Blocked by another session")
        val ok = try {
            if (session != null) return 409 to JSONObject().put("message", "Blocked by another session")
            progress.value = Progress(from, true, files.first().name, 0, files.sumOf { it.size }, files.size, 0, Progress.State.WAITING)
            runBlocking { withTimeoutOrNull(120_000) { host.accept(from, files) } } == true
        } finally { asking.set(false) }
        if (!ok) { progress.value = null; return 403 to null }
        val tokens = files.associate { it.id to UUID.randomUUID().toString() }
        val s = Session(UUID.randomUUID().toString(), from, files.associateBy { it.id }, tokens)
        session = s
        progress.value = progress.value?.copy(state = Progress.State.RUNNING)
        return 200 to JSONObject().put("sessionId", s.id).put("files", JSONObject().also { m -> tokens.forEach { (k, v) -> m.put(k, v) } })
    }

    private fun upload(r: Req): Pair<Int, JSONObject?> {
        val s = session ?: return 409 to null
        if (r.query["sessionId"] != s.id) return 403 to null
        val fid = r.query["fileId"] ?: return 400 to null
        if (s.tokens[fid] != r.query["token"]) return 403 to null
        val f = s.files[fid] ?: return 400 to null
        progress.value = progress.value?.copy(fileName = f.name, state = Progress.State.RUNNING)
        if (s.received.containsKey(fid)) return 409 to null
        val sink = host.sink(f)
        var ok = false
        var written = 0L
        try {
            sink.out.use { out ->
                val buf = ByteArray(256 * 1024)
                var last = 0L
                while (true) {
                    if (session !== s) break
                    val n = r.input.read(buf); if (n < 0) break
                    // Nunca más de lo que dijo que ocupaba (si no, alguien podría llenar el almacenamiento).
                    written += n
                    // (Un archivo que dice ocupar 0 B no puede traer nada.)
                    if (written > f.size) { written = -1; break }
                    out.write(buf, 0, n)
                    synchronized(s) { s.done += n }
                    if (s.done - last > 512 * 1024) { last = s.done; progress.value = progress.value?.copy(done = s.done) }
                }
            }
            ok = session === s && written >= 0
        } finally {
            val saved = sink.finish(ok)
            if (ok && saved != null) s.received[fid] = saved
        }
        if (!ok) return 403 to null
        val finished = s.received.size
        progress.value = progress.value?.copy(done = s.done, finished = finished)
        if (finished >= s.files.size) {
            session = null
            val paths = s.received.values.toList()
            progress.value = progress.value?.copy(state = Progress.State.DONE, done = s.total, saved = paths)
            runCatching { host.received(paths) }
        }
        return 200 to null
    }

    private fun safeName(n: String): String = n.replace('\\', '/').substringAfterLast('/').replace(Regex("[\\u0000-\\u001f:*?\"<>|]"), "_").take(180).ifBlank { "archivo" }

    private val trustAll: SSLContext by lazy {
        SSLContext.getInstance("TLS").apply {
            init(null, arrayOf(object : X509TrustManager {
                // El certificado de LocalSend es propio (no de una autoridad): se comprueba después con su huella.
                override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
                override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
                override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
            }), SecureRandom())
        }
    }

    /** Textos de error (se cambian desde cada plataforma para traducirlos). */
    object T {
        var rejected = "El otro dispositivo lo ha rechazado"
        var busy = "El otro dispositivo está recibiendo otra cosa"
        var failed = "No se pudo enviar"
        var untrusted = "El dispositivo no es quien dice ser"
    }

    companion object {
        const val PORT = 53317
        const val GROUP = "224.0.0.167"

        fun newFingerprint(): String = UUID.randomUUID().toString().replace("-", "")
    }
}
