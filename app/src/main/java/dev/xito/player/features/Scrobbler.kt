package dev.xito.player.features

import android.content.Context
import dev.xito.player.data.Prefs
import dev.xito.player.playback.NowInfo
import dev.xito.player.playback.Player
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * ListenBrainz (como en Echo Music): guarda en tu cuenta de listenbrainz.org lo que escuchas.
 * "Escuchando ahora" al empezar y la escucha completa al pasar la mitad de la canción (o 4 minutos).
 * Solo hace falta tu token personal (listenbrainz.org → Configuración); se guarda en el móvil.
 */
object Scrobbler {
    val status = kotlinx.coroutines.flow.MutableStateFlow("")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var started = false

    val token: String get() = Prefs.getString("lbToken").orEmpty().trim()
    val enabled: Boolean get() = Prefs.getString("lbOn") == "1" && token.isNotEmpty()

    fun init(context: Context) {
        if (started) return
        started = true
        scope.launch {
            var key: String? = null
            var played = 0L
            var sent = false
            while (isActive) {
                delay(5_000)
                if (!enabled) { key = null; continue }
                val s = Player.state.value
                val cur = s.current ?: continue
                if (cur.isVideo && !s.asAudio) continue
                if (cur.key != key) {
                    key = cur.key; played = 0; sent = false
                    if (s.playing) submit("playing_now", cur, s.nowPlaying, s.duration)
                    continue
                }
                if (s.playing) played += 5_000
                val need = if (s.duration > 0) minOf(240_000L, s.duration / 2) else 240_000L
                if (!sent && played >= need && (s.duration == 0L || s.duration >= 30_000)) {
                    sent = true
                    submit("single", cur, s.nowPlaying, s.duration)
                }
            }
        }
    }

    private fun submit(type: String, e: dev.xito.player.data.MediaEntry, now: String?, durationMs: Long) {
        val info = NowInfo.of(e, now)
        if (info.title.isBlank() || info.artist.isBlank()) return
        val meta = JSONObject().put("artist_name", info.artist).put("track_name", info.title)
        if (info.album.isNotBlank()) meta.put("release_name", info.album)
        val extra = JSONObject().put("media_player", "ZeroPlayer").put("submission_client", "ZeroPlayer")
        if (durationMs > 0) extra.put("duration_ms", durationMs)
        e.remoteId?.takeIf { it.length == 11 }?.let { extra.put("origin_url", "https://music.youtube.com/watch?v=$it").put("music_service", "music.youtube.com") }
        meta.put("additional_info", extra)
        val item = JSONObject().put("track_metadata", meta)
        if (type == "single") item.put("listened_at", System.currentTimeMillis() / 1000)
        send(JSONObject().put("listen_type", type).put("payload", JSONArray().put(item)))
    }

    private fun send(body: JSONObject): Boolean = runCatching {
        val c = URL("https://api.listenbrainz.org/1/submit-listens").openConnection() as HttpURLConnection
        c.requestMethod = "POST"; c.doOutput = true; c.connectTimeout = 10_000; c.readTimeout = 15_000
        c.setRequestProperty("Authorization", "Token $token")
        c.setRequestProperty("Content-Type", "application/json")
        c.outputStream.use { it.write(body.toString().toByteArray()) }
        val ok = c.responseCode in 200..299
        status.value = when (c.responseCode) {
            in 200..299 -> dev.xito.player.data.I18n.L("Funcionando")
            401 -> dev.xito.player.data.I18n.L("El token no es válido")
            else -> dev.xito.player.data.I18n.L("ListenBrainz no responde ({0})", c.responseCode.toString())
        }
        ok
    }.getOrElse { status.value = dev.xito.player.data.I18n.L("Sin conexión con ListenBrainz"); false }

    /** Comprueba el token (al pegarlo). */
    fun check(onResult: (Boolean, String) -> Unit) {
        scope.launch {
            val r = runCatching {
                val c = URL("https://api.listenbrainz.org/1/validate-token").openConnection() as HttpURLConnection
                c.connectTimeout = 10_000; c.readTimeout = 15_000
                c.setRequestProperty("Authorization", "Token $token")
                val o = JSONObject((if (c.responseCode in 200..299) c.inputStream else c.errorStream).bufferedReader().use { it.readText() })
                if (o.optBoolean("valid")) true to o.optString("user_name") else false to ""
            }.getOrDefault(false to "")
            status.value = if (r.first) dev.xito.player.data.I18n.L("Conectado como {0}", r.second) else dev.xito.player.data.I18n.L("El token no es válido")
            kotlinx.coroutines.withContext(Dispatchers.Main) { onResult(r.first, r.second) }
        }
    }
}
