package dev.xito.player.features

import android.content.Context
import android.net.Uri
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import dev.xito.player.BuildConfig
import dev.xito.player.data.I18n
import dev.xito.player.data.MediaEntry
import dev.xito.player.data.Prefs
import dev.xito.player.playback.Player
import dev.xito.player.transfer.MiniHttp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

/**
 * Enviar del móvil a ZeroPlayer TV (Android TV, Google TV, Fire TV) por la wifi de casa.
 *
 * A diferencia de un Chromecast, la tele reproduce el archivo original con su propio motor de VLC (no se convierte
 * nada en el móvil): los enlaces de internet (YouTube, canales…) los abre la tele directamente y los archivos del
 * móvil se le sirven desde aquí, solo a esa tele y con una dirección imposible de adivinar.
 *
 * Protocolo (HTTP + JSON, puerto [PORT], anunciado como [SERVICE] en la red):
 *  GET /zp/info · POST /zp/play · POST /zp/cmd · GET /zp/status — ver TvReceiver en la app de TV.
 */
object TvLink {
    const val SERVICE = "_zeroplayer._tcp."
    const val PORT = 47811

    data class Device(val name: String, val host: String, val port: Int, val manual: Boolean = false) {
        val key: String get() = "$host:$port"
    }

    val devices = MutableStateFlow<List<Device>>(emptyList())
    val current = MutableStateFlow<Device?>(null)
    /** Esperando a que alguien acepte en la tele. */
    val waitingAccept = MutableStateFlow(false)

    private lateinit var app: Context
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun init(context: Context) { app = context.applicationContext }

    /** Identificador de este móvil para la tele (la tele recuerda los que ha aceptado). */
    val myId: String
        get() = Prefs.getString("castId")?.takeIf { it.length == 32 } ?: java.security.SecureRandom().let { r ->
            ByteArray(16).also(r::nextBytes).joinToString("") { "%02x".format(it) }
        }.also { Prefs.putString("castId", it) }

    val myName: String get() = "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}".trim()

    // ------------------------------------------------------------------ Búsqueda en la red

    private var nsd: NsdManager? = null
    private var listener: NsdManager.DiscoveryListener? = null
    private var users = 0
    private val resolveLock = Mutex()

