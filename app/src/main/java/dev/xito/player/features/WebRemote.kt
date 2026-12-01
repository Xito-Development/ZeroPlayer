package dev.xito.player.features

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Size
import dev.xito.player.data.MediaEntry
import dev.xito.player.data.MediaRepo
import dev.xito.player.data.Prefs
import dev.xito.player.playback.Player
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.async
import kotlinx.coroutines.Dispatchers
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.security.SecureRandom
import java.util.concurrent.Executors

/**
 * Control remoto web: el móvil abre una pequeña página en la red Wi-Fi de casa (http://IP:8642) y desde otro
 * dispositivo (una tablet, el ordenador, la tele) se ve lo que suena, se controla la reproducción, se eligen
 * canciones de la biblioteca y se busca en YouTube Music. Para entrar hace falta el PIN que enseña el móvil.
 * Solo funciona dentro de la misma red (no se abre nada a internet).
 */
object WebRemote {
    const val PORT = 8642

    data class Status(
        val running: Boolean = false, val url: String? = null, val pin: String = "", val clients: Int = 0, val error: String? = null,
        /** Enlace por internet (zeroplayer.pages.dev/web-player): encendido, código para entrar y si está conectado. */
        val cloud: Boolean = false, val cloudCode: String? = null, val cloudOnline: Boolean = false, val cloudViewer: Boolean = false,
    )
    val status = MutableStateFlow(Status(pin = pin()))

    private var server: ServerSocket? = null
    // Como mucho 24 conexiones a la vez (antes sin tope: alguien de la wifi podía agotar la memoria con conexiones lentas).
    private fun newPool() = java.util.concurrent.ThreadPoolExecutor(2, 24, 30, java.util.concurrent.TimeUnit.SECONDS, java.util.concurrent.SynchronousQueue())
    private var pool: java.util.concurrent.ExecutorService = newPool()
    private lateinit var app: Context
    private val main = Handler(Looper.getMainLooper())
    private val seen = java.util.concurrent.ConcurrentHashMap<String, Long>()
    /** Intentos fallidos por dirección (para que nadie pruebe PINs sin parar). */
    private val fails = java.util.concurrent.ConcurrentHashMap<String, Pair<Int, Long>>()

    /** PIN de 6 cifras, el mismo hasta que se cambia a mano. */
    private fun pin(): String = Prefs.getString("webRemotePin")?.takeIf { it.length == 6 } ?: newPin()
    private fun newPin(): String = (SecureRandom().nextInt(900_000) + 100_000).toString().also { Prefs.putString("webRemotePin", it) }

    fun resetPin() { status.value = status.value.copy(pin = newPin()) }

    /** ¿Se enciende solo al abrir la app? */
    val autoStart: Boolean get() = Prefs.getString("webRemoteOn") == "1"

