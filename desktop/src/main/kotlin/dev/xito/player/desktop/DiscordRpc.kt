package dev.xito.player.desktop

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID

/**
 * Estado en Discord ("Escuchando…" / "Viendo…") por la conexión local oficial de la app de Discord.
 * Función oculta: se activa en Ajustes tras tocar 7 veces la versión. Hace falta el Application ID
 * de una app creada en discord.com/developers (su nombre es lo que sale como "Escuchando a …").
 */
object DiscordRpc {
    /** La aplicación «ZeroPlayer» de Discord (no es secreta). Si en Ajustes pones otra, se usa esa. */
    const val DEFAULT_APP_ID = "1575135702402732144"
    private val Settings.Values.appId get() = rpcAppId.ifBlank { DEFAULT_APP_ID }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pipe: RandomAccessFile? = null
    private var connectedId: String? = null
    private var started = false
    @Volatile var status: String = ""
        private set

    fun start() {
        if (started) return
        started = true
        scope.launch {
            // Cambios que importan: qué suena, si está en pausa, la posición (por si se adelanta) y los ajustes.
            combine(Engine.state, Settings.values) { s, cfg ->
                listOf(cfg.rpc, cfg.appId, cfg.rpcDetails, cfg.rpcState, cfg.rpcButton, s.current?.key, s.title, s.artist, s.art, s.playing, s.length / 1000, (s.time / 15_000))
            }.distinctUntilChanged().map { Unit }.collect {
                delay(1500) // Discord admite pocas actualizaciones seguidas
                runCatching { update() }.onFailure { close(); status = it.message ?: "error" }
            }
        }
    }

    private fun update() {
        val cfg = Settings.values.value
        val s = Engine.state.value
        if (!cfg.rpc || cfg.appId.isBlank()) { if (pipe != null) { runCatching { send(1, activity(null)); read() }; close() }; status = ""; return }
        if (pipe == null || connectedId != cfg.appId) connect(cfg.appId)
        val cur = s.current
        if (cur == null) { send(1, activity(null)); read(); return }
        fun fill(tpl: String) = tpl.replace("{title}", s.title).replace("{artist}", s.artist.orEmpty()).replace("{app}", "ZeroPlayer").trim().take(120)
        val a = JSONObject()
        a.put("type", if (s.isVideo) 3 else 2) // 3 viendo · 2 escuchando
        fill(cfg.rpcDetails).takeIf { it.length >= 2 }?.let { a.put("details", it) }
        (if (!s.playing) t("En pausa", "Paused") else fill(cfg.rpcState)).takeIf { it.length >= 2 }?.let { a.put("state", it) }
        if (s.playing && s.length > 0 && !cur.live) {
            val start = System.currentTimeMillis() - s.time
            a.put("timestamps", JSONObject().put("start", start).put("end", start + s.length))
        }
        val assets = JSONObject()
        s.art?.takeIf { it.startsWith("https://") }?.let { assets.put("large_image", it).put("large_text", s.title.take(120)) }
        if (assets.length() > 0) a.put("assets", assets)
        if (cfg.rpcButton && cur.remote && cur.location.startsWith("https://") && (cur.location.contains("youtube.com") || cur.location.contains("youtu.be"))) {
            a.put("buttons", JSONArray().put(JSONObject().put("label", t("Abrir en YouTube", "Open on YouTube")).put("url", cur.location)))
        }
        send(1, activity(a))
        read() // respuesta de Discord (si no se leen, se acumulan)
        status = t("Conectado a Discord", "Connected to Discord")
    }

    private fun activity(a: JSONObject?) = JSONObject().put("cmd", "SET_ACTIVITY").put("nonce", UUID.randomUUID().toString())
        .put("args", JSONObject().put("pid", ProcessHandle.current().pid()).put("activity", a ?: JSONObject.NULL))

    private fun connect(appId: String) {
        close()
        val windows = System.getProperty("os.name").lowercase().contains("win")
        if (!windows) throw IllegalStateException(t("Solo en Windows", "Windows only"))
        var last: Exception? = null
        for (i in 0..9) {
            try { pipe = RandomAccessFile("\\\\.\\pipe\\discord-ipc-$i", "rw"); break } catch (e: Exception) { last = e }
        }
        if (pipe == null) throw IllegalStateException(t("Discord no está abierto", "Discord isn't running") + (last?.let { "" } ?: ""))
        send(0, JSONObject().put("v", 1).put("client_id", appId))
        read() // READY
        connectedId = appId
    }

    private fun send(op: Int, json: JSONObject) {
        val p = pipe ?: return
        val data = json.toString().toByteArray()
        val head = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putInt(op).putInt(data.size).array()
        p.write(head + data)
    }

    private fun read(): JSONObject? {
        val p = pipe ?: return null
        val head = ByteArray(8)
        p.readFully(head)
        val len = ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN).getInt(4)
        if (len !in 0..65536) return null
        val body = ByteArray(len)
        p.readFully(body)
        return runCatching { JSONObject(String(body)) }.getOrNull()
    }

    private fun close() {
        runCatching { pipe?.close() }
        pipe = null; connectedId = null
    }
}
