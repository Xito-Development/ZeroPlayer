package dev.xito.player.features

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import dev.xito.player.data.I18n
import dev.xito.player.data.Prefs
import dev.xito.player.playback.Player
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom

/**
 * Tus dispositivos (2.26): móviles, teles y ordenadores con ZeroPlayer que has vinculado entre sí (una vez, con un
 * código de 6 cifras que hay que aceptar en el otro). Mientras ZeroPlayer está abierto o sonando, cada uno cuenta a
 * los demás qué suena, y se pueden pasar la música (la cola entera y por dónde iba) de uno a otro. El otro
 * dispositivo SIEMPRE tiene que aceptarlo.
 */
object Devices {
    data class Peer(val peer: String, val name: String, val dev: String, val np: JSONObject?) {
        val playing: Boolean get() = np?.optBoolean("playing") == true
        val title: String get() = np?.optString("t").orEmpty()
        val artist: String get() = np?.optString("a").orEmpty()
        val canSend: Boolean get() = np?.optBoolean("can") == true
    }

    /** Lo que pide otro dispositivo y hay que aceptar o rechazar aquí. */
    data class Ask(val kind: String, val peer: String, val name: String, val title: String, val payload: JSONObject?, val at: Long = System.currentTimeMillis())

    val peers = MutableStateFlow<List<Peer>>(emptyList())
    val connected = MutableStateFlow(false)
    val ask = MutableStateFlow<Ask?>(null)
    /** Oferta al abrir la app: «suena en … ¿pasar aquí?». */
    val offer = MutableStateFlow<Peer?>(null)
    /** Abrir la hoja de dispositivos. */
    val sheet = MutableStateFlow(false)
    /** Vincular: código que enseñamos (y si ya hay alguien pidiendo entrar) o estado al escribir el código de otro. */
    val pairCode = MutableStateFlow<String?>(null)
    val pairStatus = MutableStateFlow("")
    /** Esperando a que el otro acepte (id del dispositivo). */
    val waiting = MutableStateFlow<String?>(null)

    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var room: Rooms.Room? = null
    private var pairRoom: Rooms.Room? = null
    private lateinit var app: Context
    @Volatile private var foreground = false
    private var offeredFor = ""

    val key: String? get() = Prefs.getString("zpLinkKey")?.takeIf { Regex("[0-9a-f]{64}").matches(it) }
    val linked: Boolean get() = key != null

    private fun onMain(block: () -> Unit) { main.post { runCatching(block).onFailure { Diag.e("devices", "main", it) } } }
    private fun notice(t: String) { Player.notices.tryEmit(t) }

    fun init(context: Context) {
        if (::app.isInitialized) return
        app = context.applicationContext
        // Conectado mientras la app está delante o sonando; si no, se suelta al minuto (para no gastar batería).
        scope.launch {
            var lastNp = ""; var idleSince = 0L
            while (true) {
                delay(1500)
                val s = Player.state.value
                val want = linked && (foreground || s.playing)
                if (want) idleSince = 0 else if (idleSince == 0L) idleSince = System.currentTimeMillis()
                if (want && room == null) connect()
                if (!want && room != null && System.currentTimeMillis() - idleSince > 60_000) disconnect()
                val np = npJson().toString()
                if (room != null && np != lastNp && connected.value) { if (room?.send(JSONObject().put("type", "np").put("np", JSONObject(np))) == true) lastNp = np }
                if (!connected.value) lastNp = ""
            }
        }
    }

    fun onForeground(on: Boolean) {
        foreground = on
        if (on) offeredFor = "" // al volver a la app se puede ofrecer otra vez
    }

    private fun npJson(): JSONObject {
        val s = Player.state.value
        val c = s.current ?: return JSONObject().put("playing", false)
        return JSONObject().put("t", c.title.take(120)).put("a", c.artist.take(120))
            .put("th", c.thumb?.takeIf { it.startsWith("https://") } ?: JSONObject.NULL)
            .put("playing", s.playing).put("can", Rooms.wire(c) != null)
    }

    private fun connect() {
        val k = key ?: return
        room = Rooms.Room("link", null, k, false, ::onMessage) { st -> connected.value = st == Rooms.OPEN; if (st != Rooms.OPEN) peers.value = emptyList() }.start()
    }

    private fun disconnect() { room?.stop(); room = null; connected.value = false; peers.value = emptyList() }

