package dev.xito.player.features

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import dev.xito.player.data.I18n
import dev.xito.player.data.MediaEntry
import dev.xito.player.playback.Player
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
 * Jam (2.26): escuchar en grupo. Un dispositivo empieza el Jam (anfitrión) y comparte un código o enlace
 * (zeroplayer.pages.dev/jam/CÓDIGO). Los demás (móvil, Windows o el navegador sin la app) ven lo que suena y lo que
 * viene, añaden canciones, pueden pausar o pasar de canción (si el anfitrión lo deja) y, si quieren, escuchan a la vez
 * en su dispositivo. La música suena en el anfitrión; el servidor solo reparte el estado (ver [Rooms]).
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
        /** Lo que suena ([0]) y lo que viene, en el formato de [Rooms.wire] (+ "by": quién la añadió, "loc": solo suena en el anfitrión). */
        val queue: List<JSONObject> = emptyList(),
        val playing: Boolean = false,
        val pos: Long = 0,
        val posAt: Long = SystemClock.elapsedRealtime(),
        val allowControl: Boolean = true,
        val follow: Boolean = false,
        val ended: Boolean = false,
    ) {
        val now: JSONObject? get() = queue.firstOrNull()
        val link: String get() = "https://zeroplayer.pages.dev/jam/$code"
        fun position(): Long = if (playing) pos + (SystemClock.elapsedRealtime() - posAt) else pos
        val canControl: Boolean get() = host || allowControl
    }

    val ui = MutableStateFlow<Ui?>(null)
    /** Abrir la hoja del Jam (desde cualquier sitio de la app). */
    val sheet = MutableStateFlow(false)

    private const val ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var room: Rooms.Room? = null
    private var hostJob: Job? = null
    private val addedBy = HashMap<String, String>() // clave de la canción → quién la añadió (anfitrión)

    private fun onMain(block: () -> Unit) { main.post { runCatching(block).onFailure { Diag.e("jam", "main", it) } } }
    private fun notice(t: String) { Player.notices.tryEmit(t) }

    fun isCode(c: String) = Regex("[${ALPHABET}]{6}").matches(c.uppercase())

    /** Código de un enlace de Jam (zeroplayer.pages.dev/jam/ABC123 o ?jam=ABC123). */
    fun codeFrom(url: String): String? {
        val m = Regex("""zeroplayer\.pages\.dev/(?:jam/|web-player/?\?(?:.*&)?jam=)([A-Za-z0-9]{6})""").find(url) ?: return null
        return m.groupValues[1].uppercase().takeIf { isCode(it) }
    }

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
        var lastSig = ""; var lastAt = 0L; var lastPos = 0L; var lastSent = 0L
        hostJob = scope.launch {
            while (isActive) {
                delay(700)
                val u = ui.value ?: break
                val s = Player.state.value
                val sig = s.queue.drop(s.index).take(80).joinToString("|") { it.key } + "#" + s.playing + "#" + u.allowControl + "#" + s.current?.key
                val pos = Player.position.value
                val expected = if (s.playing) lastPos + (SystemClock.elapsedRealtime() - lastSent) else lastPos
                val jumped = kotlin.math.abs(pos - expected) > 3000
                val now = SystemClock.elapsedRealtime()
                if (sig != lastSig || jumped || (s.playing && now - lastAt > 15_000)) {
                    if (publish()) { lastSig = sig; lastAt = now; lastPos = pos; lastSent = now }
                }
            }
        }
    }

    private fun stateJson(): JSONObject {
        val s = Player.state.value
        val u = ui.value
        val q = JSONArray()
        s.queue.drop(s.index.coerceAtLeast(0)).take(80).forEach { e ->
            val o = Rooms.wire(e) ?: JSONObject().put("t", e.title.take(200)).put("a", e.artist.take(200)).put("loc", true)
            addedBy[e.key]?.let { o.put("by", it) }
            q.put(o)
        }
        return JSONObject().put("q", q).put("playing", s.playing).put("pos", Player.position.value)
            .put("ctl", u?.allowControl ?: true).put("host", Rooms.deviceName)
    }

    private fun publish(force: Boolean = false): Boolean {
        val u = ui.value ?: return false
        if (!u.host) return false
        val st = stateJson()
        // El propio anfitrión ve lo mismo que los invitados.
        ui.update { it?.copy(queue = st.optJSONArray("q").toList(), playing = st.optBoolean("playing"), pos = st.optLong("pos"), posAt = SystemClock.elapsedRealtime()) }
        return room?.send(JSONObject().put("type", "state").put("state", st)) == true || force
    }

    fun setAllowControl(on: Boolean) { ui.update { it?.copy(allowControl = on) }; publish(true) }

    /** Una canción que añade un invitado: detrás de las otras que han añadido (en orden de llegada). */
    private fun hostAdd(o: JSONObject?, by: String) {
        val e = Rooms.unwire(o) ?: return
        onMain {
            val s = Player.state.value
            // Ya está en lo que viene: no se repite.
            if (s.queue.drop(s.index.coerceAtLeast(0)).any { it.key == e.key }) { notice(I18n.L("«{0}» ya está en la cola", e.title)); publish(true); return@onMain }
            var at = s.index + 1
            for (i in s.index + 1..s.queue.lastIndex) if (addedBy.containsKey(s.queue[i].key)) at = i + 1
            addedBy[e.key] = by.take(40)
            if (s.queue.isEmpty()) Player.playQueue(listOf(e), 0) else Player.insertAt(at, e)
            notice(I18n.L("{0} ha añadido «{1}»", by, e.title))
            publish(true)
        }
    }

    private fun hostControl(d: JSONObject, mine: Boolean = false) {
        if (!mine && ui.value?.allowControl != true) return
        onMain {
            when (d.optString("cmd")) {
                "toggle" -> Player.toggle()
                "play" -> Player.play()
                "pause" -> Player.pause()
                "next" -> Player.next()
                "prev" -> Player.previous()
                "seek" -> Player.seekTo(d.optLong("ms").coerceAtLeast(0))
            }
            main.postDelayed({ publish(true) }, 400)
        }
    }

    // ------------------------------------------------------------------ Invitado

    fun join(code: String) {
        val c = code.trim().uppercase()
        if (!isCode(c)) { notice(I18n.L("Ese código no es válido")); return }
        if (ui.value?.code == c && ui.value?.ended != true) { sheet.value = true; return }
        leave()
        ui.value = Ui(code = c, host = false)
        room = Rooms.Room("jam", c, null, false, ::onMessage) { st ->
            when (st) {
                Rooms.NONE -> { notice(I18n.L("No hay ningún Jam con ese código")); onMain { stopFollowing(); ui.value = null; room = null } }
                Rooms.CLOSED -> ui.update { it?.copy(status = st, ended = true) }
                else -> ui.update { it?.copy(status = st) }
            }
        }.start()
        sheet.value = true
    }

    private val hostPeer: String? get() = ui.value?.members?.firstOrNull { it.host }?.peer

    /** Añadir una canción al Jam (invitado: se la manda al anfitrión; anfitrión: a su cola). */
    fun add(e: MediaEntry): Boolean {
        val u = ui.value ?: return false
        if (u.host) { hostAdd(Rooms.wire(e) ?: return false, Rooms.deviceName); return true }
        val w = Rooms.wire(e) ?: run { notice(I18n.L("Las canciones de tu móvil no se pueden añadir al Jam")); return false }
        val hp = hostPeer ?: run { notice(I18n.L("El anfitrión del Jam no está conectado")); return false }
        val ok = room?.to(hp, JSONObject().put("t", "add").put("track", w)) == true
        notice(if (ok) I18n.L("Añadida al Jam") else I18n.L("Sin conexión con el Jam"))
        return ok
    }

    fun control(cmd: String, ms: Long = 0) {
        val u = ui.value ?: return
        if (u.host) { hostControl(JSONObject().put("cmd", cmd).put("ms", ms), mine = true); return }
        if (!u.allowControl) { notice(I18n.L("El anfitrión no deja controlar el Jam")); return }
        val hp = hostPeer ?: return
        room?.to(hp, JSONObject().put("t", "ctl").put("cmd", cmd).put("ms", ms))
    }

    /** Escuchar el Jam también en este dispositivo (sincronizado con el anfitrión). */
    fun setFollow(on: Boolean) {
        val u = ui.value ?: return
        if (u.host) return
        ui.update { it?.copy(follow = on) }
        onMain { if (on) { Player.externalQueue = true; Player.jamRoute = { c -> control(c); true }; applyFollow() } else { stopFollowing(); Player.pause() } }
    }

    private fun stopFollowing() {
        if (Player.jamRoute != null) { Player.jamRoute = null; Player.externalQueue = false }
    }

    private fun applyFollow() {
        val u = ui.value ?: return
        if (!u.follow || u.host) return
        val now = u.now
        // Escuchando el Jam: siempre como audio (un vídeo musical no abre el reproductor de vídeo).
        val e = Rooms.unwire(now)?.let { if (it.remoteId != null && it.isVideo) it.copy(isVideo = false, uri = android.net.Uri.parse("https://music.youtube.com/watch?v=${it.remoteId}")) else it }
        if (now == null || e == null) { if (Player.state.value.playing) Player.pause(); return }
        val target = u.position()
        val cur = Player.state.value.current
        if (cur?.key != e.key) {
            Player.playAt(listOf(e), 0, target)
            if (!u.playing) main.postDelayed({ Player.pause() }, 300)
            return
        }
        val s = Player.state.value
        if (u.playing && !s.playing && !s.resolving) Player.play()
        if (!u.playing && s.playing) Player.pause()
        if (u.playing && !s.resolving && kotlin.math.abs(Player.position.value - target) > 3000) Player.seekTo(target)
    }

    // ------------------------------------------------------------------ Mensajes

    private fun onMessage(m: JSONObject) {
        when (m.optString("type")) {
            "welcome" -> {
                val peers = m.optJSONArray("peers").toList().map { Member(it.optString("peer"), it.optString("name"), it.optString("dev"), it.optBoolean("host")) }
                val me = Member(Rooms.peer, Rooms.deviceName, Rooms.dev, m.optBoolean("host"))
                ui.update { it?.copy(members = listOf(me) + peers.filter { p -> p.peer != Rooms.peer }, hostOnline = m.optBoolean("hostOnline", true)) }
                m.optJSONObject("state")?.let { applyState(it, m.optLong("ageMs")) }
            }
            "join" -> {
                val p = Member(m.optString("peer"), m.optString("name"), m.optString("dev"), m.optBoolean("host"))
                ui.update { u -> u?.copy(members = u.members.filter { it.peer != p.peer } + p, hostOnline = u.hostOnline || p.host) }
                if (ui.value?.host == true) { notice(I18n.L("{0} se ha unido al Jam", p.name)); publish(true) }
            }
            "leave" -> {
                val peer = m.optString("peer")
                ui.update { u -> u?.copy(members = u.members.filter { it.peer != peer }, hostOnline = if (m.optBoolean("host")) false else u.hostOnline) }
                if (m.optBoolean("host") && ui.value?.host == false) onMain { if (ui.value?.follow == true) Player.pause() }
            }
            "state" -> m.optJSONObject("state")?.let { applyState(it, 0) }
            "end" -> {
                ui.update { it?.copy(ended = true) }
                if (ui.value?.host == false) { notice(I18n.L("El Jam ha terminado")); onMain { if (ui.value?.follow == true) Player.pause(); stopFollowing() } }
            }
            "msg" -> {
                val d = m.optJSONObject("data") ?: return
                if (ui.value?.host != true) return
                val by = m.optString("name").ifBlank { I18n.L("Alguien") }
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
                queue = st.optJSONArray("q").toList(), playing = st.optBoolean("playing"),
                pos = st.optLong("pos") + if (st.optBoolean("playing")) ageMs.coerceIn(0, 6 * 3600_000L) else 0,
                posAt = SystemClock.elapsedRealtime(), allowControl = st.optBoolean("ctl", true),
                hostName = st.optString("host"), hostOnline = true,
            )
        }
        onMain { applyFollow() }
    }

    /** Salir del Jam (el anfitrión lo cierra para todos). */
    fun leave() {
        val u = ui.value
        if (u != null && u.host) room?.send(JSONObject().put("type", "end"))
        hostJob?.cancel(); hostJob = null
        val r = room; room = null
        if (r != null) main.postDelayed({ r.stop() }, 300)
        if (u != null && !u.host && u.follow) onMain { Player.pause() }
        onMain { stopFollowing() }
        ui.value = null
    }

    private fun JSONArray?.toList(): List<JSONObject> = this?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }.orEmpty()
}
