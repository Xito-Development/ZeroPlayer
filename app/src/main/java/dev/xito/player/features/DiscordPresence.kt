package dev.xito.player.features

import dev.xito.player.data.writeTextAtomic

import android.content.Context
import dev.xito.player.BuildConfig
import dev.xito.player.data.I18n
import dev.xito.player.data.Prefs
import dev.xito.player.playback.NowInfo
import dev.xito.player.playback.Player
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Estado de Discord en Android ("Escuchando a …"), conectando con tu cuenta como hacen Echo Music o Kizzy.
 * Función oculta. Discord no permite oficialmente que otras apps usen la sesión de tu cuenta: se avisa
 * antes de activarlo. La sesión se guarda solo en el móvil (fuera de las copias de seguridad).
 */
object DiscordPresence {
    /** La aplicación «ZeroPlayer» de Discord (no es secreta: es la que sale como nombre del estado). Se puede cambiar en Ajustes. */
    const val DEFAULT_APP_ID = "1575135702402732144"
    /**
     * Qué texto va en cada línea: 0 título · 1 artista · 2 álbum · 3 nombre de la app · 4 personalizado.
     * Imagen grande: 0 carátula · 1 logo · 2 nada. Imagen pequeña: 0 nada · 1 logo · 2 reproduciendo/pausa · 3 carátula.
     * Plataforma: 0 Android · 1 escritorio · 2 web · 3 iOS. Tipo: 2 escuchando · 0 jugando · 3 viendo · 5 compitiendo.
     */
    data class Config(
        val enabled: Boolean,
        val status: String,
        val platform: Int,
        val nameMode: Int, val nameText: String,
        val detailsMode: Int, val detailsText: String,
        val stateMode: Int, val stateText: String,
        val showPaused: Boolean,
        val type: Int,
        val large: Int, val small: Int,
        val btnSong: Boolean, val btnApp: Boolean,
        val ytmName: Boolean, val videos: Boolean,
        val appId: String,
    )

    data class Profile(val id: String, val username: String, val name: String, val avatar: String?)

    /** Lo que se ve en Discord ahora mismo (para la vista previa). */
    data class Preview(
        val typeLabel: String, val name: String, val details: String?, val state: String?,
        val largeImage: String?, val smallImage: String?, val start: Long?, val end: Long?, val buttons: List<String>,
    )

    val status = MutableStateFlow("")
    val user = MutableStateFlow<String?>(null)
    val profile = MutableStateFlow<Profile?>(null)
    val preview = MutableStateFlow<Preview?>(null)

    private lateinit var app: Context
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val http = OkHttpClient.Builder().readTimeout(0, TimeUnit.MILLISECONDS).build()
    private var ws: WebSocket? = null
    private var heartbeat: Job? = null
    @Volatile private var seq: Int? = null
    @Volatile private var ready = false
    private var retry = 0
    private val assetCache = HashMap<String, String>()

    private val tokenFile get() = File(app.noBackupFilesDir, "discord_session")
    // La sesión de Discord se guarda cifrada (ver SecureStore); la de versiones anteriores se cifra al leerla.
    @Volatile private var tokenCache: String? = null
    val token: String? get() = tokenCache ?: runCatching {
        val raw = tokenFile.readText().trim()
        val t = dev.xito.player.data.SecureStore.dec(raw)?.trim()
        if (t != null && !raw.startsWith(dev.xito.player.data.SecureStore.PREFIX)) tokenFile.writeTextAtomic(dev.xito.player.data.SecureStore.enc(t))
        t
    }.getOrNull()?.takeIf { it.length > 20 }?.also { tokenCache = it }

    /**
     * Web de ZeroPlayer (para el logo y el botón). Va en Cloudflare Pages: su dirección no depende del nombre de la
     * organización de GitHub (la de github.io cambiaba al renombrarla y ya no se publica).
     */
    val site: String get() = "https://zeroplayer.pages.dev/"
    private val logoUrl get() = site + "assets/discord/logo.png"

