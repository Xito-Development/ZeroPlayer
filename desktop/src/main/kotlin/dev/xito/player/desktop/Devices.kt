package dev.xito.player.desktop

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
 * Tus dispositivos (2.26), como en el móvil: pasar la música (la cola entera y por dónde iba) entre los dispositivos
 * que has vinculado con un código. El otro dispositivo SIEMPRE tiene que aceptarlo.
 */
object Devices {
    data class Peer(val peer: String, val name: String, val dev: String, val np: JSONObject?) {
        val playing get() = np?.optBoolean("playing") == true
        val title: String get() = np?.optString("t").orEmpty()
        val artist: String get() = np?.optString("a").orEmpty()
        val canSend get() = np?.optBoolean("can") == true
    }
    data class Ask(val kind: String, val peer: String, val name: String, val title: String, val payload: JSONObject?, val at: Long = System.currentTimeMillis())

    val peers = MutableStateFlow<List<Peer>>(emptyList())
    val connected = MutableStateFlow(false)
    val ask = MutableStateFlow<Ask?>(null)
    val offer = MutableStateFlow<Peer?>(null)
    val open = MutableStateFlow(false)
    val pairCode = MutableStateFlow<String?>(null)
    val pairStatus = MutableStateFlow("")
    val waiting = MutableStateFlow<String?>(null)
    val linkedFlow = MutableStateFlow(false)
    /** Aviso de Windows (título, texto) cuando la ventana está escondida. */
    val trayMsg = kotlinx.coroutines.flow.MutableSharedFlow<Pair<String, String>>(extraBufferCapacity = 2)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var room: Rooms.Room? = null
    private var pairRoom: Rooms.Room? = null
    @Volatile var foreground = true
    private var offeredFor = ""
    private var started = false

    val key: String? get() = Rooms.get("linkKey")?.takeIf { Regex("[0-9a-f]{64}").matches(it) }
    val linked: Boolean get() = key != null

    private fun notice(s: String) { Engine.notices.tryEmit(s) }
    private fun onMain(block: () -> Unit) { scope.launch(Dispatchers.Main) { runCatching(block).onFailure { it.printStackTrace() } } }
    private fun send(peer: String, d: JSONObject) = scope.launch(Dispatchers.IO) { room?.to(peer, d) }

    fun start() {
        if (started) return
        started = true
        linkedFlow.value = linked
        scope.launch {
            var lastNp = ""
            while (true) {
                delay(1500)
                linkedFlow.value = linked
                // En el ordenador se queda conectado mientras la app está abierta (gasta muy poco).
                if (linked && room == null) connect()
                val np = npJson().toString()
                if (room != null && connected.value && np != lastNp) { if (room?.send(JSONObject().put("type", "np").put("np", JSONObject(np))) == true) lastNp = np }
                if (!connected.value) lastNp = ""
            }
        }
    }

    fun onForeground(on: Boolean) { foreground = on; if (on) { offeredFor = ""; maybeOffer() } }

