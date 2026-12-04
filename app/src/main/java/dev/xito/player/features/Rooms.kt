package dev.xito.player.features

import android.net.Uri
import android.os.Build
import dev.xito.player.BuildConfig
import dev.xito.player.data.MediaEntry
import dev.xito.player.data.Prefs
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import java.util.concurrent.TimeUnit

/**
 * Salas por internet (2.26) para el Jam y para pasar la música entre tus dispositivos. Una conexión WebSocket con
 * zeroplayer.pages.dev que se vuelve a abrir sola si se corta. El servidor solo reparte mensajes entre los que están
 * en la misma sala (ver cloudflare/relay-do/worker.js): no guarda música ni cuentas.
 */
object Rooms {
    private const val API = "wss://zeroplayer.pages.dev/web-player/api"

    /** Clave secreta de este dispositivo (al azar, se guarda); el servidor saca de ella su id, así nadie puede hacerse pasar por él. */
    private val peerKey: String by lazy {
        Prefs.getString("zpPeerKey")?.takeIf { Regex("[0-9a-f]{32}").matches(it) } ?: hex(16).also { Prefs.putString("zpPeerKey", it) }
    }
    /** Id de este dispositivo en las salas (el mismo que calcula el servidor). */
    val peer: String by lazy {
        java.security.MessageDigest.getInstance("SHA-256").digest("zp-peer:$peerKey".toByteArray()).joinToString("") { "%02x".format(it) }.take(16)
    }

    /** Nombre con el que te ven los demás (se puede cambiar en Ajustes). */
    var deviceName: String
        get() = Prefs.getString("zpDeviceName")?.takeIf { it.isNotBlank() } ?: defaultName()
        set(v) = Prefs.putString("zpDeviceName", v.trim().take(40))

    private fun defaultName(): String {
        val m = Build.MODEL.orEmpty()
        val brand = Build.MANUFACTURER.orEmpty().replaceFirstChar { it.uppercase() }
        return (if (m.startsWith(brand, true)) m else "$brand $m").trim().take(40).ifBlank { "Android" }
    }

    val dev: String get() = if (BuildConfig.IS_TV) "tv" else "phone"

    fun hex(n: Int): String { val b = ByteArray(n); SecureRandom().nextBytes(b); return b.joinToString("") { "%02x".format(it) } }

    private val client by lazy {
        okhttp3.OkHttpClient.Builder().pingInterval(25, TimeUnit.SECONDS)
            .connectTimeout(15, TimeUnit.SECONDS).readTimeout(0, TimeUnit.MILLISECONDS).build()
    }

    const val CONNECTING = 0
    const val OPEN = 1
    const val NONE = 2      // la sala no existe (código mal, o ya se cerró)
    const val TAKEN = 3     // el código ya es de otro (se elige otro)
    const val CLOSED = 4    // cerrada por nosotros o por el anfitrión

    /**
     * Una sala. [onMessage] recibe cada mensaje del servidor; [onStatus] los cambios de conexión. Se reconecta sola
     * (salvo con NONE / TAKEN / CLOSED). [code] para jam y pair; [key] (clave secreta) para link.
     */
    class Room(
        private val kind: String, private val code: String?, private val key: String?, private val create: Boolean,
        private val onMessage: (JSONObject) -> Unit, private val onStatus: (Int) -> Unit,
    ) {
        @Volatile private var ws: okhttp3.WebSocket? = null
        @Volatile private var stopped = false
        @Volatile var status = CONNECTING; private set
        private var backoff = 2000L
        private val lock = Object()

        fun start(): Room { Thread({ loop() }, "zp-room-$kind").apply { isDaemon = true }.start(); return this }

        private fun set(s: Int) { if (status != s) { status = s; runCatching { onStatus(s) } } }

        private fun loop() {
            while (!stopped) {
                val done = java.util.concurrent.LinkedBlockingQueue<Int>()
                val url = buildString {
                    append(API).append("?a=room&kind=").append(kind).append("&pk=").append(peerKey)
                    append("&dev=").append(dev).append("&name=").append(Uri.encode(deviceName))
                    if (code != null) append("&code=").append(code)
                    if (create) append("&create=1")
                }
                val rb = okhttp3.Request.Builder().url(url).header("User-Agent", "ZeroPlayer-Android")
                if (key != null) rb.header("X-ZP-Room", key)
                set(CONNECTING)
                ws = client.newWebSocket(rb.build(), object : okhttp3.WebSocketListener() {
                    override fun onOpen(webSocket: okhttp3.WebSocket, response: okhttp3.Response) { backoff = 2000L; set(OPEN) }
                    override fun onMessage(webSocket: okhttp3.WebSocket, text: String) {
                        if (text == "pong") return
                        val m = runCatching { JSONObject(text) }.getOrNull() ?: return
                        runCatching { onMessage(m) }.onFailure { Diag.e("room", kind, it) }
                    }
                    override fun onClosing(webSocket: okhttp3.WebSocket, code: Int, reason: String) { webSocket.close(1000, null) }
                    override fun onClosed(webSocket: okhttp3.WebSocket, code: Int, reason: String) { done.offer(if (code == 4001) CLOSED else -1) }
                    override fun onFailure(webSocket: okhttp3.WebSocket, t: Throwable, response: okhttp3.Response?) {
                        done.offer(when (response?.code) { 404 -> NONE; 409 -> TAKEN; else -> -1 })
                    }
                })
                val r = runCatching { done.take() }.getOrElse { return }
                ws = null
                if (stopped) break
                if (r == NONE || r == TAKEN || r == CLOSED) { stopped = true; set(r); return }
                set(CONNECTING)
                synchronized(lock) { runCatching { lock.wait(backoff) } }
                backoff = (backoff * 2).coerceAtMost(30_000)
            }
            set(CLOSED)
        }

        fun send(o: JSONObject): Boolean = ws?.send(o.toString()) == true
        fun to(peer: String, data: JSONObject) = send(JSONObject().put("type", "to").put("to", peer).put("data", data))
        fun all(data: JSONObject) = send(JSONObject().put("type", "all").put("data", data))

        fun stop() {
            stopped = true
            ws?.close(1000, "bye"); ws = null
            synchronized(lock) { lock.notifyAll() }
        }
    }

