package dev.xito.player.desktop

import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.WebSocket
import java.security.SecureRandom
import java.time.Duration
import java.util.concurrent.CompletionStage
import java.util.concurrent.LinkedBlockingQueue
import java.util.prefs.Preferences

/**
 * Salas por internet (2.26) para el Jam y para pasar la música entre tus dispositivos (como en el móvil): una conexión
 * WebSocket con zeroplayer.pages.dev que se vuelve a abrir sola si se corta. El servidor solo reparte mensajes.
 */
object Rooms {
    // -Dzp.relay=ws://127.0.0.1:8811/web-player/api para probar con el servidor en local.
    private val API = System.getProperty("zp.relay")?.takeIf { it.startsWith("ws://127.0.0.1:") || it.startsWith("wss://") } ?: "wss://zeroplayer.pages.dev/web-player/api"
    private val prefs = Preferences.userRoot().node("dev/xito/zeroplayer/rooms")

    /** Clave secreta del dispositivo; el servidor saca de ella su id (nadie puede hacerse pasar por él). */
    private val peerKey: String by lazy { prefs.get("peerKey", null)?.takeIf { Regex("[0-9a-f]{32}").matches(it) } ?: hex(16).also { prefs.put("peerKey", it); runCatching { prefs.flush() } } }
    val peer: String by lazy { java.security.MessageDigest.getInstance("SHA-256").digest("zp-peer:$peerKey".toByteArray()).joinToString("") { "%02x".format(it) }.take(16) }

    var deviceName: String
        get() = prefs.get("name", null)?.takeIf { it.isNotBlank() } ?: (System.getenv("COMPUTERNAME")?.takeIf { it.isNotBlank() }?.let { it.lowercase().replaceFirstChar { c -> c.uppercase() } } ?: "PC")
        set(v) { prefs.put("name", v.trim().take(40)) }

    fun get(k: String): String? = prefs.get(k, null)
    fun put(k: String, v: String) { if (v.isEmpty()) prefs.remove(k) else prefs.put(k, v); runCatching { prefs.flush() } }

    fun hex(n: Int): String { val b = ByteArray(n); SecureRandom().nextBytes(b); return b.joinToString("") { "%02x".format(it) } }

    private val http by lazy { HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build() }

    const val CONNECTING = 0
    const val OPEN = 1
    const val NONE = 2
    const val TAKEN = 3
    const val CLOSED = 4

