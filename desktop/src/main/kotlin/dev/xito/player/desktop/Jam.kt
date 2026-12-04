package dev.xito.player.desktop

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom

/**
 * Jam (2.26), igual que en el móvil: escuchar en grupo. El anfitrión comparte un código o enlace; los demás ven lo que
 * suena y lo que viene, añaden canciones, controlan (si se deja) y pueden escuchar a la vez en su dispositivo.
 */
object Jam {
    data class Member(val peer: String, val name: String, val dev: String, val host: Boolean)

    data class Ui(
        val code: String,
        val host: Boolean,
        val status: Int = Rooms.CONNECTING,
        val members: List<Member> = emptyList(),
        val hostOnline: Boolean = true,
        val hostName: String = "",
        val queue: List<JSONObject> = emptyList(),
        val playing: Boolean = false,
        val pos: Long = 0,
        val posAt: Long = System.currentTimeMillis(),
        val allowControl: Boolean = true,
        val follow: Boolean = false,
        val ended: Boolean = false,
    ) {
        val now: JSONObject? get() = queue.firstOrNull()
        val link: String get() = "https://zeroplayer.pages.dev/jam/$code"
        fun position(): Long = if (playing) pos + (System.currentTimeMillis() - posAt) else pos
        val canControl: Boolean get() = host || allowControl
    }

    val ui = MutableStateFlow<Ui?>(null)
    val open = MutableStateFlow(false)

    private const val ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var room: Rooms.Room? = null
    private var hostJob: Job? = null
    private val addedBy = HashMap<String, String>()

    private fun notice(s: String) { Engine.notices.tryEmit(s) }
    private fun onMain(block: () -> Unit) { scope.launch(Dispatchers.Main) { runCatching(block).onFailure { it.printStackTrace() } } }

    fun isCode(c: String) = Regex("[$ALPHABET]{6}").matches(c.uppercase())
    fun codeFrom(url: String): String? = Regex("""zeroplayer\.pages\.dev/(?:jam/|web-player/?\?(?:.*&)?jam=)([A-Za-z0-9]{6})""").find(url)?.groupValues?.get(1)?.uppercase()?.takeIf { isCode(it) }

    // ------------------------------------------------------------------ Anfitrión

    fun start() {
        leave()
        val r = SecureRandom()
        val code = (1..6).map { ALPHABET[r.nextInt(ALPHABET.length)] }.joinToString("")
        ui.value = Ui(code = code, host = true, hostName = Rooms.deviceName)
        addedBy.clear()
        room = Rooms.Room("jam", code, null, true, ::onMessage) { st ->
            if (st == Rooms.TAKEN) { onMain { start() }; return@Room }
            ui.update { it?.copy(status = st) }
            if (st == Rooms.OPEN) publish(force = true)
        }.start()
        var lastSig = ""; var lastAt = 0L; var lastPos = 0L
        hostJob = scope.launch {
            while (isActive) {
                delay(700)
                val u = ui.value ?: break
                val s = Engine.state.value
                val q = Engine.queue.value
                val i = Engine.currentIndex
                val sig = q.drop(i).take(80).joinToString("|") { it.key } + "#" + s.playing + "#" + u.allowControl + "#" + s.current?.key
                val now = System.currentTimeMillis()
                val expected = if (s.playing) lastPos + (now - lastAt) else lastPos
                val jumped = kotlin.math.abs(s.time - expected) > 3000
                if (sig != lastSig || jumped || (s.playing && now - lastAt > 15_000)) {
                    if (publish()) { lastSig = sig; lastAt = now; lastPos = s.time }
                }
            }
        }
    }

    private fun stateJson(): JSONObject {
        val s = Engine.state.value
        val q = JSONArray()
        Engine.queue.value.drop(Engine.currentIndex.coerceAtLeast(0)).take(80).forEach { e ->
            val o = Rooms.wire(e) ?: JSONObject().put("t", e.title.take(200)).put("a", e.artist.orEmpty().take(200)).put("loc", true)
            addedBy[e.key]?.let { o.put("by", it) }
            q.put(o)
        }
        return JSONObject().put("q", q).put("playing", s.playing).put("pos", s.time)
            .put("ctl", ui.value?.allowControl ?: true).put("host", Rooms.deviceName)
    }