    fun start(context: Context) {
        app = context.applicationContext
        Prefs.putString("webRemoteOn", "1")
        clearIdleOff()
        watchIdle()
        if (server != null) { status.value = status.value.copy(url = url()); return }
        val ss = (PORT..PORT + 8).firstNotNullOfOrNull { p -> runCatching { ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(p), 50) } }.getOrNull() }
        if (ss == null) { status.value = status.value.copy(running = false, error = dev.xito.player.data.I18n.L("No se pudo abrir el servidor")); return }
        server = ss
        // Servicio en primer plano: así Android no cierra el servidor al salir de la app o apagar la pantalla.
        runCatching { androidx.core.content.ContextCompat.startForegroundService(app, android.content.Intent(app, WebRemoteService::class.java)) }
        if (pool.isShutdown) pool = newPool()
        status.value = status.value.copy(running = true, url = url(), pin = pin(), error = null)
        Thread({
            while (!ss.isClosed) {
                val s = runCatching { ss.accept() }.getOrNull() ?: break
                try { pool.execute { runCatching { handle(s) }; runCatching { s.close() } } }
                catch (_: java.util.concurrent.RejectedExecutionException) { runCatching { s.close() } }
            }
        }, "WebRemote").apply { isDaemon = true }.start()
    }

    fun stop() {
        Prefs.putString("webRemoteOn", "0")
        runCatching { server?.close() }; server = null
        status.value = status.value.copy(running = false, url = null, clients = 0)
        stopServiceIfIdle()
    }

    private fun stopServiceIfIdle() {
        if (server == null && !cloudOn && ::app.isInitialized) runCatching { app.stopService(android.content.Intent(app, WebRemoteService::class.java)) }
    }

    /** Apaga todo (botón de la notificación). */
    fun stopAll() { stopCloud(); stop() }

    // ------------------------------------------------------------------ Por internet

    /** Notificación «Toca para encender el mando» (cuando Android no deja encenderlo solo). */
    fun askToStart(context: Context) {
        val nm = context.getSystemService(android.app.NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(android.app.NotificationChannel("web_remote", dev.xito.player.data.I18n.L("Control remoto web"), android.app.NotificationManager.IMPORTANCE_DEFAULT))
        // Con una clave de un solo uso: otra app no puede encender el mando abriendo ZeroPlayer con este extra.
        val nonce = ByteArray(16).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        Prefs.putString("webStartNonce", nonce)
        val open = android.app.PendingIntent.getActivity(context, 33, android.content.Intent(context, dev.xito.player.MainActivity::class.java)
            .putExtra("startWebRemote", nonce).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP), android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT)
        runCatching {
            nm.notify(8643, androidx.core.app.NotificationCompat.Builder(context, "web_remote")
                .setSmallIcon(dev.xito.player.R.drawable.ic_notification)
                .setContentTitle(dev.xito.player.data.I18n.L("Te piden el mando desde la web"))
                .setContentText(dev.xito.player.data.I18n.L("Toca para encender el control remoto"))
                .setContentIntent(open).setAutoCancel(true).build())
        }
    }

    /** Servidor que une el móvil con el navegador cuando no están en la misma red (p. ej. el navegador del coche). */
    const val RELAY_PAGE = "https://zeroplayer.pages.dev/web-player/"
    private const val RELAY_API = RELAY_PAGE + "api"

    val cloudAutoStart: Boolean get() = Prefs.getString("webCloudOn") == "1"
    @Volatile private var cloudOn = false
    @Volatile private var cloudThread: Thread? = null

    private fun secret(): String = Prefs.getString("webCloudSecret")?.takeIf { it.length == 64 }
        ?: ByteArray(32).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }.also { Prefs.putString("webCloudSecret", it) }

    private class HttpError(val code: Int, val reason: String) : Exception("HTTP $code $reason")

    private fun relay(action: String, body: JSONObject, readTimeout: Int = 20_000): JSONObject {
        val c = java.net.URL("$RELAY_API?a=$action").openConnection() as java.net.HttpURLConnection
        c.requestMethod = "POST"; c.doOutput = true; c.connectTimeout = 10_000; c.readTimeout = readTimeout
        c.setRequestProperty("Content-Type", "application/json")
        c.setRequestProperty("User-Agent", "ZeroPlayer-Android")
        c.outputStream.use { it.write(body.toString().toByteArray()) }
        val code = c.responseCode
        val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
        val o = runCatching { JSONObject(text) }.getOrDefault(JSONObject())
        if (code !in 200..299) throw HttpError(code, o.optString("error"))
        return o
    }

    fun startCloud(context: Context) {
        app = context.applicationContext
        watchIdle()
        WebRemoteWorker.schedule(app)
        Prefs.putString("webCloudOn", "1")
        clearIdleOff()
        cloudOn = true
        status.value = status.value.copy(cloud = true)
        runCatching { androidx.core.content.ContextCompat.startForegroundService(app, android.content.Intent(app, WebRemoteService::class.java)) }
        if (cloudThread?.isAlive == true) return
        cloudThread = Thread({ cloudLoop() }, "WebRemoteCloud").apply { isDaemon = true; start() }
    }

    fun stopCloud() {
        Prefs.putString("webCloudOn", "0")
        cloudOn = false
        cloudThread?.interrupt(); cloudThread = null
        status.value = status.value.copy(cloud = false, cloudOnline = false, cloudViewer = false)
        stopServiceIfIdle()
    }

    // ------------------------------------------------------------------ Apagado solo y navegadores emparejados

    /** Apagar el mando tras 10 minutos sin música ni nadie usándolo (Ajustes; sí por defecto). */
    var autoOff: Boolean
        get() = Prefs.getString("webAutoOff") != "0"
        set(v) { Prefs.putString("webAutoOff", if (v) "1" else "0") }
    private const val IDLE_MS = 10 * 60_000L
    @Volatile private var lastViewer = 0L
    @Volatile private var lastPlay = 0L
    @Volatile private var idleThread: Thread? = null

    private fun watchIdle() {
        val now = System.currentTimeMillis()
        lastPlay = maxOf(lastPlay, now); lastViewer = maxOf(lastViewer, now)
        if (idleThread?.isAlive == true) return
        idleThread = Thread({
            while (true) {
                runCatching { Thread.sleep(30_000) }.onFailure { return@Thread }
                if (server == null && !cloudOn) return@Thread
                val t = System.currentTimeMillis()
                if (Player.state.value.playing) lastPlay = t
                if (autoOff && t - maxOf(lastPlay, lastViewer) > IDLE_MS) {
                    // Se apunta lo que estaba encendido para ofrecer volver a encenderlo al abrir la app.
                    Prefs.putString("webIdleOff", listOfNotNull("local".takeIf { server != null }, "cloud".takeIf { cloudOn }).joinToString(","))
                    stopAll()
                    notifyIdleOff()
                    return@Thread
                }
            }
        }, "WebRemoteIdle").apply { isDaemon = true; start() }
    }

    private fun notify(id: Int, title: String, text: String) {
        if (!::app.isInitialized) return
        val nm = app.getSystemService(android.app.NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(android.app.NotificationChannel("web_remote_info", dev.xito.player.data.I18n.L("Control remoto web"), android.app.NotificationManager.IMPORTANCE_DEFAULT))
        val open = android.app.PendingIntent.getActivity(app, id, android.content.Intent(app, dev.xito.player.MainActivity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK), android.app.PendingIntent.FLAG_IMMUTABLE)
        runCatching {
            nm.notify(id, androidx.core.app.NotificationCompat.Builder(app, "web_remote_info").setSmallIcon(dev.xito.player.R.drawable.ic_notification)
                .setContentTitle(title).setContentText(text).setStyle(androidx.core.app.NotificationCompat.BigTextStyle().bigText(text))
                .setContentIntent(open).setAutoCancel(true).build())
        }
    }
    private fun notifyIdleOff() = notify(8644, dev.xito.player.data.I18n.L("Control remoto apagado"), dev.xito.player.data.I18n.L("Se ha apagado tras 10 minutos sin música. Puedes volver a encenderlo desde Ajustes o desde la web."))
    private fun notifyNewDevice() = notify(8645, dev.xito.player.data.I18n.L("Nuevo navegador conectado al mando"), dev.xito.player.data.I18n.L("Si no has sido tú, quítalo en Ajustes › Control remoto web o cambia el código."))

    // ------------------------------------------------------------------ Aceptar navegadores nuevos (2.20)

    /** Un navegador quiere entrar por internet con tu código: se pregunta antes (en la app y en una notificación). */
    data class PairAsk(val pid: String, val ua: String, val at: Long)
    val pairAsk = MutableStateFlow<PairAsk?>(null)

    private fun askPair(pid: String, ua: String) {
        if (!Regex("[0-9a-f]{32}").matches(pid)) return
        val name = ua.take(60).ifBlank { dev.xito.player.data.I18n.L("Un navegador") }
        pairAsk.value = PairAsk(pid, name, System.currentTimeMillis())
        if (!::app.isInitialized) return
        val nm = app.getSystemService(android.app.NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(android.app.NotificationChannel("web_remote_pair", dev.xito.player.data.I18n.L("Navegadores que quieren entrar"), android.app.NotificationManager.IMPORTANCE_HIGH))
        fun act(ok: Boolean) = android.app.PendingIntent.getBroadcast(app, pid.hashCode() + if (ok) 1 else 0,
            android.content.Intent(app, WebPairReceiver::class.java).putExtra("pid", pid).putExtra("ok", ok), android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT)
        val open = android.app.PendingIntent.getActivity(app, 8646, android.content.Intent(app, dev.xito.player.MainActivity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP), android.app.PendingIntent.FLAG_IMMUTABLE)
        val text = dev.xito.player.data.I18n.L("{0} quiere usar el mando por internet. Si no has sido tú, recházalo.", name)
        runCatching {
            nm.notify(8646, androidx.core.app.NotificationCompat.Builder(app, "web_remote_pair").setSmallIcon(dev.xito.player.R.drawable.ic_notification)
                .setContentTitle(dev.xito.player.data.I18n.L("¿Dejar entrar a este navegador?")).setContentText(text)
                .setStyle(androidx.core.app.NotificationCompat.BigTextStyle().bigText(text))
                .setPriority(androidx.core.app.NotificationCompat.PRIORITY_HIGH).setTimeoutAfter(150_000L)
                .setContentIntent(open).setAutoCancel(true)
                .addAction(0, dev.xito.player.data.I18n.L("Aceptar"), act(true))
                .addAction(0, dev.xito.player.data.I18n.L("Rechazar"), act(false)).build())
        }
    }

    /** Respuesta a la pregunta (desde la app o desde la notificación). */
    fun decidePair(pid: String, ok: Boolean) {
        if (pairAsk.value?.pid == pid) pairAsk.value = null
        if (::app.isInitialized) runCatching { app.getSystemService(android.app.NotificationManager::class.java).cancel(8646) }
        // El que aceptas tú no hace falta avisarlo luego como «nuevo navegador».
        if (ok) Prefs.putString("webLastPair", (System.currentTimeMillis() / 1000 + 60).toString())
        Thread { runCatching { relay("approve", JSONObject().put("secret", secret()).put("pid", pid).put("ok", ok)) }.onFailure { Diag.e("remote", "approve", it) } }.start()
    }

    // ------------------------------------------------------------------ Volver a encenderlo al abrir la app

    /** Lo que se apagó solo por no usarse (para ofrecer encenderlo otra vez al abrir la app): "local", "cloud" o ambos. */
    val idleOff: String get() = Prefs.getString("webIdleOff").orEmpty()

    fun clearIdleOff() = Prefs.putString("webIdleOff", "")

    fun restartAfterIdle(context: Context) {
        val what = idleOff
        clearIdleOff()
        if ("local" in what) start(context)
        if ("cloud" in what) startCloud(context)
    }

    data class Device(val id: String, val name: String, val created: Long, val used: Long)

    /** Navegadores emparejados por internet (en un hilo aparte: va a la red). */
    fun devices(): List<Device> = runCatching {
        val a = relay("devices", JSONObject().put("secret", secret())).optJSONArray("items") ?: JSONArray()
        (0 until a.length()).map { i -> a.getJSONObject(i).let { Device(it.optString("id"), it.optString("ua"), it.optLong("created"), it.optLong("used")) } }
    }.getOrDefault(emptyList())

    fun revoke(id: String) = runCatching { relay("revoke", JSONObject().put("secret", secret()).put("id", id)) }.isSuccess

    /** ¿Se puede encender desde la web aunque esté apagado? (Ajustes; sí por defecto). */
    var allowWake: Boolean
        get() = Prefs.getString("webCloudWake") != "0"
        set(v) { Prefs.putString("webCloudWake", if (v) "1" else "0") }

    /** ¿Alguien ha pedido desde la web que se encienda? (lo mira el aviso periódico con la app cerrada). */
    fun wakeRequested(): Boolean = runCatching {
        Prefs.getString("webCloudSecret")?.takeIf { it.length == 64 } ?: return false
        relay("wakecheck", JSONObject().put("secret", secret())).optBoolean("wake")
    }.getOrDefault(false)

    val cloudRunning: Boolean get() = cloudOn && cloudThread?.isAlive == true

    /** Código nuevo: el de antes deja de valer (y los navegadores que entraron con él). */
    fun newCloudCode() {
        val old = secret()
        Thread {
            runCatching { relay("unregister", JSONObject().put("secret", old)) }
            Prefs.putString("webCloudSecret", "")
            Prefs.putString("webCloudCode", "")
            status.value = status.value.copy(cloudCode = null)
            if (cloudOn) { cloudThread?.interrupt(); cloudThread = Thread({ cloudLoop() }, "WebRemoteCloud").apply { isDaemon = true; start() } }
        }.start()
    }

    private fun cloudLoop() {
        var backoff = 2000L
        var registered = false
        var code: String? = Prefs.getString("webCloudCode")?.takeIf { it.length == 6 }
        if (code != null) status.value = status.value.copy(cloudCode = code)
        while (cloudOn && !Thread.currentThread().isInterrupted) {
            try {
                if (code == null || !registered) {
                    code = relay("register", JSONObject().put("secret", secret()).put("name", Build.MODEL).put("approve", 1).put("code", Prefs.getString("webCloudCode").orEmpty())).optString("code").takeIf { it.length == 6 }
                    Prefs.putString("webCloudCode", code.orEmpty())
                    registered = true
                    status.value = status.value.copy(cloudCode = code)
                }
                // 2.21 · Primero la conexión directa (WebSocket): no gasta nada mientras no pasa nada. Si el servidor no la
                // tiene, o esta red no la deja pasar, se vuelve a las consultas de siempre y se reintenta más tarde.
                if (System.currentTimeMillis() >= directOffUntil) {
                    when (runDirect()) {
                        DIRECT_NONE -> directOffUntil = System.currentTimeMillis() + 10 * 60_000L
                        DIRECT_REGISTER -> { registered = false; continue }
                        DIRECT_CLOSED -> { directFails = 0; backoff = 2000L; runCatching { Thread.sleep(1000) }.onFailure { return }; continue }
                        else -> {
                            status.value = status.value.copy(cloudOnline = false)
                            if (++directFails >= 3) { directFails = 0; directOffUntil = System.currentTimeMillis() + 2 * 60_000L }
                            else { runCatching { Thread.sleep(backoff) }.onFailure { return }; backoff = (backoff * 2).coerceAtMost(30_000); continue }
                        }
                    }
                    if (!cloudOn) return
                }
                val r = relay("pull", JSONObject().put("secret", secret()).put("name", Build.MODEL).put("approve", 1).put("state", state()), readTimeout = 45_000)
                status.value = status.value.copy(cloudOnline = true, cloudViewer = r.optBoolean("viewer"))
                if (r.optBoolean("viewer")) lastViewer = System.currentTimeMillis()
                // Un navegador nuevo se ha emparejado: aviso (por si no has sido tú).
                val lastPair = r.optLong("lastPair")
                val known = Prefs.getString("webLastPair")?.toLongOrNull() ?: 0L
                if (lastPair > known) { Prefs.putString("webLastPair", lastPair.toString()); notifyNewDevice() }
                backoff = 2000L
                val reqs = r.optJSONArray("reqs") ?: JSONArray()
                for (i in 0 until reqs.length()) {
                    val q = reqs.optJSONObject(i) ?: continue
                    // Un navegador nuevo quiere entrar: se pregunta antes de dejarle (2.20).
                    if (q.optString("path") == "/zp/pair") { q.optJSONObject("body")?.let { askPair(it.optString("pid"), it.optString("ua")) }; continue }
                    runCatching { pool.execute { answer(q) } }
                }
            } catch (e: HttpError) {
                if (e.code == 404 && e.reason == "register") { registered = false; continue }
                Diag.e("relay", "pull", e)
                status.value = status.value.copy(cloudOnline = false)
                runCatching { Thread.sleep(backoff) }.onFailure { return }
                backoff = (backoff * 2).coerceAtMost(30_000)
            } catch (_: InterruptedException) {
                return
            } catch (e: Exception) {
                Diag.e("relay", "pull", e)
                status.value = status.value.copy(cloudOnline = false)
                runCatching { Thread.sleep(backoff) }.onFailure { return }
                backoff = (backoff * 2).coerceAtMost(30_000)
            }
        }
    }

    /** Contesta una petición que llega por internet (la misma API que la página local). */
    private fun answer(q: JSONObject) {
        val o = answerObj(q, "type")
        runCatching { relay("push", JSONObject().put("secret", secret()).put("responses", JSONArray().put(o))) }
    }

    /** La respuesta a una petición: id, código, tipo (en [typeKey]) y el contenido (texto o base64). */
    private fun answerObj(q: JSONObject, typeKey: String): JSONObject {
        val full = q.optString("path")
        val res = runCatching {
            val body = q.opt("body").let { if (it == null || it == JSONObject.NULL) "" else it.toString() }
            api(full.substringBefore('?'), parseQuery(full.substringAfter('?', "")), body)
        }.getOrElse { Diag.e("remote", "api ${full.substringBefore('?')}", it); jr(JSONObject().put("error", "error"), 500) }
        val o = JSONObject().put("id", q.optString("id")).put("status", res.code).put(typeKey, res.type)
        if (res.type.startsWith("application/json")) o.put("body", String(res.data)) else o.put("b64", android.util.Base64.encodeToString(res.data, android.util.Base64.NO_WRAP))
        return o
    }

    // ------------------------------------------------------------------ Conexión directa (2.21)

    private const val DIRECT_NONE = 0      // el servidor no tiene conexión directa
    private const val DIRECT_CLOSED = 1    // estuvo conectada y se cortó (se vuelve a conectar)
    private const val DIRECT_FAILED = 2    // no se pudo conectar (sin red, o la red no la deja pasar)
    private const val DIRECT_REGISTER = 3  // el servidor no conoce este móvil: hay que registrarlo otra vez
    @Volatile private var directOffUntil = 0L
    private var directFails = 0
    private val wsClient by lazy {
        okhttp3.OkHttpClient.Builder().pingInterval(25, java.util.concurrent.TimeUnit.SECONDS)
            .connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS).readTimeout(0, java.util.concurrent.TimeUnit.MILLISECONDS).build()
    }

    /**
     * El móvil se queda conectado al servidor por WebSocket hasta que se corta. Le llegan al momento las órdenes de los
     * navegadores y les manda el estado solo cuando alguien está mirando (y solo si cambia algo más que la posición).
     */
    private fun runDirect(): Int {
        val done = java.util.concurrent.LinkedBlockingQueue<Int>()
        val kick = java.util.concurrent.LinkedBlockingQueue<Boolean>()
        val viewers = java.util.concurrent.atomic.AtomicInteger(0)
        val openedF = java.util.concurrent.atomic.AtomicBoolean(false)
        val req = okhttp3.Request.Builder().url("$RELAY_API?a=ws&role=phone")
            .header("X-ZP-Secret", secret()).header("User-Agent", "ZeroPlayer-Android").build()
        val ws = wsClient.newWebSocket(req, object : okhttp3.WebSocketListener() {
            override fun onOpen(webSocket: okhttp3.WebSocket, response: okhttp3.Response) {
                openedF.set(true)
                status.value = status.value.copy(cloudOnline = true)
            }
            override fun onMessage(webSocket: okhttp3.WebSocket, text: String) {
                val m = runCatching { JSONObject(text) }.getOrNull() ?: return
                when (m.optString("type")) {
                    "viewers" -> {
                        val n = m.optInt("n"); viewers.set(n)
                        status.value = status.value.copy(cloudViewer = n > 0)
                        if (n > 0) { lastViewer = System.currentTimeMillis(); kick.offer(true) }
                    }
                    "hello" -> kick.offer(true)
                    "req" -> {
                        if (m.optString("path") == "/zp/pair") { m.optJSONObject("body")?.let { askPair(it.optString("pid"), it.optString("ua")) }; return }
                        runCatching {
                            pool.execute {
                                val o = answerObj(m, "ctype").put("type", "res")
                                webSocket.send(o.toString())
                                if (m.optString("path").startsWith("/api/cmd")) kick.offer(true) // el estado ha cambiado
                            }
                        }.onFailure { webSocket.send(JSONObject().put("type", "res").put("id", m.optString("id")).put("status", 503).put("ctype", "application/json").put("body", "{\"error\":\"busy\"}").toString()) }
                    }
                }
            }
            override fun onClosing(webSocket: okhttp3.WebSocket, code: Int, reason: String) { webSocket.close(1000, null) }
            override fun onClosed(webSocket: okhttp3.WebSocket, code: Int, reason: String) { done.offer(DIRECT_CLOSED) }
            override fun onFailure(webSocket: okhttp3.WebSocket, t: Throwable, response: okhttp3.Response?) {
                val code = response?.code ?: 0
                val err = runCatching { JSONObject(response?.body?.string().orEmpty()).optString("error") }.getOrDefault("")
                done.offer(when {
                    err == "register" -> DIRECT_REGISTER
                    code == 404 || code == 405 || code == 426 -> DIRECT_NONE
                    openedF.get() -> DIRECT_CLOSED
                    else -> DIRECT_FAILED
                })
                if (!openedF.get() && code == 0) Diag.e("relay", "conexión directa", t)
            }
        })
        var lastKey = ""
        var lastSent = 0L
        try {
            while (cloudOn) {
                val force = kick.poll(1, java.util.concurrent.TimeUnit.SECONDS) == true
                done.peek()?.let { return it }
                if (!openedF.get()) continue
                if (viewers.get() <= 0 && !force) continue
                if (viewers.get() > 0) lastViewer = System.currentTimeMillis()
                val st = state()
                val key = JSONObject(st.toString()).apply { remove("pos"); remove("t") }.toString()
                val nowMs = System.currentTimeMillis()
                if (force || key != lastKey || nowMs - lastSent > 15_000) {
                    if (!ws.send(JSONObject().put("type", "state").put("state", st).toString())) continue
                    lastKey = key; lastSent = nowMs
                }
            }
        } catch (_: InterruptedException) {
            ws.close(1000, null); throw InterruptedException()
        }
        ws.close(1000, null)
        status.value = status.value.copy(cloudViewer = false)
        return done.poll() ?: DIRECT_CLOSED
    }

    /** Dirección en la red de casa (la del Wi-Fi si hay varias). */
    fun url(): String? = addresses().firstOrNull()?.url

    /** Una dirección por la que se puede entrar: la del Wi-Fi de casa o la del punto de acceso del móvil. */
    data class Address(val ip: String, val port: Int, val hotspot: Boolean) {
        val url get() = "http://$ip:$port"
        /** La misma dirección con nombre (sslip.io devuelve esa IP): algunos navegadores de coche no abren IPs locales escritas tal cual. */
        val named get() = "http://${ip.replace('.', '-')}.sslip.io:$port"
    }

    /** Direcciones del móvil en redes locales. Primero el punto de acceso (si está encendido), luego el Wi-Fi. */
    fun addresses(): List<Address> {
        val port = server?.localPort ?: PORT
        // Datos móviles, VPN y Wi-Fi Direct no sirven para esto.
        val skip = Regex("^(rmnet|ccmni|v4-|dummy|tun|ppp|p2p|ipsec|clat|lo|radio|seth|pdp|usb)")
        val ips = runCatching {
            NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback && !skip.containsMatchIn(it.name) }.flatMap { ni ->
                ni.inetAddresses.toList().filterIsInstance<Inet4Address>().filter { it.isSiteLocalAddress }.map { ni.name to it.hostAddress!! }
            }
        }.getOrDefault(emptyList())
        // El punto de acceso: interfaces "ap", "swlan", "softap", "wlan1/2…" o la que hace de puerta de enlace (acaba en .1).
        fun isHotspot(name: String, ip: String) = Regex("^(ap|swlan|softap|wifi_ap|wigig|bt-pan|rndis|ncm)").containsMatchIn(name) ||
            (Regex("^wlan[1-9]").containsMatchIn(name)) || (name != "wlan0" && ip.endsWith(".1"))
        return ips.map { (n, ip) -> Address(ip, port, isHotspot(n, ip)) }.distinctBy { it.ip }.sortedBy { if (it.hotspot) 0 else 1 }
    }

    // ------------------------------------------------------------------ HTTP mínimo

    private class Req(val method: String, val path: String, val query: Map<String, String>, val headers: Map<String, String>, val body: String, val ip: String)

    private fun readLine(inp: InputStream): String? {
        val sb = StringBuilder()
        while (true) {
            val c = inp.read()
            if (c == -1) return if (sb.isEmpty()) null else sb.toString()
            if (c == '\n'.code) return sb.toString().trimEnd('\r')
            sb.append(c.toChar())
            if (sb.length > 8192) return null
        }
    }

    private fun parseQuery(q: String): Map<String, String> = q.split('&').filter { it.isNotEmpty() }.associate {
        URLDecoder.decode(it.substringBefore('='), "UTF-8") to URLDecoder.decode(it.substringAfter('=', ""), "UTF-8")
    }

    /** Solo se atiende a dispositivos de la red de casa (nunca desde internet). */
    private fun local(a: java.net.InetAddress): Boolean = a.isSiteLocalAddress || a.isLoopbackAddress || a.isLinkLocalAddress ||
        (a is java.net.Inet6Address && (a.address[0].toInt() and 0xFE) == 0xFC)

    private fun handle(s: Socket) {
        if (!local(s.inetAddress)) return
        s.soTimeout = 15_000
        val inp = BufferedInputStream(s.getInputStream())
        val out = s.getOutputStream()
        val first = readLine(inp) ?: return
        val parts = first.split(' ')
        if (parts.size < 2) return
        val headers = HashMap<String, String>()
        while (true) { val l = readLine(inp) ?: break; if (l.isEmpty()) break; val i = l.indexOf(':'); if (i > 0) headers[l.substring(0, i).trim().lowercase()] = l.substring(i + 1).trim(); if (headers.size > 64) return }
        val target = parts[1]
        val path = target.substringBefore('?')
        val query = parseQuery(target.substringAfter('?', ""))
        val ip = s.inetAddress.hostAddress ?: ""
        // El PIN se comprueba ANTES de leer lo que manda (antes se leían hasta 2 MB de cualquiera de la wifi).
        val api = path.startsWith("/api/")
        if (api && !authorized(headers, query, ip)) return json(out, JSONObject().put("error", "pin"), 401)
        val len = if (api) headers["content-length"]?.toIntOrNull()?.coerceIn(0, 1_000_000) ?: 0 else 0
        val body = if (len > 0) { val b = ByteArray(len); var r = 0; while (r < len) { val n = inp.read(b, r, len - r); if (n <= 0) break; r += n }; String(b, 0, r) } else ""
        route(Req(parts[0], path, query, headers, body, ip), out)
    }

    private fun send(out: OutputStream, code: Int, type: String, data: ByteArray, cache: Boolean = false) {
        val status = when (code) { 200 -> "OK"; 401 -> "Unauthorized"; 404 -> "Not Found"; 429 -> "Too Many Requests"; else -> "Error" }
        val head = "HTTP/1.1 $code $status\r\nContent-Type: $type\r\nContent-Length: ${data.size}\r\nConnection: close\r\n" +
            (if (cache) "Cache-Control: max-age=86400\r\n" else "Cache-Control: no-store\r\n") + "X-Content-Type-Options: nosniff\r\n\r\n"
        out.write(head.toByteArray()); out.write(data); out.flush()
    }

    private fun json(out: OutputStream, o: Any, code: Int = 200) = send(out, code, "application/json; charset=utf-8", o.toString().toByteArray())

    /** Fallos de PIN de todas las direcciones juntas: si alguien prueba desde muchas, se cierra 10 minutos para todos. */
    private val globalFails = java.util.concurrent.atomic.AtomicInteger(0)
    @Volatile private var globalSince = 0L
    /** Direcciones que ya entraron bien hace poco: el cierre general no les afecta (antes dejaba fuera al dueño). */
    private val trusted = java.util.concurrent.ConcurrentHashMap<String, Long>()

    private fun authorized(headers: Map<String, String>, query: Map<String, String>, ip: String): Boolean {
        val nowMs = System.currentTimeMillis()
        val f = fails[ip]
        if (f != null && f.first >= 8 && nowMs - f.second < 60_000) return false
        if (nowMs - globalSince > 600_000) { globalSince = nowMs; globalFails.set(0) }
        val known = (trusted[ip] ?: 0L) > nowMs - 24 * 3600_000L
        if (globalFails.get() >= 60 && !known) return false
        val ok = java.security.MessageDigest.isEqual((headers["x-pin"] ?: query["pin"] ?: "").toByteArray(), status.value.pin.toByteArray())
        if (ok) {
            fails.remove(ip); seen[ip] = nowMs; trusted[ip] = nowMs; lastViewer = nowMs
            status.value = status.value.copy(clients = seen.count { nowMs - it.value < 30_000 })
        } else { fails[ip] = ((f?.first ?: 0) + 1) to nowMs; globalFails.incrementAndGet() }
        // Limpieza: las listas no crecen sin fin.
        if (fails.size > 256) fails.entries.removeIf { nowMs - it.value.second > 600_000 }
        if (seen.size > 256) seen.entries.removeIf { nowMs - it.value > 600_000 }
        if (trusted.size > 64) trusted.entries.removeIf { nowMs - it.value > 24 * 3600_000L }
        return ok
    }

    /** Ejecuta en el hilo principal (el reproductor se maneja desde ahí). */
    private fun onMain(block: () -> Unit) { main.post { runCatching(block) } }

    private fun route(r: Req, out: OutputStream) {
        when {
            r.method == "GET" && (r.path == "/" || r.path == "/index.html") ->
                return send(out, 200, "text/html; charset=utf-8", app.assets.open("web/index.html").use { it.readBytes() })
            r.path == "/icon.png" -> return send(out, 200, "image/png", app.assets.open("web/icon.png").use { it.readBytes() }, cache = true)
            r.path == "/manifest.json" -> return send(out, 200, "application/manifest+json", app.assets.open("web/manifest.json").use { it.readBytes() }, cache = true)
        }
        if (!r.path.startsWith("/api/")) return send(out, 404, "text/plain", "Not found".toByteArray())
        val res = api(r.path, r.query, r.body)
        send(out, res.code, res.type, res.data, cache = r.path == "/api/art" && res.code == 200)
    }

    class Resp(val code: Int, val type: String, val data: ByteArray)
    private fun jr(o: Any, code: Int = 200) = Resp(code, "application/json; charset=utf-8", o.toString().toByteArray())

    /** La API (la usan la página local y el enlace por internet). */
    fun api(path: String, q: Map<String, String>, rawBody: String): Resp {
        val b = runCatching { if (rawBody.isBlank()) JSONObject() else JSONObject(rawBody) }.getOrDefault(JSONObject())
        return when (path) {
            "/api/check" -> jr(JSONObject().put("ok", true).put("device", Build.MODEL))
            "/api/state" -> jr(state())
            "/api/queue" -> jr(JSONObject().put("index", Player.state.value.index).put("items", JSONArray(Player.state.value.queue.mapIndexed { i, e -> entryJson(e, i) })))
            "/api/cmd" -> {
                command(b)
                // Se espera a que el reproductor haga la orden (como mucho 0,4 s) para devolver el estado ya cambiado.
                val latch = java.util.concurrent.CountDownLatch(1)
                main.post { latch.countDown() }
                runCatching { latch.await(400, java.util.concurrent.TimeUnit.MILLISECONDS) }
                if (b.optString("a") in setOf("next", "prev", "jump")) runCatching { Thread.sleep(120) }
                jr(state())
            }
            "/api/art" -> art(q["i"]?.toIntOrNull(), q["id"]?.toLongOrNull())?.let { Resp(200, "image/jpeg", it) } ?: Resp(404, "text/plain", ByteArray(0))
            "/api/lyrics" -> jr(lyrics())
            "/api/stats" -> jr(stats(q["days"]?.toIntOrNull() ?: 7))
            "/api/library" -> {
                val text = q["q"].orEmpty().trim()
                val all = MediaRepo.audios.value
                val list = (if (text.isEmpty()) all else all.filter { it.title.contains(text, true) || it.artist.contains(text, true) || it.album.contains(text, true) })
                    .sortedBy { it.title.lowercase() }.take(q["limit"]?.toIntOrNull()?.coerceIn(1, 2000) ?: 500)
                jr(JSONObject().put("total", all.size).put("items", JSONArray(list.map { entryJson(it, -1) })))
            }
            "/api/play" -> {
                val ids = b.optJSONArray("ids")?.let { a -> (0 until a.length()).map { a.optLong(it) } }.orEmpty()
                val byId = MediaRepo.audios.value.associateBy { it.id }
                val items = ids.mapNotNull { byId[it] }
                if (items.isNotEmpty()) onMain { Player.playQueue(items, b.optInt("start").coerceIn(0, items.lastIndex), shuffle = b.optBoolean("shuffle")) }
                jr(JSONObject().put("ok", items.isNotEmpty()))
            }
            "/api/device" -> jr(device())
            // Voz desde el navegador (cuando el navegador no sabe pasar voz a texto): se reconoce en el móvil.
            "/api/voice" -> {
                val raw = runCatching { android.util.Base64.decode(b.optString("pcm"), android.util.Base64.DEFAULT) }.getOrNull()
                if (raw == null || raw.size < 3200) jr(JSONObject().put("error", "empty"))
                else {
                    val pcm = ShortArray(raw.size / 2) { i -> ((raw[2 * i + 1].toInt() shl 8) or (raw[2 * i].toInt() and 0xFF)).toShort() }
                    val text = runBlocking { runCatching { VoiceAssistant.transcribe(app, pcm) }.getOrNull() }
                    if (text == null) jr(JSONObject().put("error", "no_model")) else jr(JSONObject().put("text", text).put("lang", VoiceAssistant.langCode))
                }
            }
            "/api/albums" -> jr(JSONObject().put("items", JSONArray(MediaRepo.albums(MediaRepo.audios.value).map { a ->
                JSONObject().put("id", a.id).put("title", a.name).put("subtitle", a.artist).put("count", a.tracks.size).put("art", a.tracks.firstOrNull()?.let { "/api/art?id=${it.id}" } ?: JSONObject.NULL)
            })))
            "/api/artists" -> jr(JSONObject().put("items", JSONArray(MediaRepo.artists(MediaRepo.audios.value).map { a ->
                JSONObject().put("id", a.name).put("title", a.name).put("count", a.tracks.size).put("art", a.tracks.firstOrNull { it.albumId > 0 }?.let { "/api/art?id=${it.id}" } ?: JSONObject.NULL)
            })))
            "/api/playlists" -> {
                val byKey = (MediaRepo.audios.value + MediaRepo.videos.value).associateBy { it.key }
                val lists = listOf(dev.xito.player.data.I18n.L("Favoritas") to dev.xito.player.data.Library.favorites.value) +
                    dev.xito.player.data.Library.playlists.value.filter { !it.name.startsWith("\u0001") }.map { it.name to it.keys }
                jr(JSONObject().put("items", JSONArray(lists.mapNotNull { (name, keys) ->
                    val items = keys.mapNotNull { byKey[it] }.filter { !it.isVideo }
                    if (items.isEmpty()) null else JSONObject().put("id", name).put("title", name).put("count", items.size).put("art", items.firstOrNull()?.let { "/api/art?id=${it.id}" } ?: JSONObject.NULL)
                })))
            }
            "/api/collection" -> {
                val audios = MediaRepo.audios.value
                val id = q["id"].orEmpty()
                val list = when (q["type"]) {
                    "album" -> audios.filter { it.albumId.toString() == id }.sortedBy { it.title.lowercase() }
                    "artist" -> MediaRepo.artists(audios).firstOrNull { it.name == id }?.tracks.orEmpty()
                    "playlist" -> {
                        val byKey = audios.associateBy { it.key }
                        val keys = if (id == dev.xito.player.data.I18n.L("Favoritas")) dev.xito.player.data.Library.favorites.value else dev.xito.player.data.Library.playlists.value.firstOrNull { it.name == id }?.keys.orEmpty()
                        keys.mapNotNull { byKey[it] }
                    }
                    else -> emptyList()
                }
                jr(JSONObject().put("items", JSONArray(list.map { entryJson(it, -1) })))
            }
            "/api/ytm/recent" -> jr(JSONObject().put("tracks", JSONArray(MusicHistory.recent(30).map { it.toJson() })))
            "/api/ytm/mix" -> jr(JSONObject().put("tracks", JSONArray(runBlocking { runCatching { MusicHistory.mix(40) }.getOrDefault(emptyList()) }.map { it.toJson() })))
            "/api/ytm/suggest" -> jr(JSONObject().put("items", JSONArray(runBlocking { runCatching { YtMusic.suggestions(q["q"].orEmpty()) }.getOrDefault(emptyList()) }.take(8))))
            "/api/ytm/radio" -> jr(JSONObject().put("tracks", JSONArray(runBlocking { runCatching { YtMusic.radio(q["id"].orEmpty()) }.getOrDefault(emptyList()) }.map { it.toJson() })))
            "/api/ytm/library" -> jr(ytmLibrary())
            "/api/ytm/home" -> jr(JSONObject().put("shelves", JSONArray(runBlocking { runCatching { YtMusic.home() }.getOrDefault(emptyList()) }.map { shelfJson(it) })))
            "/api/ytm/search" -> {
                val res = runBlocking { runCatching { YtMusic.search(q["q"].orEmpty()) }.getOrNull() }
                jr(JSONObject().put("tracks", JSONArray(res?.tracks.orEmpty().take(40).map { it.toJson() })).put("collections", JSONArray(res?.collections.orEmpty().take(20).map { colJson(it) })))
            }
            "/api/ytm/page" -> {
                val id = q["id"].orEmpty()
                if (q["kind"] == "ARTIST") {
                    val (p, cols) = runBlocking { runCatching { YtMusic.artist(id) }.getOrNull() } ?: (YtMusic.Page("", "", null, emptyList()) to emptyList())
                    // Todas sus canciones, no solo las cinco más escuchadas.
                    val all = if (p.title.isBlank()) p.tracks else runBlocking { runCatching { YtMusic.artistSongs(id, p.title, p.tracks) }.getOrDefault(p.tracks) }
                    jr(JSONObject().put("title", p.title).put("thumb", p.thumb ?: JSONObject.NULL).put("tracks", JSONArray(all.map { it.toJson() })).put("collections", JSONArray(cols.map { colJson(it) })))
                } else {
                    val p = runBlocking { runCatching { YtMusic.page(id, 300) }.getOrNull() } ?: YtMusic.Page("", "", null, emptyList())
                    jr(JSONObject().put("title", p.title).put("subtitle", p.subtitle).put("thumb", p.thumb ?: JSONObject.NULL).put("tracks", JSONArray(p.tracks.map { it.toJson() })))
                }
            }
            "/api/ytm/play" -> {
                val a = b.optJSONArray("tracks") ?: JSONArray()
                val tracks = (0 until a.length()).mapNotNull { runCatching { YtMusic.Track.fromJson(a.getJSONObject(it)) }.getOrNull() }
                if (tracks.isNotEmpty()) {
                    val start = b.optInt("start").coerceIn(0, tracks.lastIndex)
                    when (b.optString("mode")) {
                        "next" -> onMain { Player.playNext(tracks[start].entry()) }
                        "queue" -> onMain { Player.appendQueue(tracks.map { it.entry() }) }
                        "radio" -> {
                            val t0 = tracks[start]
                            val radio = runBlocking { runCatching { YtMusic.radio(t0.id) }.getOrDefault(emptyList()) }.filter { it.id != t0.id }
                            val qb = QueueBrain
                            val list = listOf(t0) + qb.radioBatch(listOf(radio), setOf(t0.id), setOf(qb.songKey(t0.title, t0.artists)),
                                MusicHistory.recent(40).mapTo(HashSet()) { it.id }, listOf(qb.mainArtist(t0.artists)), limit = 25,
                                seedTexts = listOf(t0.title + " " + t0.artists), seedArtists = setOf(qb.mainArtist(t0.artists)))
                            onMain { Player.playQueue(list.map { it.entry() }, 0); Player.anchorOn(list.first().entry()) }
                        }
                        else -> {
                            val artist = b.optString("artist").take(200)
                            if (artist.isNotBlank()) onMain { Player.playArtist(artist, tracks.map { it.entry() }, start) }
                            else onMain { Player.playQueue(tracks.map { it.entry() }, start) }
                        }
                    }
                }
                jr(JSONObject().put("ok", tracks.isNotEmpty()))
            }
            else -> jr(JSONObject().put("error", "unknown"), 404)
        }
    }

    // ------------------------------------------------------------------ Datos

    private val audio by lazy { app.getSystemService(Context.AUDIO_SERVICE) as AudioManager }

    private fun entryJson(e: MediaEntry, i: Int): JSONObject = JSONObject().put("i", i).put("id", e.id).put("title", e.title).put("artist", e.artist).put("album", e.album)
        .put("dur", e.duration).put("video", e.isVideo).put("art", e.thumb ?: if (e.albumId > 0 || e.uri.scheme == "content") "/api/art?id=${e.id}" + (if (i >= 0) "&i=$i" else "") else JSONObject.NULL)

    /** Tu cuenta de YouTube Music para la web: listas, álbumes, artistas y lo último escuchado. */
    private fun ytmLibrary(): JSONObject {
        if (!YtMusic.signedIn) return JSONObject().put("signed", false)
        return runBlocking {
            val lists = async(Dispatchers.IO) { runCatching { YtMusic.libraryPlaylists() }.getOrDefault(emptyList()) }
            val albums = async(Dispatchers.IO) { runCatching { YtMusic.libraryAlbums() }.getOrDefault(emptyList()) }
            val artists = async(Dispatchers.IO) { runCatching { YtMusic.libraryArtists() }.getOrDefault(emptyList()) }
            val hist = async(Dispatchers.IO) { runCatching { YtMusic.accountHistory() }.getOrDefault(emptyList()) }
            JSONObject().put("signed", true).put("account", YtMusic.accountName ?: JSONObject.NULL)
                .put("playlists", JSONArray(lists.await().take(60).map { colJson(it) }))
                .put("albums", JSONArray(albums.await().take(60).map { colJson(it) }))
                .put("artists", JSONArray(artists.await().take(60).map { colJson(it) }))
                .put("history", JSONArray(hist.await().take(40).map { it.toJson() }))
        }
    }

    private fun shelfJson(s: YtMusic.Shelf) = JSONObject().put("title", s.title).put("tracks", JSONArray(s.tracks.take(20).map { it.toJson() })).put("collections", JSONArray(s.collections.take(20).map { colJson(it) }))
    private fun colJson(c: YtMusic.Collection) = JSONObject().put("id", c.browseId).put("title", c.title).put("subtitle", c.subtitle).put("thumb", c.thumb ?: JSONObject.NULL).put("kind", c.kind.name)

    private fun state(): JSONObject {
        val s = Player.state.value
        val e = s.current
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        return JSONObject()
            .put("has", e != null)
            .put("title", e?.title.orEmpty()).put("artist", (s.nowPlaying ?: e?.artist).orEmpty()).put("album", e?.album.orEmpty())
            .put("art", e?.let { entryJson(it, s.index).opt("art") } ?: JSONObject.NULL)
            .put("ytm", e?.remoteId?.takeIf { it.length == 11 } ?: JSONObject.NULL)
            .put("key", e?.key.orEmpty())
            .put("playing", s.playing).put("loading", s.loading)
            .put("pos", Player.position.value).put("dur", s.duration.takeIf { it > 0 } ?: e?.duration ?: 0)
            .put("shuffle", s.shuffle).put("repeat", s.repeat).put("video", e?.isVideo == true && !s.asAudio)
            .put("index", s.index).put("count", s.queue.size)
            .put("fav", e != null && dev.xito.player.data.Library.isFavorite(e.key)).put("speed", s.speed.toDouble())
            .put("volume", audio.getStreamVolume(AudioManager.STREAM_MUSIC) * 100 / max)
            .put("upnext", JSONArray(s.queue.drop(s.index + 1).take(3).mapIndexed { k, x -> entryJson(x, s.index + 1 + k) }))
            .put("sleepUntil", s.sleepUntil).put("sleepEnd", s.sleepEndOfTrack)
            .put("t", System.currentTimeMillis())
    }

    private fun command(b: JSONObject) {
        when (b.optString("a")) {
            "toggle" -> onMain { Player.toggle() }
            "play" -> onMain { Player.play() }
            "pause" -> onMain { Player.pause() }
            "next" -> onMain { Player.next() }
            "prev" -> onMain { Player.previous() }
            "seek" -> b.optLong("ms", -1).takeIf { it >= 0 }?.let { ms -> onMain { Player.seekTo(ms) } }
            "shuffle" -> onMain { Player.toggleShuffle() }
            "repeat" -> onMain { Player.cycleRepeat() }
            "jump" -> b.optInt("i", -1).takeIf { it >= 0 }?.let { i -> onMain { Player.jumpTo(i) } }
            "remove" -> b.optInt("i", -1).takeIf { it >= 0 }?.let { i -> onMain { Player.removeAt(i) } }
            "move" -> b.optInt("i", -1).takeIf { it >= 0 }?.let { i -> onMain { if (b.has("to")) Player.moveTo(i, b.optInt("to")) else Player.moveInQueue(i, b.optInt("d")) } }
            "playnext" -> b.optInt("i", -1).takeIf { it >= 0 }?.let { i -> onMain { val cur = Player.state.value.index; Player.moveTo(i, if (i > cur) cur + 1 else cur) } }
            "clearnext" -> onMain { Player.clearUpNext() }
            "like" -> onMain { Player.state.value.current?.let { e -> dev.xito.player.data.Library.toggleFavorite(e.key) } }
            "speed" -> b.optDouble("v", 1.0).toFloat().coerceIn(0.5f, 2f).let { v -> onMain { Player.setSpeed(v) } }
            "shufflenext" -> onMain { Player.shuffleUpNext() }
            "fill" -> onMain { Player.extendNow() }
            "sleep" -> b.optInt("m", 0).let { m -> onMain { if (m == -1) Player.setSleepEndOfTrack() else Player.setSleep(m) } }
            "volume" -> {
                val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                val v = (b.optInt("v").coerceIn(0, 100) * max + 50) / 100
                runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, v, 0) }
            }
        }
    }

    /** Datos del móvil para la web: modelo, batería, red, biblioteca y temporizador. */
    private fun device(): JSONObject {
        val bat = runCatching { app.registerReceiver(null, android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED)) }.getOrNull()
        val level = bat?.let { val l = it.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1); val sc = it.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, 100); if (l >= 0) l * 100 / sc.coerceAtLeast(1) else -1 } ?: -1
        val plugged = (bat?.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
        val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
        val caps = runCatching { cm.getNetworkCapabilities(cm.activeNetwork) }.getOrNull()
        val net = when {
            caps == null -> "none"
            caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
            caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR) -> "cell"
            caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET) -> "eth"
            else -> "other"
        }
        val s = Player.state.value
        val bt = runCatching {
            (app.getSystemService(Context.AUDIO_SERVICE) as AudioManager).getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                .firstOrNull { it.type == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP }?.productName?.toString()
        }.getOrNull()
        return JSONObject().put("model", Build.MODEL).put("brand", Build.MANUFACTURER.replaceFirstChar { it.uppercase() }).put("android", Build.VERSION.RELEASE)
            .put("app", dev.xito.player.BuildConfig.VERSION_NAME).put("battery", level).put("charging", plugged).put("net", net)
            .put("bluetooth", bt ?: JSONObject.NULL)
            .put("songs", MediaRepo.audios.value.size).put("videos", MediaRepo.videos.value.size)
            .put("sleepUntil", s.sleepUntil).put("sleepEnd", s.sleepEndOfTrack).put("now", System.currentTimeMillis())
    }

    private fun lyrics(): JSONObject {
        val s = Player.state.value
        val e = s.current ?: return JSONObject().put("lines", JSONArray())
        val r = runBlocking { runCatching { Lyrics.load(app, e, s.duration, true) }.getOrNull() } ?: return JSONObject().put("key", e.key).put("lines", JSONArray())
        return JSONObject().put("key", e.key).put("synced", r.synced).put("source", r.source)
            .put("lines", JSONArray(r.lines.map { l ->
                JSONObject().put("t", l.time).put("x", l.text).apply {
                    // Palabra a palabra (karaoke), si la fuente lo trae: [inicio, fin, texto].
                    l.words?.takeIf { it.isNotEmpty() }?.let { w -> put("w", JSONArray(w.map { JSONArray().put(it.time).put(it.end).put(it.text) })) }
                    if (l.agent == 1) put("r", 1)
                    l.bg?.let { put("bg", it) }
                }
            }))
    }

    /** "Tu resumen" para la web: [days] días atrás (0 = desde siempre). */
    private fun stats(days: Int): JSONObject {
        val st = MusicHistory.stats(if (days <= 0) 0 else System.currentTimeMillis() - days * 86_400_000L)
        val tj = { t: YtMusic.Track -> t.toJson().put("th", t.thumb ?: t.entry().thumb) }
        return JSONObject().put("minutes", st.minutes).put("plays", st.plays).put("songs", st.songs).put("artists", st.artists).put("streak", st.streak)
            .put("hours", JSONArray(st.hours.toList()))
            .put("topSongs", JSONArray(st.topSongs.take(15).map { (t, n) -> tj(t).put("n", n) }))
            .put("topArtists", JSONArray(st.topArtists.take(10).map { a -> JSONObject().put("name", a.name).put("n", a.plays).put("min", a.minutes).put("thumb", a.thumb ?: JSONObject.NULL).put("top", tj(a.top)) }))
            .put("forgotten", JSONArray(MusicHistory.forgotten(12).map(tj)))
    }

    /** Carátula de una canción del móvil, en JPEG. */
    private fun art(index: Int?, id: Long?): ByteArray? {
        val e = index?.let { Player.state.value.queue.getOrNull(it) }?.takeIf { id == null || it.id == id }
            ?: id?.let { i -> MediaRepo.audios.value.firstOrNull { it.id == i } ?: MediaRepo.videos.value.firstOrNull { it.id == i } } ?: return null
        val cr = app.contentResolver
        if (e.albumId > 0) runCatching { cr.openInputStream(ContentUris.withAppendedId(Uri.parse("content://media/external/audio/albumart"), e.albumId))?.use { return it.readBytes() } }
        if (Build.VERSION.SDK_INT >= 29 && e.uri.scheme == "content") runCatching {
            val bmp = cr.loadThumbnail(e.uri, Size(512, 512), null)
            return ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.JPEG, 88, it) }.toByteArray()
        }
        return null
    }
}