    private fun onMessage(m: JSONObject) {
        when (m.optString("type")) {
            "welcome" -> {
                val a = m.optJSONArray("peers") ?: JSONArray()
                peers.value = (0 until a.length()).mapNotNull { a.optJSONObject(it) }.filter { it.optString("peer") != Rooms.peer }
                    .map { Peer(it.optString("peer"), it.optString("name"), it.optString("dev"), it.optJSONObject("np")) }
                maybeOffer()
            }
            "join" -> { val p = Peer(m.optString("peer"), m.optString("name"), m.optString("dev"), null); peers.update { l -> l.filter { it.peer != p.peer } + p } }
            "leave" -> { val id = m.optString("peer"); peers.update { l -> l.filter { it.peer != id } }; if (offer.value?.peer == id) offer.value = null }
            "np" -> {
                val p = Peer(m.optString("peer"), m.optString("name"), m.optString("dev"), m.optJSONObject("np"))
                peers.update { l -> l.filter { it.peer != p.peer } + p }
                if (offer.value?.peer == p.peer && !p.playing) offer.value = null
                maybeOffer()
            }
            "msg" -> onData(m.optString("from"), m.optString("name").ifBlank { I18n.L("Otro dispositivo") }, m.optJSONObject("data") ?: return)
        }
    }

    /** Al abrir la app sin nada sonando: si otro de tus dispositivos está sonando, se ofrece pasar la música aquí. */
    private fun maybeOffer() {
        if (!foreground || Player.state.value.playing || Jam.ui.value != null) return
        val p = peers.value.firstOrNull { it.playing && it.canSend } ?: return
        val k = p.peer + p.title
        if (k == offeredFor) return
        offeredFor = k
        offer.value = p
    }

    // ------------------------------------------------------------------ Pasar la música

    /** Pedir a [p] que nos pase su música (él tiene que aceptar). */
    fun pull(p: Peer) {
        offer.value = null
        if (room?.to(p.peer, JSONObject().put("t", "pull")) != true) { notice(I18n.L("Sin conexión con tus dispositivos")); return }
        waiting.value = p.peer
        notice(I18n.L("Acepta en {0} para pasar la música aquí", p.name))
        main.postDelayed({ if (waiting.value == p.peer) waiting.value = null }, 60_000)
    }

    /** Mandar lo que suena aquí a [p] (él tiene que aceptar). */
    fun push(p: Peer) {
        val pl = payload() ?: run { notice(I18n.L("Lo que suena es de este móvil y no se puede pasar a otro dispositivo")); return }
        if (room?.to(p.peer, JSONObject().put("t", "push").put("title", Player.state.value.current?.title.orEmpty()).put("music", pl)) != true) { notice(I18n.L("Sin conexión con tus dispositivos")); return }
        waiting.value = p.peer
        notice(I18n.L("Acepta en {0} para pasarle la música", p.name))
        main.postDelayed({ if (waiting.value == p.peer) waiting.value = null }, 60_000)
    }

    /** La cola desde la canción que suena, y por dónde va. null si lo que suena no se puede mandar. */
    private fun payload(): JSONObject? {
        val s = Player.state.value
        val cur = s.current ?: return null
        if (Rooms.wire(cur) == null) return null
        val before = s.queue.take(s.index).mapNotNull { Rooms.wire(it) }.takeLast(20)
        val after = s.queue.drop(s.index).take(200).mapNotNull { Rooms.wire(it) }
        return JSONObject().put("q", JSONArray(before + after)).put("i", before.size)
            .put("pos", Player.position.value).put("playing", s.playing).put("sent", System.currentTimeMillis())
    }

    private fun onData(from: String, name: String, d: JSONObject) {
        when (d.optString("t")) {
            // Otro quiere llevarse nuestra música: hay que aceptarlo aquí.
            "pull" -> {
                if (Player.state.value.current == null) { room?.to(from, JSONObject().put("t", "no").put("why", "empty")); return }
                askUser(Ask("pull", from, name, Player.state.value.current?.title.orEmpty(), null))
            }
            // Otro nos quiere pasar su música: hay que aceptarlo aquí.
            "push" -> askUser(Ask("push", from, name, d.optString("title"), d.optJSONObject("music")))
            // Nos manda su música (después de aceptar nosotros el «pull» en él).
            "take" -> {
                if (waiting.value != from) return
                waiting.value = null
                d.optJSONObject("music")?.let { playHere(it) }
                notice(I18n.L("Música pasada desde {0}", name))
            }
            "took" -> {
                if (waiting.value != from) return
                waiting.value = null
                onMain { Player.pause() }
                notice(I18n.L("Ahora suena en {0}", name))
            }
            "no" -> {
                if (waiting.value != from) return
                waiting.value = null
                notice(if (d.optString("why") == "empty") I18n.L("En {0} no suena nada", name) else I18n.L("{0} no lo ha aceptado", name))
            }
        }
    }