    private fun publish(force: Boolean = false): Boolean {
        val u = ui.value ?: return false
        if (!u.host) return false
        val st = stateJson()
        ui.update { it?.copy(queue = st.optJSONArray("q").objs(), playing = st.optBoolean("playing"), pos = st.optLong("pos"), posAt = System.currentTimeMillis()) }
        return room?.send(JSONObject().put("type", "state").put("state", st)) == true || force
    }

    fun setAllowControl(on: Boolean) { ui.update { it?.copy(allowControl = on) }; publish(true) }

    private fun hostAdd(o: JSONObject?, by: String) {
        val e = Rooms.unwire(o) ?: return
        onMain {
            val q = Engine.queue.value
            val i = Engine.currentIndex
            if (q.drop(i.coerceAtLeast(0)).any { it.key == e.key }) { notice(t("«{0}» ya está en la cola", "\"{0}\" is already in the queue").replace("{0}", e.title)); publish(true); return@onMain }
            var at = i + 1
            for (k in i + 1..q.lastIndex) if (addedBy.containsKey(q[k].key)) at = k + 1
            addedBy[e.key] = by.take(40)
            if (q.isEmpty() || Engine.state.value.current == null) Engine.playQueue(listOf(e), 0) else Engine.insertAt(at, e)
            notice(t("{0} ha añadido «{1}»", "{0} added \"{1}\"").replace("{0}", by).replace("{1}", e.title))
            publish(true)
        }
    }

    private fun hostControl(d: JSONObject, mine: Boolean = false) {
        if (!mine && ui.value?.allowControl != true) return
        onMain {
            val playing = Engine.state.value.playing
            when (d.optString("cmd")) {
                "toggle" -> Engine.toggle()
                "play" -> if (!playing) Engine.toggle()
                "pause" -> if (playing) Engine.toggle()
                "next" -> Engine.next()
                "prev" -> Engine.previous()
                "seek" -> Engine.seekTo(d.optLong("ms").coerceAtLeast(0))
            }
            scope.launch { delay(400); publish(true) }
        }
    }

    // ------------------------------------------------------------------ Invitado

    fun join(code: String) {
        val c = code.trim().uppercase()
        if (!isCode(c)) { notice(t("Ese código no es válido", "That code isn't valid")); return }
        if (ui.value?.code == c && ui.value?.ended != true) { open.value = true; return }
        leave()
        ui.value = Ui(code = c, host = false)
        room = Rooms.Room("jam", c, null, false, ::onMessage) { st ->
            when (st) {
                Rooms.NONE -> { notice(t("No hay ningún Jam con ese código", "There's no Jam with that code")); onMain { stopFollowing(); ui.value = null; room = null } }
                Rooms.CLOSED -> ui.update { it?.copy(status = st, ended = true) }
                else -> ui.update { it?.copy(status = st) }
            }
        }.start()
        open.value = true
    }

    private val hostPeer: String? get() = ui.value?.members?.firstOrNull { it.host }?.peer

    fun add(item: Item): Boolean {
        val u = ui.value ?: return false
        val w = Rooms.wire(item) ?: run { notice(t("Los archivos de tu ordenador no se pueden añadir al Jam", "Files from your computer can't be added to the Jam")); return false }
        if (u.host) { hostAdd(w, Rooms.deviceName); return true }
        val hp = hostPeer ?: run { notice(t("El anfitrión del Jam no está conectado", "The Jam host isn't connected")); return false }
        val ok = room?.to(hp, JSONObject().put("t", "add").put("track", w)) == true
        notice(if (ok) t("Añadida al Jam", "Added to the Jam") else t("Sin conexión con el Jam", "No connection to the Jam"))
        return ok
    }

    fun control(cmd: String, ms: Long = 0) {
        val u = ui.value ?: return
        if (u.host) { hostControl(JSONObject().put("cmd", cmd).put("ms", ms), mine = true); return }
        if (!u.allowControl) { notice(t("El anfitrión no deja controlar el Jam", "The host doesn't allow controlling the Jam")); return }
        val hp = hostPeer ?: return
        scope.launch(Dispatchers.IO) { room?.to(hp, JSONObject().put("t", "ctl").put("cmd", cmd).put("ms", ms)) }
    }

    fun setFollow(on: Boolean) {
        val u = ui.value ?: return
        if (u.host) return
        ui.update { it?.copy(follow = on) }
        onMain {
            if (on) { Engine.externalQueue = true; Engine.jamRoute = { c -> control(c); true }; applyFollow() }
            else { stopFollowing(); if (Engine.state.value.playing) Engine.toggle() }
        }
    }

