package dev.xito.player.tv

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.os.Handler
import android.os.Looper
import dev.xito.player.BuildConfig
import dev.xito.player.data.MediaEntry
import dev.xito.player.data.Prefs
import dev.xito.player.features.TvLink
import dev.xito.player.playback.Player
import dev.xito.player.transfer.MiniHttp
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.net.NetworkInterface

/**
 * Lo que convierte la tele en receptor: el móvil la encuentra en la wifi (se anuncia como «_zeroplayer._tcp») y le
 * manda qué reproducir. La tele lo abre con su propio motor de VLC, en la calidad original.
 *
 * Seguridad: la primera vez que un móvil envía algo, la tele pregunta si se le deja (se puede quitar en Ajustes);
 * solo se atienden direcciones de la red de casa.
 */
object TvReceiver {
    data class Ask(val id: String, val name: String, val answer: CompletableDeferred<Boolean>)

    private lateinit var app: Context
    private val http = MiniHttp("zp-tv", ::handle)
    private var nsdListener: NsdManager.RegistrationListener? = null
    private val main = Handler(Looper.getMainLooper())

    val running = MutableStateFlow(false)
    /** Dirección de la tele en la wifi (se enseña en la pantalla de inicio). */
    val address = MutableStateFlow<String?>(null)
    /** Un móvil nuevo pide permiso para enviar. */
    val ask = MutableStateFlow<Ask?>(null)
    /** Nombre del móvil que está mandando ahora. */
    val sender = MutableStateFlow<String?>(null)
    /** Abrir el reproductor (ha llegado algo del móvil). */
    val openPlayer = MutableSharedFlow<Unit>(extraBufferCapacity = 2)
    @Volatile var foreground = false
    @Volatile private var sid = ""
    /** «Siguiente» o «anterior» pulsado en el mando mientras manda un móvil: se le pasa en el próximo estado. */
    @Volatile private var pendingReq: String? = null
    /** Ha llegado algo con la app cerrada y Android no ha dejado abrirla: al abrirla, se enseña el reproductor. */
    @Volatile var pendingShow = false
    private var registeredAt = 0L
    private var netWatch: android.net.ConnectivityManager.NetworkCallback? = null

    /** Android (10 o más) solo deja que la app se abra sola si tiene el permiso de «mostrar sobre otras apps». */
    fun canOpenItself(): Boolean = Build.VERSION.SDK_INT < 29 || runCatching { android.provider.Settings.canDrawOverlays(app) }.getOrDefault(false)

    val name: String
        get() = Prefs.getString("tvName")?.ifBlank { null } ?: runCatching {
            android.provider.Settings.Global.getString(app.contentResolver, "device_name")
        }.getOrNull()?.ifBlank { null } ?: Build.MODEL

    var askNew: Boolean
        get() = Prefs.getString("tvAsk") != "0"
        set(v) = Prefs.putString("tvAsk", if (v) "1" else "0")

    /** Recibir aunque la app esté cerrada (se enciende al arrancar la tele). */
    var always: Boolean
        get() = Prefs.getString("tvAlways") != "0"
        set(v) = Prefs.putString("tvAlways", if (v) "1" else "0")

    private fun trusted(): Map<String, String> = Prefs.getString("tvTrusted")?.split('\n')?.mapNotNull { l ->
        l.split('|', limit = 2).takeIf { it.size == 2 && it[0].length == 32 }?.let { it[0] to it[1] }
    }?.toMap().orEmpty()

    fun trustedNames(): List<String> = trusted().values.toList()

    private fun trust(id: String, name: String) {
        val m = trusted().toMutableMap(); m[id] = name.take(60).replace('\n', ' ').replace('|', ' ')
        Prefs.putString("tvTrusted", m.entries.toList().takeLast(20).joinToString("\n") { "${it.key}|${it.value}" })
    }

    fun forgetAll() = Prefs.putString("tvTrusted", "")

    fun start(context: Context) {
        app = context.applicationContext
        watchNetwork()
        if (http.running) {
            // Otra wifi u otra dirección (o hace mucho del último anuncio, que algunas teles pierden al dormir):
            // se vuelve a anunciar para que el móvil la encuentre.
            val ip = localIp()
            if (ip != address.value || System.currentTimeMillis() - registeredAt > 5 * 60_000) { address.value = ip; unregister(); register(http.port) }
            return
        }
        val port = runCatching { http.start(TvLink.PORT) }.getOrNull() ?: return
        running.value = true
        address.value = localIp()
        register(port)
    }