    private fun npJson(): JSONObject {
        val s = Engine.state.value
        val c = s.current ?: return JSONObject().put("playing", false)
        return JSONObject().put("t", s.title.ifBlank { c.title }.take(120)).put("a", (s.artist ?: c.artist).orEmpty().take(120))
            .put("th", (s.art ?: c.art)?.takeIf { it.startsWith("https://") } ?: JSONObject.NULL)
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
            "msg" -> onData(m.optString("from"), m.optString("name").ifBlank { t("Otro dispositivo", "Another device") }, m.optJSONObject("data") ?: return)
        }
    }

    private fun maybeOffer() {
        if (!foreground || Engine.state.value.playing || Jam.ui.value != null) return
        val p = peers.value.firstOrNull { it.playing && it.canSend } ?: return
        val k = p.peer + p.title
        if (k == offeredFor) return
        offeredFor = k
        offer.value = p
    }

    fun pull(p: Peer) {
        offer.value = null
        if (!connected.value) { notice(t("Sin conexión con tus dispositivos", "Not connected to your devices")); return }
        send(p.peer, JSONObject().put("t", "pull"))
        waiting.value = p.peer
        notice(t("Acepta en {0} para pasar la música aquí", "Accept on {0} to move the music here").replace("{0}", p.name))
        scope.launch { delay(60_000); if (waiting.value == p.peer) waiting.value = null }
    }

    fun push(p: Peer) {
        val pl = payload() ?: run { notice(t("Lo que suena es de este ordenador y no se puede pasar a otro dispositivo", "What's playing is on this computer and can't be moved to another device")); return }
        send(p.peer, JSONObject().put("t", "push").put("title", Engine.state.value.title).put("music", pl))
        waiting.value = p.peer
        notice(t("Acepta en {0} para pasarle la música", "Accept on {0} to send it the music").replace("{0}", p.name))
        scope.launch { delay(60_000); if (waiting.value == p.peer) waiting.value = null }
    }

    private fun payload(): JSONObject? {
        val s = Engine.state.value
        val cur = s.current ?: return null
        if (Rooms.wire(cur) == null) return null
        val q = Engine.queue.value
        val i = Engine.currentIndex.coerceIn(0, (q.size - 1).coerceAtLeast(0))
        val before = q.take(i).mapNotNull { Rooms.wire(it) }.takeLast(20)
        val after = q.drop(i).take(200).mapNotNull { Rooms.wire(it) }
        return JSONObject().put("q", JSONArray(before + after)).put("i", before.size)
            .put("pos", s.time).put("playing", s.playing).put("sent", System.currentTimeMillis())
    }

    private fun onData(from: String, name: String, d: JSONObject) {
        when (d.optString("t")) {
            "pull" -> {
                if (Engine.state.value.current == null) { send(from, JSONObject().put("t", "no").put("why", "empty")); return }
                askUser(Ask("pull", from, name, Engine.state.value.title, null))
            }
            "push" -> askUser(Ask("push", from, name, d.optString("title"), d.optJSONObject("music")))
            "take" -> {
                if (waiting.value != from) return
                waiting.value = null
                d.optJSONObject("music")?.let { playHere(it) }
                notice(t("Música pasada desde {0}", "Music moved from {0}").replace("{0}", name))
            }
            "took" -> {
                if (waiting.value != from) return
                waiting.value = null
                onMain { if (Engine.state.value.playing) Engine.toggle() }
                notice(t("Ahora suena en {0}", "Now playing on {0}").replace("{0}", name))
            }
            "no" -> {
                if (waiting.value != from) return
                waiting.value = null
                notice(if (d.optString("why") == "empty") t("En {0} no suena nada", "Nothing is playing on {0}").replace("{0}", name) else t("{0} no lo ha aceptado", "{0} didn't accept").replace("{0}", name))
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
            Engine.playAt(items, i, pos)
        }
    }

    private fun askUser(a: Ask) {
        ask.value = a
        // Si la ventana está escondida (en la bandeja), también un aviso de Windows.
        if (!foreground) {
            val title = when (a.kind) {
                "pull" -> t("¿Pasar la música a {0}?", "Move the music to {0}?")
                "push" -> t("¿Recibir la música de {0}?", "Receive the music from {0}?")
                else -> t("¿Vincular {0}?", "Link {0}?")
            }.replace("{0}", a.name)
            trayMsg.tryEmit(title to t("Abre ZeroPlayer para aceptarlo o rechazarlo", "Open ZeroPlayer to accept or decline"))
        }
        scope.launch { delay(60_000); if (ask.value?.at == a.at) { if (a.kind == "pair") decidePair(a.at, false) else decide(a.at, false) } }
    }

    fun decide(at: Long, ok: Boolean) {
        val a = ask.value?.takeIf { it.at == at } ?: return
        ask.value = null
        if (!ok) { send(a.peer, JSONObject().put("t", "no")); return }
        when (a.kind) {
            "pull" -> {
                val pl = payload()
                if (pl == null) { send(a.peer, JSONObject().put("t", "no").put("why", "empty")); notice(t("Lo que suena es de este ordenador y no se puede pasar a otro dispositivo", "What's playing is on this computer and can't be moved to another device")); return }
                send(a.peer, JSONObject().put("t", "take").put("music", pl))
                if (Engine.state.value.playing) Engine.toggle()
                notice(t("Ahora suena en {0}", "Now playing on {0}").replace("{0}", a.name))
            }
            "push" -> { a.payload?.let { playHere(it) }; send(a.peer, JSONObject().put("t", "took")) }
        }
    }

    // ------------------------------------------------------------------ Vincular

    fun startPairing() {
        stopPairing()
        val code = String.format("%06d", SecureRandom().nextInt(1_000_000))
        pairCode.value = code
        pairStatus.value = ""
        pairRoom = Rooms.Room("pair", code, null, true, { m ->
            if (m.optString("type") != "msg") return@Room
            val d = m.optJSONObject("data") ?: return@Room
            if (d.optString("t") == "pairreq") askUser(Ask("pair", m.optString("from"), m.optString("name").ifBlank { t("Otro dispositivo", "Another device") }, "", null))
        }) { st -> if (st == Rooms.TAKEN) onMain { startPairing() } }.start()
    }

    fun stopPairing() { val r = pairRoom; pairRoom = null; pairCode.value = null; scope.launch(Dispatchers.IO) { r?.stop() } }

    fun decidePair(at: Long, ok: Boolean) {
        val a = ask.value?.takeIf { it.at == at && it.kind == "pair" } ?: return
        ask.value = null
        val r = pairRoom
        scope.launch(Dispatchers.IO) {
            if (!ok) { r?.to(a.peer, JSONObject().put("t", "pairno")); return@launch }
            val k = key ?: Rooms.hex(32).also { Rooms.put("linkKey", it) }
            r?.to(a.peer, JSONObject().put("t", "pairok").put("key", k).put("name", Rooms.deviceName))
            notice(t("{0} vinculado", "{0} linked").replace("{0}", a.name))
            linkedFlow.value = true
            delay(1500); stopPairing(); disconnect()
        }
    }

    fun enterCode(code: String) {
        val c = code.filter { it.isDigit() }
        if (c.length != 6) { pairStatus.value = t("Son 6 cifras", "It's 6 digits"); return }
        pairStatus.value = t("Conectando…", "Connecting…")
        var host: String? = null
        var done = false
        var r: Rooms.Room? = null
        r = Rooms.Room("pair", c, null, false, { m ->
            when (m.optString("type")) {
                "welcome" -> {
                    host = m.optJSONArray("peers")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) }.firstOrNull { it.optBoolean("host") }?.optString("peer") }
                    if (host == null) { pairStatus.value = t("No hay ningún dispositivo con ese código", "There's no device with that code"); r?.stop(); return@Room }
                    r?.to(host!!, JSONObject().put("t", "pairreq"))
                    pairStatus.value = t("Acepta en el otro dispositivo", "Accept on the other device")
                }
                "msg" -> {
                    val d = m.optJSONObject("data") ?: return@Room
                    when (d.optString("t")) {
                        "pairok" -> {
                            done = true
                            val k = d.optString("key")
                            if (Regex("[0-9a-f]{64}").matches(k)) {
                                Rooms.put("linkKey", k); linkedFlow.value = true
                                pairStatus.value = t("Vinculado con {0}", "Linked with {0}").replace("{0}", d.optString("name").ifBlank { m.optString("name") })
                                disconnect()
                            }
                            r?.stop()
                        }
                        "pairno" -> { done = true; pairStatus.value = t("No lo han aceptado", "They didn't accept"); r?.stop() }
                    }
                }
                "leave" -> if (m.optString("peer") == host && !done) { pairStatus.value = t("El otro dispositivo ha cerrado el código", "The other device closed the code"); r?.stop() }
            }
        }) { st -> if (st == Rooms.NONE) pairStatus.value = t("No hay ningún dispositivo con ese código", "There's no device with that code") }.start()
        scope.launch { delay(3 * 60_000L); r?.stop() }
    }

    fun unlink() { Rooms.put("linkKey", ""); linkedFlow.value = false; disconnect(); offer.value = null }
}