    // ------------------------------------------------------------------ Canciones por la red

    /**
     * Una canción de la cola en el formato que entienden todos (móvil, Windows y Web Player). Las de YouTube y YouTube
     * Music van por su identificador; las de internet (radios, canales…), por su dirección. Las del propio móvil no
     * se pueden mandar (devuelve null).
     */
    fun wire(e: MediaEntry): JSONObject? {
        val id = e.remoteId?.takeIf { Regex("[\\w-]{11}").matches(it) }
        val u = e.uri.toString()
        val o = JSONObject().put("t", e.title.take(200)).put("a", e.artist.take(200))
        if (e.album.isNotBlank()) o.put("al", e.album.take(200))
        if (e.duration > 0) o.put("d", e.duration / 1000)
        e.thumb?.takeIf { it.startsWith("https://") }?.let { o.put("th", it) }
        if (e.isVideo) o.put("v", true)
        return when {
            id != null -> o.put("id", id)
            (u.startsWith("https://") || u.startsWith("http://")) && e.path == null -> {
                o.put("u", u.take(2000)); if (e.live) o.put("live", true)
                if (e.alts.isNotEmpty()) o.put("alts", JSONArray(e.alts.take(5)))
                o
            }
            else -> null
        }
    }

    fun unwire(o: JSONObject?): MediaEntry? {
        o ?: return null
        val t = o.optString("t").take(200)
        val a = o.optString("a").take(200)
        val th = o.optString("th").takeIf { it.startsWith("https://") }
        val v = o.optBoolean("v")
        val id = o.optString("id").takeIf { Regex("[\\w-]{11}").matches(it) }
        if (id != null) {
            val uri = if (v) "https://www.youtube.com/watch?v=$id" else "https://music.youtube.com/watch?v=$id"
            return MediaEntry(
                id = ("ytm:$id").hashCode().toLong(), uri = Uri.parse(uri), path = null, title = t.ifBlank { "YouTube" }, artist = a,
                album = o.optString("al").take(200), duration = o.optLong("d") * 1000, isVideo = v,
                thumb = th ?: "https://i.ytimg.com/vi/$id/hqdefault.jpg", remoteId = id,
            )
        }
        val u = o.optString("u").takeIf { (it.startsWith("https://") || it.startsWith("http://")) && it.length <= 2000 } ?: return null
        val alts = o.optJSONArray("alts")?.let { arr -> (0 until arr.length()).map { arr.optString(it) }.filter { it.startsWith("http") } }.orEmpty()
        return MediaEntry(
            id = u.hashCode().toLong(), uri = Uri.parse(u), path = null, title = t.ifBlank { u.substringAfterLast('/') }, artist = a,
            isVideo = v, thumb = th, live = o.optBoolean("live"), alts = alts,
        )
    }

    fun wireQueue(items: List<MediaEntry>): JSONArray = JSONArray().apply { items.forEach { e -> wire(e)?.let { put(it) } } }
}