    fun config(): Config {
        fun g(k: String, d: String) = Prefs.getString(k) ?: d
        fun i(k: String, d: Int) = Prefs.getString(k)?.toIntOrNull() ?: d
        // Antes solo había plantillas: si se cambiaron, pasan a "personalizado".
        val oldName = Prefs.getString("rpcName")
        val oldDetails = Prefs.getString("rpcDetails")
        val oldState = Prefs.getString("rpcState")
        return Config(
            enabled = g("rpcOn", "0") == "1",
            status = g("rpcStatus", "online"),
            platform = i("rpcPlatform", 0),
            nameMode = i("rpcNameMode", if (oldName != null && oldName != "ZeroPlayer") 4 else 0), nameText = oldName ?: "ZeroPlayer",
            detailsMode = i("rpcDetailsMode", if (oldDetails != null && oldDetails != "{title}") 4 else 0), detailsText = oldDetails ?: "{title}",
            stateMode = i("rpcStateMode", if (oldState != null && oldState != "{artist}") 4 else 1), stateText = oldState ?: "{artist}",
            showPaused = g("rpcPaused", "0") == "1",
            type = i("rpcType", 2),
            large = i("rpcLarge", 0), small = i("rpcSmall", 1),
            btnSong = g("rpcBtnSong", "1") == "1", btnApp = g("rpcBtnApp", "1") == "1",
            ytmName = g("rpcYtm", "1") == "1", videos = g("rpcVideos", "0") == "1",
            appId = g("rpcAppId", "").ifBlank { DEFAULT_APP_ID },
        )
    }

    fun set(key: String, value: String) {
        val before = config().platform
        Prefs.putString(key, value)
        // La plataforma se elige al conectar: hay que volver a entrar.
        if (key == "rpcPlatform" && value.toIntOrNull() != before && ws != null) { close(); scope.launch { delay(600); kick() } } else kick()
    }

    private val kicks = MutableStateFlow(0)
    private fun kick() { kicks.value++ }

    fun init(context: Context) {
        if (::app.isInitialized) return
        app = context.applicationContext
        scope.launch {
            combine(Player.state, kicks) { s, _ ->
                val c = config()
                listOf(c, token != null, s.current?.key, s.playing, s.holdPaused, s.nowPlaying, s.current?.title, s.duration / 1000, s.asAudio)
            }.distinctUntilChanged().collect {
                preview.value = buildPreview()
                delay(1200) // Discord admite pocas actualizaciones seguidas
                sync()
            }
        }
        // Si se adelanta o se atrasa la canción, que el tiempo de Discord no se desfase.
        scope.launch { while (isActive) { delay(60_000); if (ready) sendPresence() } }
        if (token != null) scope.launch { loadProfile() }
    }

    fun signIn(tok: String) {
        runCatching { tokenCache = null; tokenFile.writeTextAtomic(dev.xito.player.data.SecureStore.enc(tok.trim().removeSurrounding("\""))) }
        retry = 0
        close(); kick()
        scope.launch { loadProfile() }
    }

    fun signOut() {
        runCatching { tokenCache = null; tokenFile.delete() }
        user.value = null; profile.value = null; status.value = ""
        close(); kick()
    }

    /** Botón "Actualizar": vuelve a mandar el estado (y conecta si hacía falta). */
    fun refresh() {
        if (ws == null || !ready) { close(); retry = 0; kick() } else scope.launch { sendPresence() }
    }

    /** Foto y nombre de la cuenta. */
    private fun loadProfile() {
        val tok = token ?: return
        runCatching {
            http.newCall(Request.Builder().url("https://discord.com/api/v9/users/@me").header("Authorization", tok).build()).execute().use { r ->
                if (r.code == 401) { lost(4004); return }
                if (!r.isSuccessful) return
                setProfile(JSONObject(r.body?.string().orEmpty()))
            }
        }
    }

    private fun setProfile(u: JSONObject?) {
        u ?: return
        val id = u.optString("id")
        val hash = u.optString("avatar").takeIf { it.isNotBlank() && it != "null" }
        val name = u.optString("global_name").takeIf { it.isNotBlank() && it != "null" } ?: u.optString("username")
        val avatar = when {
            hash != null -> "https://cdn.discordapp.com/avatars/$id/$hash.${if (hash.startsWith("a_")) "gif" else "png"}?size=256"
            else -> "https://cdn.discordapp.com/embed/avatars/${((id.toLongOrNull() ?: 0L) shr 22) % 6}.png"
        }
        profile.value = Profile(id, u.optString("username"), name, avatar)
        user.value = name
    }

    private fun sync() {
        val c = config()
        val tok = token
        if (!c.enabled || tok == null) { if (ws != null) { send(presence(null)); close() }; if (tok == null) status.value = ""; return }
        if (ws == null) connect(tok) else if (ready) sendPresence()
    }

    private fun identifyProperties(platform: Int): JSONObject = when (platform) {
        1 -> JSONObject().put("os", "Windows").put("browser", "Discord Client").put("device", "")
        2 -> JSONObject().put("os", "Windows").put("browser", "Chrome").put("device", "")
        3 -> JSONObject().put("os", "iOS").put("browser", "Discord iOS").put("device", "iPhone")
        else -> JSONObject().put("os", "Android").put("browser", "Discord Android").put("device", "ZeroPlayer")
    }