    /** Al cambiar de red (o volver la wifi tras dormir), la tele se anuncia otra vez. */
    private fun watchNetwork() {
        if (netWatch != null) return
        val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager ?: return
        val cb = object : android.net.ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: android.net.Network) { main.removeCallbacks(restart); main.postDelayed(restart, 2000) }
            override fun onLinkPropertiesChanged(network: android.net.Network, linkProperties: android.net.LinkProperties) { main.removeCallbacks(restart); main.postDelayed(restart, 2000) }
        }
        if (runCatching { cm.registerDefaultNetworkCallback(cb) }.isSuccess) netWatch = cb
    }

    private val restart = Runnable { if (http.running) { val ip = localIp(); if (ip != null && ip != address.value) { address.value = ip; unregister(); register(http.port) } } }

    fun stop() {
        unregister()
        http.stop()
        running.value = false
    }

    /** Al cambiar el nombre de la tele, se vuelve a anunciar con el nuevo. */
    fun rename(newName: String) {
        Prefs.putString("tvName", newName.trim().take(40))
        if (http.running) { unregister(); register(http.port) }
    }

    private fun register(port: Int) {
        val m = app.getSystemService(Context.NSD_SERVICE) as? NsdManager ?: return
        val info = NsdServiceInfo().apply { serviceName = name; serviceType = TvLink.SERVICE; setPort(port) }
        registeredAt = System.currentTimeMillis()
        val l = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(serviceInfo: NsdServiceInfo) {}
            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                // Se reintenta una vez al rato (pasa al arrancar la tele, antes de tener wifi).
                main.postDelayed({ if (nsdListener === this && http.running) { nsdListener = null; register(http.port) } }, 5000)
            }
            override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) {}
            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
        }
        nsdListener = l
        runCatching { m.registerService(info, NsdManager.PROTOCOL_DNS_SD, l) }
    }

    private fun unregister() {
        val l = nsdListener ?: return
        nsdListener = null
        runCatching { (app.getSystemService(Context.NSD_SERVICE) as NsdManager).unregisterService(l) }
    }

    private fun localIp(): String? = runCatching {
        NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList() }
            .firstOrNull { it is java.net.Inet4Address && it.isSiteLocalAddress }?.hostAddress
    }.getOrNull()

    // ------------------------------------------------------------------ Peticiones del móvil

    private fun json(o: JSONObject, status: Int = 200) = MiniHttp.Resp.json(o.toString(), status)

    private fun handle(r: MiniHttp.Req): MiniHttp.Resp {
        if (r.path == "/zp/info") return json(JSONObject().put("app", "ZeroPlayer TV").put("name", name).put("version", BuildConfig.VERSION_NAME))
        val id = r.header("x-zp-id")?.takeIf { Regex("[0-9a-f]{32}").matches(it) } ?: return json(JSONObject().put("error", "id"), 400)
        val who = runCatching { java.net.URLDecoder.decode(r.header("x-zp-name").orEmpty(), "UTF-8") }.getOrDefault("").ifBlank { "Móvil" }.take(60)
        allowed(id, who)?.let { return it }
        return when (r.path) {
            "/zp/play" -> if (r.method == "POST") play(r, who) else json(JSONObject(), 400)
            "/zp/cmd" -> if (r.method == "POST") cmd(r) else json(JSONObject(), 400)
            "/zp/status" -> status()
            else -> json(JSONObject().put("error", "path"), 404)
        }
    }

    /** null si este móvil puede mandar; si no, la respuesta que hay que darle. */
    private fun allowed(id: String, who: String): MiniHttp.Resp? {
        if (id in trusted()) return null
        if (!askNew) { trust(id, who); return null }
        // Hay que preguntar en la tele: solo se puede si la app está a la vista.
        if (!foreground) { bringToFront(); return json(JSONObject().put("error", "open"), 401) }
        val q = Ask(id, who, CompletableDeferred())
        synchronized(this) {
            if (ask.value != null) return json(JSONObject().put("error", "busy"), 409)
            ask.value = q
        }
        val ok = try { runBlocking { withTimeoutOrNull(35_000) { q.answer.await() } } == true } finally { ask.value = null }
        if (!ok) return json(JSONObject().put("error", "denied"), 403)
        trust(id, who)
        return null
    }

    private fun play(r: MiniHttp.Req, who: String): MiniHttp.Resp {
        val b = runCatching { JSONObject(r.text) }.getOrNull() ?: return json(JSONObject().put("error", "json"), 400)
        val it = b.optJSONObject("item") ?: return json(JSONObject().put("error", "item"), 400)
        val uri = Uri.parse(it.optString("uri"))
        // Solo direcciones de red (nada de abrir archivos de la propia tele desde fuera).
        if (uri.scheme?.lowercase() !in setOf("http", "https", "rtsp", "rtmp", "udp", "rtp", "mms")) return json(JSONObject().put("error", "uri"), 400)
        it.optJSONObject("headers")?.let { h -> dev.xito.player.data.LiveTv.rememberHeaders(uri.toString(), h.keys().asSequence().associateWith { k -> h.optString(k) }) }
        fun list(n: String) = it.optJSONArray(n)?.let { a -> (0 until a.length()).map { i -> a.optString(i) }.filter { s -> s.startsWith("http") } }.orEmpty()
        val video = it.optBoolean("video", true)
        val entry = MediaEntry.external(uri, it.optString("title").ifBlank { uri.lastPathSegment ?: "" }, video).copy(
            artist = it.optString("artist"), thumb = it.optString("thumb").takeIf { t -> t.startsWith("http") },
            live = it.optBoolean("live"), remoteId = it.optString("remoteId").ifBlank { null },
            alts = list("alts"), subs = list("subs"), epg = it.optString("epg").ifBlank { null },
            duration = it.optLong("duration").coerceAtLeast(0),
        )
        val startAt = b.optLong("startAt").coerceAtLeast(0)
        val asAudio = b.optBoolean("asAudio")
        val mySid = b.optString("sid").take(16)
        sid = mySid
        sender.value = who
        pendingReq = null
        val visible = foreground
        if (!visible) bringToFront()
        val hidden = !visible && !canOpenItself()
        main.post {
            Player.externalQueue = true
            Player.remoteRoute = { c -> pendingReq = c; true }
            // Primero la pantalla del reproductor y después el vídeo: así empieza con la imagen ya lista
            // (antes, a veces se oía pero se veía negro).
            openPlayer.tryEmit(Unit)
            val wait = if (video && !asAudio && visible) 350L else 0L
            main.postDelayed({ if (sid == mySid) Player.playAt(listOf(entry), 0, startAt, asAudio) }, wait)
            if (hidden) {
                pendingShow = true
                runCatching { android.widget.Toast.makeText(app, dev.xito.player.data.I18n.L("{0} te está enviando algo: abre ZeroPlayer TV para verlo", who), android.widget.Toast.LENGTH_LONG).show() }
            }
        }
        return json(JSONObject().put("ok", true).put("hidden", hidden))
    }

    private fun cmd(r: MiniHttp.Req): MiniHttp.Resp {
        val b = runCatching { JSONObject(r.text) }.getOrNull() ?: return json(JSONObject(), 400)
        val v = b.optLong("value")
        main.post {
            when (b.optString("cmd")) {
                "play" -> Player.play()
                "pause" -> Player.pause()
                "toggle" -> Player.toggle()
                "seek" -> Player.seekTo(v)
                "stop" -> { Player.stop(); sender.value = null; Player.remoteRoute = null; Player.externalQueue = false; pendingShow = false }
                "volume" -> runCatching {
                    (app.getSystemService(Context.AUDIO_SERVICE) as AudioManager).adjustStreamVolume(
                        AudioManager.STREAM_MUSIC, if (v > 0) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI,
                    )
                }
            }
        }
        return json(JSONObject().put("ok", true))
    }

    private fun status(): MiniHttp.Resp {
        val s = Player.state.value
        val am = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val vol = runCatching { am.getStreamVolume(AudioManager.STREAM_MUSIC) * 100 / am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }.getOrDefault(-1)
        return json(
            JSONObject().put("sid", if (Player.externalQueue) sid else "")
                .put("playing", s.playing).put("buffering", s.loading).put("position", Player.position.value).put("duration", s.duration)
                .put("ended", s.ended).put("error", s.error).put("errorText", s.errorText ?: "").put("title", s.current?.title ?: "")
                .put("volume", vol).put("fg", foreground).put("req", pendingReq.orEmpty().also { pendingReq = null }),
        )
    }

    /** Trae la app delante para que se vea el vídeo (Android puede no dejarlo si la app está cerrada). */
    private fun bringToFront() {
        runCatching {
            app.startActivity(Intent(app, TvActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT).putExtra("player", true))
        }
    }
}