/** Mantiene vivo el control remoto web con una notificación (con botón para apagarlo). */
class WebRemoteService : android.app.Service() {
    private var wake: android.os.PowerManager.WakeLock? = null
    private var wifi: android.net.wifi.WifiManager.WifiLock? = null

    override fun onBind(intent: android.content.Intent?): android.os.IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(android.app.NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(android.app.NotificationChannel(CHANNEL, dev.xito.player.data.I18n.L("Control remoto web"), android.app.NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
        val stop = android.app.PendingIntent.getService(this, 31, android.content.Intent(this, WebRemoteService::class.java).setAction(STOP), android.app.PendingIntent.FLAG_IMMUTABLE)
        val open = android.app.PendingIntent.getActivity(this, 32, android.content.Intent(this, dev.xito.player.MainActivity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP), android.app.PendingIntent.FLAG_IMMUTABLE)
        val n = androidx.core.app.NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(dev.xito.player.R.drawable.ic_notification)
            .setContentTitle(dev.xito.player.data.I18n.L("Control remoto web activo"))
            .setContentText(WebRemote.url() ?: dev.xito.player.data.I18n.L("Esperando una red Wi-Fi"))
            .setContentIntent(open).setOngoing(true).setSilent(true)
            .addAction(0, dev.xito.player.data.I18n.L("Apagar"), stop)
            .build()
        runCatching {
            androidx.core.app.ServiceCompat.startForeground(this, ID, n, if (Build.VERSION.SDK_INT >= 29) android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else 0)
        }.onFailure { stopSelf(); return }
        // Que el móvil siga contestando con la pantalla apagada.
        wake = runCatching { (getSystemService(POWER_SERVICE) as android.os.PowerManager).newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "ZeroPlayer:WebRemote").apply { setReferenceCounted(false); acquire(6 * 3600_000L) } }.getOrNull()
        @Suppress("DEPRECATION")
        wifi = runCatching { (applicationContext.getSystemService(WIFI_SERVICE) as android.net.wifi.WifiManager).createWifiLock(android.net.wifi.WifiManager.WIFI_MODE_FULL_HIGH_PERF, "ZeroPlayer:WebRemote").apply { setReferenceCounted(false); acquire() } }.getOrNull()
    }

    override fun onStartCommand(intent: android.content.Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) { WebRemote.stopAll(); stopSelf() }
        return START_STICKY
    }