    private fun connect(tok: String) {
        status.value = I18n.L("Conectando con Discord…")
        ready = false; seq = null
        ws = http.newWebSocket(Request.Builder().url("wss://gateway.discord.gg/?v=10&encoding=json").build(), object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) {
                val o = runCatching { JSONObject(text) }.getOrNull() ?: return
                if (!o.isNull("s")) seq = o.optInt("s")
                when (o.optInt("op", -1)) {
                    10 -> { // Hello: latido y presentarse
                        val interval = o.optJSONObject("d")?.optLong("heartbeat_interval") ?: 41_250
                        heartbeat?.cancel()
                        heartbeat = scope.launch {
                            delay((interval * Math.random()).toLong())
                            while (isActive) { webSocket.send(JSONObject().put("op", 1).put("d", seq ?: JSONObject.NULL).toString()); delay(interval) }
                        }
                        webSocket.send(JSONObject().put("op", 2).put("d", JSONObject()
                            .put("token", tok).put("capabilities", 65).put("compress", false)
                            .put("properties", identifyProperties(config().platform))
                            .put("presence", presenceData(activity()))).toString())
                    }
                    1 -> webSocket.send(JSONObject().put("op", 1).put("d", seq ?: JSONObject.NULL).toString())
                    0 -> if (o.optString("t") == "READY") {
                        ready = true; retry = 0
                        setProfile(o.optJSONObject("d")?.optJSONObject("user"))
                        status.value = I18n.L("Conectado como {0}", user.value.orEmpty())
                        scope.launch { sendPresence() }
                    }
                    7, 9 -> { close(); scope.launch { delay(4000); kick() } } // reconectar
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = lost(null)
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = lost(code)
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { webSocket.close(code, null) }
        })
    }

    private fun lost(code: Int?) {
        heartbeat?.cancel(); ready = false; ws = null
        if (code == 4004) { // sesión no válida (contraseña cambiada, sesión cerrada…)
            runCatching { tokenFile.delete() }
            user.value = null; profile.value = null
            status.value = I18n.L("La sesión de Discord ya no vale: vuelve a entrar")
            return
        }
        if (!config().enabled || token == null) return
        status.value = I18n.L("Sin conexión con Discord, reintentando…")
        val wait = listOf(5_000L, 15_000L, 30_000L, 60_000L, 120_000L).getOrElse(retry++) { 300_000L }
        scope.launch { delay(wait); kick() }
    }

    private fun close() {
        heartbeat?.cancel(); ready = false
        runCatching { ws?.close(1000, null) }
        ws = null
    }

    private fun send(json: JSONObject) { runCatching { ws?.send(json.toString()) } }

    private fun sendPresence() { send(presence(activity())) }

    private fun presence(a: JSONObject?) = JSONObject().put("op", 3).put("d", presenceData(a))

    private fun presenceData(a: JSONObject?) = JSONObject().put("since", 0).put("status", config().status).put("afk", false)
        .put("activities", JSONArray().also { arr -> a?.let { arr.put(it) } })

    /** Lo que suena, ya con los textos elegidos. Nulo si no hay que enseñar nada. */
    private class Now(val title: String, val artist: String, val album: String, val appName: String, val video: Boolean,
                      val playing: Boolean, val art: String?, val songUrl: String?, val songLabel: String?, val start: Long?, val end: Long?)

    private fun now(c: Config): Now? {
        val s = Player.state.value
        val cur = s.current ?: return null
        val video = cur.isVideo && !s.asAudio
        if (video && !c.videos) return null
        val playing = s.playing || s.resolving
        if (!playing && !c.showPaused) return null
        val info = NowInfo.of(cur, s.nowPlaying)
        val id = cur.remoteId?.takeIf { it.length == 11 }
        val ytm = id != null && cur.uri.host?.contains("music.youtube") == true
        val appName = if (ytm && c.ytmName) "YouTube Music" else "ZeroPlayer"
        val (url, label) = when {
            id == null -> null to null
            ytm || !video -> "https://music.youtube.com/watch?v=$id" to I18n.L("Escuchar en YouTube Music")
            else -> "https://www.youtube.com/watch?v=$id" to I18n.L("Ver en YouTube")
        }
        var start: Long? = null; var end: Long? = null
        if (s.playing && s.duration > 0 && !cur.live) {
            start = System.currentTimeMillis() - Player.position.value
            end = start + s.duration
        }
        return Now(info.title, info.artist, info.album, appName, video, s.playing, cur.art?.toString()?.takeIf { it.startsWith("https://") }, url, label, start, end)
    }

