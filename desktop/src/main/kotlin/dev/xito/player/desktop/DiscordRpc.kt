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
 * Se activa en Ajustes › Estado en Discord (usa la app «ZeroPlayer» de Discord; en las funciones ocultas se puede
 * poner otra y cambiar los textos).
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

    private const val SITE = "https://zeroplayer.pages.dev"
    private var pausedSince = 0L

    fun start() {
        if (started) return
        started = true
        scope.launch {
            // Cambios que importan: qué suena, si está en pausa, la posición (por si se adelanta) y los ajustes.
            combine(Engine.state, Settings.values) { s, cfg ->
                listOf(cfg.rpc, cfg.appId, cfg.rpcDetails, cfg.rpcState, cfg.rpcButton, s.current?.key, s.title, s.artist, s.art, s.playing, s.length / 1000, (s.time / 15_000), s.isVideo)
            }.distinctUntilChanged().map { Unit }.collect {
                delay(1500) // Discord admite pocas actualizaciones seguidas
                runCatching { update() }.onFailure { close(); status = it.message ?: "error" }
            }
        }
        // Si Discord no estaba abierto (o se cerró y se abre luego), se vuelve a intentar sola cada 20 s; y tras 10 min
        // en pausa se quita el estado (como Spotify).
        scope.launch {
            while (true) {
                delay(20_000)
                val cfg = Settings.values.value
                if (!cfg.rpc) continue
                val s = Engine.state.value
                val longPause = !s.playing && pausedSince > 0 && System.currentTimeMillis() - pausedSince > 10 * 60_000
                if (pipe == null || longPause) runCatching { update() }.onFailure { close(); status = it.message ?: "error" }
            }
        }
    }

    private fun clean(x: String?) = x.orEmpty().replace(Regex("\\s+"), " ").trim().take(120)

    private fun update() {
        val cfg = Settings.values.value
        val s = Engine.state.value
        if (!cfg.rpc || cfg.appId.isBlank()) { if (pipe != null) { runCatching { send(1, activity(null)); read() }; close() }; status = ""; return }
        if (pipe == null || connectedId != cfg.appId) connect(cfg.appId)
        val cur = s.current
        if (s.playing) pausedSince = 0L else if (pausedSince == 0L) pausedSince = System.currentTimeMillis()
        val longPause = !s.playing && pausedSince > 0 && System.currentTimeMillis() - pausedSince > 10 * 60_000
        if (cur == null || longPause) { send(1, activity(null)); read(); status = t("Conectado a Discord", "Connected to Discord"); return }
        fun fill(tpl: String) = clean(tpl.replace("{title}", s.title).replace("{artist}", s.artist.orEmpty()).replace("{app}", "ZeroPlayer"))
        val title = fill(cfg.rpcDetails).ifBlank { clean(s.title) }
        val artist = fill(cfg.rpcState)
        val a = JSONObject()
        // Como Spotify: «Escuchando <artistas>» arriba, la canción, los artistas, la carátula y la barra con los tiempos.
        // Con vídeos, «Viendo <título>». En pausa, «Escuchando ZeroPlayer» con el icono de pausa y sin barra.
        a.put("type", if (s.isVideo) 3 else 2) // 3 viendo · 2 escuchando
        a.put("status_display_type", when { !s.playing -> 0; s.isVideo -> 2; artist.length >= 2 -> 1; else -> 2 })
        a.put("details", title.padEnd(2, ' '))
        a.put("state", (artist.ifBlank { if (s.isVideo) "ZeroPlayer" else t("Artista desconocido", "Unknown artist") }).padEnd(2, ' '))
        if (s.playing && s.length > 0 && !cur.live) {
            val start = System.currentTimeMillis() - s.time
            a.put("timestamps", JSONObject().put("start", start).put("end", start + s.length))
        } else if (s.playing && cur.live) a.put("timestamps", JSONObject().put("start", System.currentTimeMillis() - s.time))
        val assets = JSONObject()
        assets.put("large_image", s.art?.takeIf { it.startsWith("https://") } ?: "$SITE/assets/discord/logo.png")
        assets.put("large_text", if (cur.live) t("En directo", "Live") else "ZeroPlayer")
        // Iconito de ZeroPlayer sobre la carátula (como el de Spotify); en pausa, el de pausa.
        assets.put("small_image", "$SITE/assets/discord/" + (if (s.playing) "logo.png" else "pause.png"))
        assets.put("small_text", if (s.playing) "ZeroPlayer" else t("En pausa · ZeroPlayer", "Paused · ZeroPlayer"))
        a.put("assets", assets)
        // Botones (los ven los demás): abrir lo que suena en YouTube y conseguir ZeroPlayer.
        val buttons = JSONArray()
        val yt = Regex("""(?:youtube\.com/watch\?v=|youtu\.be/|music\.youtube\.com/watch\?v=)([\w-]{11})""").find(cur.location)?.groupValues?.get(1)
        if (cfg.rpcButton && cur.remote && yt != null) {
            if (s.isVideo) buttons.put(JSONObject().put("label", t("Ver en YouTube", "Watch on YouTube")).put("url", "https://www.youtube.com/watch?v=$yt"))
            else buttons.put(JSONObject().put("label", t("Escuchar en YouTube Music", "Listen on YouTube Music")).put("url", "https://music.youtube.com/watch?v=$yt"))
        }
        buttons.put(JSONObject().put("label", t("Conseguir ZeroPlayer", "Get ZeroPlayer")).put("url", SITE))
        a.put("buttons", buttons)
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