    fun startDiscovery(context: Context) {
        if (!::app.isInitialized) init(context)
        users++
        if (listener != null) return
        // La lista empieza de nuevo cada vez (las teles apagadas no siguen saliendo); las que están encendidas vuelven
        // en un momento por tres caminos: el anuncio de la wifi, las ya usadas antes y, si no, mirando la red de casa.
        devices.value = devices.value.filter { it == current.value }
        manualHosts().forEach { h -> scope.launch { probe(h.substringBefore(':'), h.substringAfter(':', "$PORT").toIntOrNull() ?: PORT, manual = true)?.let(::addDevice) } }
        knownHosts().forEach { h -> scope.launch { probe(h.substringBefore(':'), h.substringAfter(':', "$PORT").toIntOrNull() ?: PORT, manual = false)?.let(::addDevice) } }
        scanJob?.cancel()
        scanJob = scope.launch {
            delay(2500)
            if (listener != null && devices.value.none { !it.manual }) scanSubnet()
        }
        val m = context.applicationContext.getSystemService(Context.NSD_SERVICE) as? NsdManager ?: return
        val l = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) {}
            override fun onDiscoveryStopped(serviceType: String) {}
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) { listener = null }
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
            override fun onServiceFound(info: NsdServiceInfo) { scope.launch { resolve(m, info) } }
            override fun onServiceLost(info: NsdServiceInfo) {
                devices.value = devices.value.filter { it.manual || it.name != info.serviceName || it == current.value }
            }
        }
        listener = l
        runCatching { m.discoverServices(SERVICE, NsdManager.PROTOCOL_DNS_SD, l) }.onFailure { listener = null }
        nsd = m
    }

    fun stopDiscovery() {
        users = (users - 1).coerceAtLeast(0)
        if (users > 0) return
        scanJob?.cancel()
        listener?.let { l -> runCatching { nsd?.stopServiceDiscovery(l) } }
        listener = null
    }

    @Suppress("DEPRECATION")
    private suspend fun resolve(m: NsdManager, info: NsdServiceInfo) = resolveLock.withLock {
        // Android solo resuelve un servicio cada vez: se hacen en fila.
        val done = kotlinx.coroutines.CompletableDeferred<NsdServiceInfo?>()
        runCatching {
            m.resolveService(info, object : NsdManager.ResolveListener {
                override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) { done.complete(null) }
                override fun onServiceResolved(serviceInfo: NsdServiceInfo) { done.complete(serviceInfo) }
            })
        }.onFailure { done.complete(null) }
        val r = kotlinx.coroutines.withTimeoutOrNull(8000) { done.await() } ?: return@withLock
        // Solo IPv4 (más sencillo para los enlaces de los archivos). En Android 14 o más la tele puede llegar con
        // varias direcciones y la primera ser IPv6: antes se descartaba y la tele no salía en la lista.
        val addrs = if (android.os.Build.VERSION.SDK_INT >= 34) runCatching { r.hostAddresses }.getOrNull().orEmpty() else listOfNotNull(r.host)
        val host = (addrs.firstOrNull { it is java.net.Inet4Address } ?: r.host?.takeIf { it is java.net.Inet4Address })?.hostAddress
            ?: return@withLock
        addDevice(Device(r.serviceName, host, r.port))
    }

    private fun addDevice(d: Device) {
        val list = devices.value.filter { it.key != d.key && !(it.name == d.name && !it.manual && !d.manual) }
        devices.value = (list + d).sortedBy { it.name.lowercase() }
        if (!d.manual) Prefs.putString("tvKnown", (knownHosts().filter { it != d.key } + d.key).takeLast(5).joinToString("\n"))
    }

    /** Teles encontradas antes (se prueban directamente: en algunas wifis el anuncio no llega). */
    private fun knownHosts(): List<String> = Prefs.getString("tvKnown")?.split('\n')?.filter { it.isNotBlank() }.orEmpty()

    private var scanJob: kotlinx.coroutines.Job? = null

    /** Si la wifi no deja pasar el anuncio de la tele, se busca ZeroPlayer TV en las direcciones de la red de casa. */
    private suspend fun scanSubnet() = coroutineScope {
        val ip = localIpv4() ?: return@coroutineScope
        val base = ip.substringBeforeLast('.')
        val gate = kotlinx.coroutines.sync.Semaphore(48)
        (1..254).map { "$base.$it" }.filter { it != ip }.forEach { h ->
            launch(Dispatchers.IO) {
                gate.acquire()
                try {
                    val open = runCatching { java.net.Socket().use { s -> s.connect(java.net.InetSocketAddress(h, PORT), 400); true } }.getOrDefault(false)
                    if (open) probe(h, PORT, manual = false)?.let(::addDevice)
                } finally { gate.release() }
            }
        }
    }

    private fun localIpv4(): String? = runCatching {
        java.net.NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback && !it.isVirtual }
            .sortedBy { if (it.name.startsWith("wlan") || it.name.startsWith("eth")) 0 else 1 }
            .flatMap { it.inetAddresses.toList() }
            .firstOrNull { it is java.net.Inet4Address && it.isSiteLocalAddress }?.hostAddress
    }.getOrNull()

    private fun manualHosts(): List<String> = Prefs.getString("tvManual")?.split('\n')?.filter { it.isNotBlank() }.orEmpty()

    /** «Añadir por dirección»: la tele enseña su dirección en su pantalla de inicio. */
    suspend fun addManual(text: String): Device? {
        val t = text.trim().removePrefix("http://").trimEnd('/')
        val host = t.substringBefore(':')
        val port = t.substringAfter(':', "$PORT").toIntOrNull() ?: PORT
        if (!Regex("""\d{1,3}(\.\d{1,3}){3}""").matches(host)) return null
        val d = probe(host, port, manual = true) ?: return null
        Prefs.putString("tvManual", (manualHosts().filter { it != d.key } + d.key).takeLast(5).joinToString("\n"))
        addDevice(d)
        return d
    }

    private suspend fun probe(host: String, port: Int, manual: Boolean): Device? = withContext(Dispatchers.IO) {
        val j = request(host, port, "GET", "/zp/info", null, timeout = 2500)?.second ?: return@withContext null
        if (j.optString("app") != "ZeroPlayer TV") return@withContext null
        Device(j.optString("name").ifBlank { host }, host, port, manual)
    }

    // ------------------------------------------------------------------ Órdenes

    private fun request(host: String, port: Int, method: String, path: String, body: JSONObject?, timeout: Int = 4000): Pair<Int, JSONObject>? = runCatching {
        val c = URL("http://$host:$port$path").openConnection() as HttpURLConnection
        c.connectTimeout = 3000.coerceAtMost(timeout); c.readTimeout = timeout
        c.requestMethod = method
        c.setRequestProperty("X-ZP-Id", myId)
        c.setRequestProperty("X-ZP-Name", java.net.URLEncoder.encode(myName, "UTF-8"))
        c.setRequestProperty("X-ZP-Version", BuildConfig.VERSION_NAME)
        if (body != null) {
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            c.outputStream.use { it.write(body.toString().toByteArray()) }
        }
        val code = c.responseCode
        val text = (if (code < 400) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
        c.disconnect()
        code to (runCatching { JSONObject(text) }.getOrNull() ?: JSONObject())
    }.getOrNull()

    private var sid = ""
    private var poll: Job? = null

    /** Manda a la tele lo que suena. Devuelve null si ha ido bien o el motivo del fallo. */
    suspend fun load(d: Device, entry: MediaEntry, startAt: Long, asAudio: Boolean, poll: Boolean = true): String? = withContext(Dispatchers.IO) {
        val item = JSONObject()
            .put("title", entry.title).put("artist", entry.artist).put("video", entry.isVideo).put("live", entry.live)
            .put("duration", entry.duration)
        entry.thumb?.let { item.put("thumb", it) }
        entry.remoteId?.let { item.put("remoteId", it) }
        entry.epg?.let { item.put("epg", it) }
        if (entry.isNetwork) {
            item.put("uri", entry.uri.toString())
            if (entry.alts.isNotEmpty()) item.put("alts", JSONArray(entry.alts))
            val h = dev.xito.player.data.LiveTv.headersFor(entry.uri.toString())
            if (h.isNotEmpty()) item.put("headers", JSONObject(h))
        } else {
            // Archivo del móvil: se le sirve a la tele desde aquí (y sus subtítulos, si los hay al lado).
            val url = Files.publish(app, entry, d.host) ?: return@withContext I18n.L("No se pudo abrir")
            item.put("uri", url)
            val subs = Files.subtitlesFor(entry, d.host)
            if (subs.isNotEmpty()) item.put("subs", JSONArray(subs))
        }
        sid = java.util.UUID.randomUUID().toString().take(8)
        val body = JSONObject().put("sid", sid).put("item", item).put("startAt", startAt).put("asAudio", asAudio)
        waitingAccept.value = false
        // Si la tele tiene que preguntar si te acepta, la respuesta tarda: se espera hasta 40 s.
        val slow = scope.launch { delay(2500); waitingAccept.value = true }
        val r = request(d.host, d.port, "POST", "/zp/play", body, timeout = 40_000)
        slow.cancel(); waitingAccept.value = false
        when {
            r == null -> I18n.L("No se encuentra la tele. ¿Está encendida y en la misma wifi?")
            r.first == 200 -> {
                // Ha llegado, pero la tele tenía ZeroPlayer TV cerrada y Android no la ha dejado abrirse sola.
                if (r.second.optBoolean("hidden") && (entry.isVideo && !asAudio)) Player.notices.tryEmit(I18n.L("Suena en la tele, pero ZeroPlayer TV está cerrada: ábrela para ver la imagen"))
                if (poll) startPolling(d)
                null
            }
            r.second.optString("error") == "open" -> I18n.L("Abre ZeroPlayer TV en la tele para aceptar este móvil")
            r.first == 403 -> I18n.L("La tele no ha aceptado este móvil")
            else -> I18n.L("La tele no ha podido abrirlo")
        }
    }

    /** Para lo que suena en [d] (al dejar de duplicar la pantalla). */
    suspend fun stopOn(d: Device) = withContext(Dispatchers.IO) {
        request(d.host, d.port, "POST", "/zp/cmd", JSONObject().put("cmd", "stop").put("sid", sid))
    }

    fun cmd(name: String, value: Long? = null) {
        val d = current.value ?: return
        scope.launch {
            val b = JSONObject().put("cmd", name).put("sid", sid)
            if (value != null) b.put("value", value)
            request(d.host, d.port, "POST", "/zp/cmd", b)
        }
    }

    private var lastVolume = -1

    /** Botones de volumen del móvil → volumen de la tele. */
    fun volumeStep(up: Boolean) {
        cmd("volume", if (up) 1 else -1)
        if (lastVolume >= 0) Player.notices.tryEmit(I18n.L("Volumen de la tele: {0} %", (lastVolume + if (up) 7 else -7).coerceIn(0, 100)))
    }

    private fun startPolling(d: Device) {
        poll?.cancel()
        var misses = 0
        var foreign = 0
        poll = scope.launch {
            while (isActive && current.value == d) {
                val r = request(d.host, d.port, "GET", "/zp/status", null, timeout = 3000)
                if (r == null || r.first != 200) {
                    // Sin respuesta durante ~15 s: la tele se ha apagado o ha salido de la wifi.
                    if (++misses >= 12) {
                        withContext(Dispatchers.Main) {
                            Player.notices.tryEmit(I18n.L("Se ha perdido la conexión con {0}", d.name))
                            Player.setTv(null, stopTv = false, resumeHere = false)
                        }
                        return@launch
                    }
                } else {
                    misses = 0
                    val s = r.second
                    lastVolume = s.optInt("volume", -1)
                    // Alguien ha puesto otra cosa con el mando de la tele: el móvil deja de mandar.
                    if (s.optString("sid") != sid) {
                        if (++foreign >= 4) {
                            withContext(Dispatchers.Main) {
                                Player.notices.tryEmit(I18n.L("{0} está reproduciendo otra cosa", d.name))
                                Player.setTv(null, stopTv = false, resumeHere = false)
                            }
                            return@launch
                        }
                    } else foreign = 0
                    if (s.optString("sid") == sid) withContext(Dispatchers.Main) {
                        // «Siguiente» o «anterior» pulsado en el mando de la tele: la cola está aquí.
                        when (s.optString("req")) { "next" -> { Player.next(); return@withContext }; "prev" -> { Player.previous(); return@withContext } }
                        Player.remoteStatus(
                            playing = s.optBoolean("playing"), buffering = s.optBoolean("buffering"),
                            position = s.optLong("position"), duration = s.optLong("duration"),
                            ended = s.optBoolean("ended"), error = s.optBoolean("error"), errorText = s.optString("errorText").ifBlank { null },
                        )
                    }
                }
                delay(if (Player.state.value.playing) 1000 else 1500)
            }
        }
    }

    fun disconnect(stopTv: Boolean) {
        val d = current.value
        poll?.cancel(); poll = null
        if (d != null && stopTv) scope.launch { request(d.host, d.port, "POST", "/zp/cmd", JSONObject().put("cmd", "stop").put("sid", sid)) }
        current.value = null
        Files.clear()
    }

    // ------------------------------------------------------------------ Archivos del móvil para la tele

    /** Sirve los archivos que se están enviando, solo a la tele elegida y con una dirección secreta por archivo. */
    private object Files {
        private class Source(val file: File?, val uri: Uri?, val name: String, val size: Long, val allowed: String, val fallbackExt: String = ".mkv")

        private val map = ConcurrentHashMap<String, Source>()
        private val http = MiniHttp("zp-cast", ::serve)

        private fun token() = java.security.SecureRandom().let { r -> ByteArray(16).also(r::nextBytes).joinToString("") { "%02x".format(it) } }

        /** Dirección de este móvil vista desde la tele (la de la wifi por la que se llega a ella). */
        private fun myIp(tv: String): String? = runCatching {
            java.net.DatagramSocket().use { s -> s.connect(InetAddress.getByName(tv), 9); s.localAddress.hostAddress }
        }.getOrNull()?.takeIf { it != "0.0.0.0" && !it.contains(':') }

        private fun urlFor(src: Source, tv: String): String? {
            val ip = myIp(tv) ?: return null
            val port = http.start()
            val t = token()
            // Pocos archivos a la vez (el actual, el siguiente y sus subtítulos).
            if (map.size > 12) map.keys.take(map.size - 12).forEach { map.remove(it) }
            map[t] = src
            var safe = src.name.replace(Regex("[^A-Za-z0-9._-]"), "_").takeLast(80).ifBlank { "media" }
            val ext = safe.substringAfterLast('.', "").lowercase()
            if (ext !in MediaEntry.VIDEO_EXTENSIONS && ext !in MediaEntry.AUDIO_EXTENSIONS && ext !in setOf("srt", "ass", "ssa", "vtt", "sub")) safe += src.fallbackExt
            return "http://$ip:$port/f/$t/$safe"
        }

        fun publish(context: Context, e: MediaEntry, tv: String): String? {
            val f = e.path?.let { File(it) }?.takeIf { it.canRead() }
            val name = f?.name ?: dev.xito.player.data.MediaRepo.displayName(context, e.uri).ifBlank { e.title }
            val size = f?.length() ?: e.size.takeIf { it > 0 } ?: runCatching {
                context.contentResolver.openAssetFileDescriptor(e.uri, "r")?.use { it.length }
            }.getOrNull() ?: -1
            if (f == null && e.uri.scheme != "content") return null
            return urlFor(Source(f, if (f == null) e.uri else null, name, size, tv, if (e.isVideo) ".mkv" else ".mka"), tv)
        }

        fun subtitlesFor(e: MediaEntry, tv: String): List<String> {
            val f = e.path?.let { File(it) } ?: return emptyList()
            val base = f.nameWithoutExtension
            val dir = f.parentFile ?: return emptyList()
            val subs = runCatching {
                dir.listFiles { x -> x.isFile && x.name.startsWith(base) && x.extension.lowercase() in setOf("srt", "ass", "ssa", "vtt", "sub") }
            }.getOrNull().orEmpty().take(4)
            return subs.mapNotNull { s -> urlFor(Source(s, null, s.name, s.length(), tv), tv) }
        }

        fun clear() { map.clear(); http.stop() }

        private fun serve(req: MiniHttp.Req): MiniHttp.Resp {
            if (req.method != "GET" && req.method != "HEAD") return MiniHttp.Resp.text("no", 400)
            val parts = req.path.split('/').filter { it.isNotEmpty() }
            if (parts.size < 2 || parts[0] != "f") return MiniHttp.Resp.text("no", 404)
            val src = map[parts[1]] ?: return MiniHttp.Resp.text("no", 404)
            // Solo la tele a la que se está enviando.
            if (req.remote.hostAddress != src.allowed) return MiniHttp.Resp.text("no", 403)
            val type = java.net.URLConnection.guessContentTypeFromName(src.name) ?: when (src.name.substringAfterLast('.').lowercase()) {
                "mkv" -> "video/x-matroska"; "srt" -> "application/x-subrip"; "ass", "ssa" -> "text/x-ssa"; "vtt" -> "text/vtt"
                "flac" -> "audio/flac"; "opus", "ogg" -> "audio/ogg"; else -> "application/octet-stream"
            }
            val total = src.size
            var start = 0L
            var end = if (total > 0) total - 1 else -1
            val range = req.header("range")
            var partial = false
            if (range != null && total > 0) {
                val m = Regex("""bytes=(\d*)-(\d*)""").find(range)
                if (m != null) {
                    val a = m.groupValues[1]; val b = m.groupValues[2]
                    if (a.isEmpty() && b.isNotEmpty()) { start = (total - b.toLong()).coerceAtLeast(0) }
                    else { start = a.toLongOrNull() ?: 0; if (b.isNotEmpty()) end = b.toLong().coerceAtMost(total - 1) }
                    if (start >= total || start > end) return MiniHttp.Resp(416, "text/plain", ByteArray(0), mapOf("Content-Range" to "bytes */$total"))
                    partial = true
                }
            }
            val len = if (total > 0) end - start + 1 else -1
            val headers = HashMap<String, String>()
            headers["Accept-Ranges"] = "bytes"
            if (partial) headers["Content-Range"] = "bytes $start-$end/$total"
            if (len < 0) return MiniHttp.Resp(500, "text/plain", ByteArray(0))
            val from = start
            return MiniHttp.Resp(if (partial) 206 else 200, type, null, headers, len) { out ->
                val buf = ByteArray(128 * 1024)
                var left = len
                val input: java.io.InputStream = when {
                    src.file != null -> RandomAccessFile(src.file, "r").let { raf -> raf.seek(from); java.nio.channels.Channels.newInputStream(raf.channel) }
                    else -> {
                        val pfd = app.contentResolver.openFileDescriptor(src.uri!!, "r") ?: return@Resp
                        android.os.ParcelFileDescriptor.AutoCloseInputStream(pfd).also { it.channel.position(from) }
                    }
                }
                input.use { i ->
                    while (left > 0) {
                        val n = i.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
                        if (n < 0) break
                        out.write(buf, 0, n)
                        left -= n
                    }
                }
            }
        }
    }
}