    private fun text(mode: Int, custom: String, n: Now): String = when (mode) {
        0 -> n.title
        1 -> n.artist
        2 -> n.album.ifBlank { n.title }
        3 -> n.appName
        else -> custom.replace("{title}", n.title).replace("{artist}", n.artist).replace("{album}", n.album).replace("{app}", n.appName)
    }.trim().take(120)

    private fun typeOf(c: Config, n: Now) = if (n.video && c.type == 2) 3 else c.type

    private fun largeUrl(c: Config, n: Now) = when (c.large) { 0 -> n.art ?: logoUrl; 1 -> logoUrl; else -> null }
    private fun smallUrl(c: Config, n: Now) = when (c.small) {
        1 -> logoUrl
        2 -> site + "assets/discord/" + (if (n.playing) "play.png" else "pause.png")
        3 -> n.art
        else -> null
    }

    private fun buttons(c: Config, n: Now): List<Pair<String, String>> = buildList {
        if (c.btnSong && n.songUrl != null && n.songLabel != null) add(n.songLabel to n.songUrl)
        if (c.btnApp) add(I18n.L("Ir a ZeroPlayer") to site)
    }

    private fun buildPreview(): Preview? {
        val c = config()
        val n = now(c) ?: return null
        val type = typeOf(c, n)
        val label = when (type) { 0 -> I18n.L("Jugando"); 3 -> I18n.L("Viendo"); 5 -> I18n.L("Compitiendo en"); else -> I18n.L("Escuchando") }
        return Preview(label, text(c.nameMode, c.nameText, n).ifBlank { "ZeroPlayer" },
            text(c.detailsMode, c.detailsText, n).takeIf { it.length >= 2 },
            (if (!n.playing) I18n.L("En pausa") else text(c.stateMode, c.stateText, n)).takeIf { it.length >= 2 },
            largeUrl(c, n), smallUrl(c, n), n.start, n.end, buttons(c, n).map { it.first })
    }

    /** Lo que se enseña en tu perfil. */
    private fun activity(): JSONObject? {
        val c = config()
        val n = now(c) ?: return null
        val a = JSONObject()
            .put("name", text(c.nameMode, c.nameText, n).ifBlank { "ZeroPlayer" })
            .put("type", typeOf(c, n))
        text(c.detailsMode, c.detailsText, n).takeIf { it.length >= 2 }?.let { a.put("details", it) }
        val st = if (!n.playing) I18n.L("En pausa") else text(c.stateMode, c.stateText, n)
        st.takeIf { it.length >= 2 }?.let { a.put("state", it) }
        if (n.start != null && n.end != null) a.put("timestamps", JSONObject().put("start", n.start).put("end", n.end))
        // Imágenes y botones: Discord solo los enseña si van con una "aplicación" de Discord.
        if (c.appId.isNotBlank()) {
            a.put("application_id", c.appId)
            val assets = JSONObject()
            largeUrl(c, n)?.let { imageFor(c.appId, it) }?.let { assets.put("large_image", it).put("large_text", n.album.ifBlank { n.title }.take(120)) }
            // Sin imagen pequeña (o si no se pudo subir), Discord pone un dado con «?»: se usa el logo de ZeroPlayer.
            val small = smallUrl(c, n)?.let { imageFor(c.appId, it) ?: imageFor(c.appId, logoUrl) }
            small?.let { assets.put("small_image", it).put("small_text", if (c.small == 2) (if (n.playing) I18n.L("Reproduciendo") else I18n.L("En pausa")) else n.appName) }
            if (assets.length() > 0) a.put("assets", assets)
            val b = buttons(c, n)
            if (b.isNotEmpty()) {
                a.put("buttons", JSONArray(b.map { it.first.take(32) }))
                a.put("metadata", JSONObject().put("button_urls", JSONArray(b.map { it.second })))
            }
        }
        return a
    }

    /** Discord solo enseña imágenes de fuera si pasan por su servidor: se pide una vez por imagen. */
    private fun imageFor(appId: String, url: String): String? {
        assetCache[url]?.let { return it }
        val tok = token ?: return null
        return runCatching {
            val body = JSONObject().put("urls", JSONArray().put(url)).toString().toRequestBody("application/json".toMediaType())
            http.newCall(Request.Builder().url("https://discord.com/api/v9/applications/$appId/external-assets").post(body).header("Authorization", tok).build()).execute().use { r ->
                val arr = JSONArray(r.body?.string().orEmpty())
                arr.optJSONObject(0)?.optString("external_asset_path")?.takeIf { it.isNotBlank() }?.let { "mp:$it" }
            }
        }.getOrNull()?.also { assetCache[url] = it }
    }
}