    private fun stopFollowing() { if (Engine.jamRoute != null) { Engine.jamRoute = null; Engine.externalQueue = false } }

    private fun applyFollow() {
        val u = ui.value ?: return
        if (!u.follow || u.host) return
        // Escuchando el Jam: siempre como audio.
        val e = Rooms.unwire(u.now)?.let { if (it.video && it.location.contains("youtube.com/watch")) it.copy(video = false, location = it.location.replace("www.youtube.com", "music.youtube.com")) else it }
        val s = Engine.state.value
        if (e == null) { if (s.playing) Engine.toggle(); return }
        val target = u.position()
        if (s.current?.key != e.key) {
            Engine.playAt(listOf(e), 0, target)
            if (!u.playing) scope.launch { delay(1500); if (Engine.state.value.playing) Engine.toggle() }
            return
        }
        if (s.resolving || s.buffering) return
        if (u.playing != s.playing) Engine.toggle()
        if (u.playing && kotlin.math.abs(s.time - target) > 3000) Engine.seekTo(target)
    }

    // ------------------------------------------------------------------ Mensajes

    private fun onMessage(m: JSONObject) {
        when (m.optString("type")) {
            "welcome" -> {
                val peers = m.optJSONArray("peers").objs().map { Member(it.optString("peer"), it.optString("name"), it.optString("dev"), it.optBoolean("host")) }
                val me = Member(Rooms.peer, Rooms.deviceName, "pc", m.optBoolean("host"))
                ui.update { it?.copy(members = listOf(me) + peers.filter { p -> p.peer != Rooms.peer }, hostOnline = m.optBoolean("hostOnline", true)) }
                m.optJSONObject("state")?.let { applyState(it, m.optLong("ageMs")) }
            }
            "join" -> {
                val p = Member(m.optString("peer"), m.optString("name"), m.optString("dev"), m.optBoolean("host"))
                ui.update { u -> u?.copy(members = u.members.filter { it.peer != p.peer } + p, hostOnline = u.hostOnline || p.host) }
                if (ui.value?.host == true) { notice(t("{0} se ha unido al Jam", "{0} joined the Jam").replace("{0}", p.name)); publish(true) }
            }
            "leave" -> {
                val peer = m.optString("peer")
                ui.update { u -> u?.copy(members = u.members.filter { it.peer != peer }, hostOnline = if (m.optBoolean("host")) false else u.hostOnline) }
                if (m.optBoolean("host") && ui.value?.follow == true) onMain { if (Engine.state.value.playing) Engine.toggle() }
            }
            "state" -> m.optJSONObject("state")?.let { applyState(it, 0) }
            "end" -> {
                ui.update { it?.copy(ended = true) }
                if (ui.value?.host == false) { notice(t("El Jam ha terminado", "The Jam has ended")); onMain { if (ui.value?.follow == true && Engine.state.value.playing) Engine.toggle(); stopFollowing() } }
            }
            "msg" -> {
                val d = m.optJSONObject("data") ?: return
                if (ui.value?.host != true) return
                val by = m.optString("name").ifBlank { t("Alguien", "Someone") }
                when (d.optString("t")) {
                    "add" -> hostAdd(d.optJSONObject("track"), by)
                    "ctl" -> hostControl(d)
                    "hi" -> publish(true)
                }
            }
        }
    }

    private fun applyState(st: JSONObject, ageMs: Long) {
        if (ui.value?.host == true) return
        ui.update {
            it?.copy(
                queue = st.optJSONArray("q").objs(), playing = st.optBoolean("playing"),
                pos = st.optLong("pos") + if (st.optBoolean("playing")) ageMs.coerceIn(0, 6 * 3600_000L) else 0,
                posAt = System.currentTimeMillis(), allowControl = st.optBoolean("ctl", true), hostName = st.optString("host"), hostOnline = true,
            )
        }
        onMain { applyFollow() }
    }

    fun leave() {
        val u = ui.value
        val r = room; room = null
        hostJob?.cancel(); hostJob = null
        scope.launch(Dispatchers.IO) {
            if (u != null && u.host) r?.send(JSONObject().put("type", "end"))
            delay(300); r?.stop()
        }
        if (u != null && !u.host && u.follow && Engine.state.value.playing) Engine.toggle()
        stopFollowing()
        ui.value = null
    }

    private fun JSONArray?.objs(): List<JSONObject> = this?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }.orEmpty()
}