    class Room(
        private val kind: String, private val code: String?, private val key: String?, private val create: Boolean,
        private val onMessage: (JSONObject) -> Unit, private val onStatus: (Int) -> Unit,
    ) {
        @Volatile private var ws: WebSocket? = null
        @Volatile private var stopped = false
        @Volatile var status = CONNECTING; private set
        private var backoff = 2000L
        private val lock = Object()

        fun start(): Room { Thread({ loop() }, "zp-room-$kind").apply { isDaemon = true }.start(); return this }

        private fun set(s: Int) { if (status != s) { status = s; runCatching { onStatus(s) } } }

        private fun loop() {
            while (!stopped) {
                val done = LinkedBlockingQueue<Int>()
                val url = buildString {
                    append(API).append("?a=room&kind=").append(kind).append("&pk=").append(peerKey)
                    append("&dev=pc&name=").append(URLEncoder.encode(deviceName, Charsets.UTF_8))
                    if (code != null) append("&code=").append(code)
                    if (create) append("&create=1")
                }
                set(CONNECTING)
                val buf = StringBuilder()
                val listener = object : WebSocket.Listener {
                    override fun onOpen(webSocket: WebSocket) { backoff = 2000L; set(OPEN); webSocket.request(1) }
                    override fun onText(webSocket: WebSocket, data: CharSequence, last: Boolean): CompletionStage<*>? {
                        buf.append(data)
                        if (last) {
                            val text = buf.toString(); buf.setLength(0)
                            if (text != "pong") runCatching { JSONObject(text) }.getOrNull()?.let { m -> runCatching { onMessage(m) }.onFailure { it.printStackTrace() } }
                        }
                        webSocket.request(1); return null
                    }
                    override fun onClose(webSocket: WebSocket, statusCode: Int, reason: String): CompletionStage<*>? { done.offer(if (statusCode == 4001) CLOSED else -1); return null }
                    override fun onError(webSocket: WebSocket, error: Throwable) { done.offer(-1) }
                }
                val b = http.newWebSocketBuilder().header("User-Agent", "ZeroPlayer-Windows").connectTimeout(Duration.ofSeconds(15))
                if (key != null) b.header("X-ZP-Room", key)
                val r = try {
                    ws = b.buildAsync(URI(url), listener).join()
                    // Ping cada 25 s (el servidor contesta sin despertarse) mientras está abierta.
                    var res: Int? = null
                    while (res == null && !stopped) { res = done.poll(25, java.util.concurrent.TimeUnit.SECONDS); if (res == null) ws?.let { w -> runCatching { sender.execute { runCatching { w.sendText("ping", true).get(15, java.util.concurrent.TimeUnit.SECONDS) } } } } }
                    res ?: -1
                } catch (e: Exception) {
                    val msg = (e.cause?.message ?: e.message).orEmpty()
                    when { "404" in msg -> NONE; "409" in msg -> TAKEN; else -> -1 }
                }
                ws = null
                if (stopped) break
                if (r == NONE || r == TAKEN || r == CLOSED) { stopped = true; set(r); return }
                set(CONNECTING)
                synchronized(lock) { runCatching { lock.wait(backoff) } }
                backoff = (backoff * 2).coerceAtMost(30_000)
            }
            set(CLOSED)
        }

        // Los envíos van en orden por un hilo propio (sin bloquear la ventana).
        private val sender = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "zp-room-send").apply { isDaemon = true } }
        fun send(o: JSONObject): Boolean {
            val w = ws ?: return false
            val text = o.toString()
            return runCatching { sender.execute { runCatching { w.sendText(text, true).get(15, java.util.concurrent.TimeUnit.SECONDS) } }; true }.getOrDefault(false)
        }
        fun to(peer: String, data: JSONObject) = send(JSONObject().put("type", "to").put("to", peer).put("data", data))

        fun stop() {
            stopped = true
            val w = ws; ws = null
            runCatching { sender.execute { runCatching { w?.sendClose(WebSocket.NORMAL_CLOSURE, "bye") } }; sender.shutdown() }
            synchronized(lock) { lock.notifyAll() }
        }
    }

    // ------------------------------------------------------------------ Canciones por la red (mismo formato que el móvil)

    private fun ytId(location: String): String? = Regex("""(?:music\.youtube\.com/watch\?v=|youtube\.com/watch\?v=|youtu\.be/|shorts/)([\w-]{11})""").find(location)?.groupValues?.get(1)

    fun wire(i: Item): JSONObject? {
        val o = JSONObject().put("t", i.title.take(200)).put("a", i.artist.orEmpty().take(200))
        i.art?.takeIf { it.startsWith("https://") }?.let { o.put("th", it) }
        if (i.video) o.put("v", true)
        val id = if (i.remote && !i.live) ytId(i.location) else null
        return when {
            id != null -> o.put("id", id)
            i.remote && (i.location.startsWith("https://") || i.location.startsWith("http://")) -> {
                o.put("u", i.location.take(2000)); if (i.live) o.put("live", true)
                if (i.alts.isNotEmpty()) o.put("alts", JSONArray(i.alts.take(5)))
                o
            }
            else -> null
        }
    }

    fun unwire(o: JSONObject?): Item? {
        o ?: return null
        val t = o.optString("t").take(200)
        val a = o.optString("a").take(200).ifBlank { null }
        val th = o.optString("th").takeIf { it.startsWith("https://") }
        val v = o.optBoolean("v")
        val id = o.optString("id").takeIf { Regex("[\\w-]{11}").matches(it) }
        if (id != null) {
            val url = if (v) "https://www.youtube.com/watch?v=$id" else "https://music.youtube.com/watch?v=$id"
            return Item(url, t.ifBlank { "YouTube" }, a, video = v, remote = true, art = th ?: "https://i.ytimg.com/vi/$id/hqdefault.jpg")
        }
        val u = o.optString("u").takeIf { (it.startsWith("https://") || it.startsWith("http://")) && it.length <= 2000 && Resolver.isSafeWebUrl(it) } ?: return null
        val alts = o.optJSONArray("alts")?.let { arr -> (0 until arr.length()).map { arr.optString(it) }.filter { it.startsWith("http") } }.orEmpty()
        return Item(u, t.ifBlank { u.substringAfterLast('/') }, a, video = v, remote = true, live = o.optBoolean("live"), art = th, alts = alts)
    }
}