    private fun playHere(music: JSONObject) {
        val a = music.optJSONArray("q") ?: return
        val items = (0 until a.length()).mapNotNull { Rooms.unwire(a.optJSONObject(it)) }
        if (items.isEmpty()) return
        val i = music.optInt("i").coerceIn(0, items.lastIndex)
        val travel = (System.currentTimeMillis() - music.optLong("sent")).coerceIn(0, 10_000)
        val pos = music.optLong("pos") + if (music.optBoolean("playing")) travel else 0
        onMain {
            if (Jam.ui.value?.follow == true) Jam.setFollow(false)
            Player.playAt(items, i, pos)
        }
    }

    private fun askUser(a: Ask) {
        ask.value = a
        if (!::app.isInitialized) return
        val title = if (a.kind == "pull") I18n.L("¿Pasar la música a {0}?", a.name) else I18n.L("¿Recibir la música de {0}?", a.name)
        val text = if (a.kind == "pull") I18n.L("{0} quiere seguir escuchando «{1}» y la cola. Aquí se pausará.", a.name, a.title)
            else I18n.L("«{0}» y la cola seguirán sonando aquí.", a.title)
        val nm = app.getSystemService(android.app.NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(android.app.NotificationChannel("zp_devices", I18n.L("Tus dispositivos"), android.app.NotificationManager.IMPORTANCE_HIGH))
        fun act(ok: Boolean) = android.app.PendingIntent.getBroadcast(app, 8650 + if (ok) 1 else 0,
            android.content.Intent(app, DevicesReceiver::class.java).putExtra("at", a.at).putExtra("ok", ok), android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT)
        val open = android.app.PendingIntent.getActivity(app, 8652, android.content.Intent(app, dev.xito.player.MainActivity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP), android.app.PendingIntent.FLAG_IMMUTABLE)
        runCatching {
            nm.notify(8650, androidx.core.app.NotificationCompat.Builder(app, "zp_devices").setSmallIcon(dev.xito.player.R.drawable.ic_notification)
                .setContentTitle(title).setContentText(text).setStyle(androidx.core.app.NotificationCompat.BigTextStyle().bigText(text))
                .setPriority(androidx.core.app.NotificationCompat.PRIORITY_HIGH).setTimeoutAfter(60_000L)
                .setContentIntent(open).setAutoCancel(true)
                .addAction(0, if (a.kind == "pull") I18n.L("Pasar") else I18n.L("Aceptar"), act(true))
                .addAction(0, I18n.L("Rechazar"), act(false)).build())
        }
        main.postDelayed({ if (ask.value?.at == a.at) decide(a.at, false) }, 60_000)
    }

    /** Respuesta a lo que pide otro dispositivo (desde la app o desde la notificación). */
    fun decide(at: Long, ok: Boolean) {
        val a = ask.value?.takeIf { it.at == at } ?: return
        ask.value = null
        if (::app.isInitialized) runCatching { app.getSystemService(android.app.NotificationManager::class.java).cancel(8650) }
        if (!ok) { room?.to(a.peer, JSONObject().put("t", "no")); return }
        when (a.kind) {
            "pull" -> onMain {
                val pl = payload()
                if (pl == null) { room?.to(a.peer, JSONObject().put("t", "no").put("why", "empty")); notice(I18n.L("Lo que suena es de este móvil y no se puede pasar a otro dispositivo")); return@onMain }
                room?.to(a.peer, JSONObject().put("t", "take").put("music", pl))
                Player.pause()
                notice(I18n.L("Ahora suena en {0}", a.name))
            }
            "push" -> {
                a.payload?.let { playHere(it) }
                room?.to(a.peer, JSONObject().put("t", "took"))
            }
        }
    }

    // ------------------------------------------------------------------ Vincular

    /** Enseñar un código para que otro dispositivo se vincule con este (hay que aceptarlo aquí). */
    fun startPairing() {
        stopPairing()
        val code = String.format("%06d", SecureRandom().nextInt(1_000_000))
        pairCode.value = code
        pairStatus.value = ""
        pairRoom = Rooms.Room("pair", code, null, true, { m ->
            if (m.optString("type") != "msg") return@Room
            val d = m.optJSONObject("data") ?: return@Room
            if (d.optString("t") == "pairreq") askUser(Ask("pair", m.optString("from"), m.optString("name").ifBlank { I18n.L("Otro dispositivo") }, "", null))
        }) { st -> if (st == Rooms.TAKEN) onMain { startPairing() } }.start()
    }

    fun stopPairing() { pairRoom?.stop(); pairRoom = null; pairCode.value = null }

    /** Aceptar o rechazar a quien se quiere vincular con nuestro código. */
    fun decidePair(at: Long, ok: Boolean) {
        val a = ask.value?.takeIf { it.at == at && it.kind == "pair" } ?: return
        ask.value = null
        if (::app.isInitialized) runCatching { app.getSystemService(android.app.NotificationManager::class.java).cancel(8650) }
        if (!ok) { pairRoom?.to(a.peer, JSONObject().put("t", "pairno")); return }
        val k = key ?: Rooms.hex(32).also { Prefs.putString("zpLinkKey", it) }
        pairRoom?.to(a.peer, JSONObject().put("t", "pairok").put("key", k).put("name", Rooms.deviceName))
        notice(I18n.L("{0} vinculado", a.name))
        main.postDelayed({ stopPairing() }, 1500)
        disconnect() // se vuelve a conectar sola con la clave (por si era nueva)
    }

    /** Escribir el código que enseña otro dispositivo. */
    fun enterCode(code: String) {
        val c = code.filter { it.isDigit() }
        if (c.length != 6) { pairStatus.value = I18n.L("Son 6 cifras"); return }
        pairStatus.value = I18n.L("Conectando…")
        var host: String? = null
        var done = false
        var r: Rooms.Room? = null
        r = Rooms.Room("pair", c, null, false, { m ->
            when (m.optString("type")) {
                "welcome" -> {
                    host = m.optJSONArray("peers")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) }.firstOrNull { it.optBoolean("host") }?.optString("peer") }
                    if (host == null) { pairStatus.value = I18n.L("No hay ningún dispositivo con ese código"); r?.stop(); return@Room }
                    r?.to(host!!, JSONObject().put("t", "pairreq"))
                    pairStatus.value = I18n.L("Acepta en el otro dispositivo")
                }
                "msg" -> {
                    val d = m.optJSONObject("data") ?: return@Room
                    when (d.optString("t")) {
                        "pairok" -> {
                            done = true
                            val k = d.optString("key")
                            if (Regex("[0-9a-f]{64}").matches(k)) {
                                Prefs.putString("zpLinkKey", k)
                                pairStatus.value = I18n.L("Vinculado con {0}", d.optString("name").ifBlank { m.optString("name") })
                                disconnect()
                            }
                            r?.stop()
                        }
                        "pairno" -> { done = true; pairStatus.value = I18n.L("No lo han aceptado"); r?.stop() }
                    }
                }
                "leave" -> if (m.optString("peer") == host && !done) { pairStatus.value = I18n.L("El otro dispositivo ha cerrado el código"); r?.stop() }
            }
        }) { st -> if (st == Rooms.NONE) pairStatus.value = I18n.L("No hay ningún dispositivo con ese código") }.start()
        main.postDelayed({ r?.stop() }, 3 * 60_000L)
    }

    /** Dejar de estar vinculado (este dispositivo). */
    fun unlink() {
        Prefs.putString("zpLinkKey", "")
        disconnect()
        offer.value = null
    }
}

/** Botones «Aceptar/Rechazar» de la notificación de [Devices]. */
class DevicesReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(context: Context, intent: android.content.Intent) {
        val at = intent.getLongExtra("at", 0)
        val ok = intent.getBooleanExtra("ok", false)
        if (Devices.ask.value?.kind == "pair") Devices.decidePair(at, ok) else Devices.decide(at, ok)
    }
}