    override fun onDestroy() {
        runCatching { wake?.release() }; runCatching { wifi?.release() }
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "web_remote"
        private const val ID = 8642
        private const val STOP = "dev.xito.player.WEB_REMOTE_STOP"
    }
}

/**
 * Cada 15 minutos (aunque la app esté cerrada): vuelve a encender el mando por internet si estaba encendido y Android
 * lo cerró, o si alguien lo pidió desde la web (botón «Encender desde aquí»).
 */
class WebRemoteWorker(context: Context, params: androidx.work.WorkerParameters) : androidx.work.Worker(context, params) {
    override fun doWork(): Result {
        val ctx = applicationContext
        if (WebRemote.cloudRunning) return Result.success()
        val want = WebRemote.cloudAutoStart || (WebRemote.allowWake && WebRemote.wakeRequested())
        if (!want) return Result.success()
        val ok = runCatching { WebRemote.startCloud(ctx) }.isSuccess && WebRemote.cloudRunning
        // Si Android no deja arrancar desde segundo plano, se avisa para encenderlo con un toque.
        if (!ok || !WebRemote.status.value.cloud) WebRemote.askToStart(ctx)
        return Result.success()
    }

    companion object {
        private const val WORK = "web_remote_wake"
        fun schedule(context: Context) {
            val req = androidx.work.PeriodicWorkRequestBuilder<WebRemoteWorker>(15, java.util.concurrent.TimeUnit.MINUTES)
                .setConstraints(androidx.work.Constraints.Builder().setRequiredNetworkType(androidx.work.NetworkType.CONNECTED).build()).build()
            runCatching { androidx.work.WorkManager.getInstance(context).enqueueUniquePeriodicWork(WORK, androidx.work.ExistingPeriodicWorkPolicy.KEEP, req) }
        }
    }
}

/** Al encender el móvil: si el mando por internet estaba encendido, vuelve a encenderse. */
class WebRemoteBoot : android.content.BroadcastReceiver() {
    override fun onReceive(context: Context, intent: android.content.Intent) {
        if (intent.action != android.content.Intent.ACTION_BOOT_COMPLETED && intent.action != android.content.Intent.ACTION_MY_PACKAGE_REPLACED) return
        if (WebRemote.cloudAutoStart) runCatching { WebRemote.startCloud(context) }
    }
}

/** Botones «Aceptar» / «Rechazar» de la notificación de un navegador nuevo. */
class WebPairReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(context: Context, intent: android.content.Intent) {
        val pid = intent.getStringExtra("pid") ?: return
        WebRemote.decidePair(pid, intent.getBooleanExtra("ok", false))
    }
}
