package dev.xito.player.features

import dev.xito.player.data.I18n

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import dev.xito.player.data.MediaEntry
import dev.xito.player.data.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/**
 * Enlaces de YouTube y de más de mil webs (yt-dlp, el mismo motor que usan YTDLnis y otras apps).
 * Saca las direcciones directas del vídeo y del audio en la mejor calidad para que el motor de VLC las reproduzca.
 */
object Resolver {
    data class Stream(
        val title: String,
        val thumbnail: String?,
        val videoUrl: String?,
        val audioUrl: String?,
        val headers: Map<String, String>,
        val durationMs: Long,
        val youtubeId: String?,
        val uploader: String,
    )

    private val mutex = Mutex()
    private var ready = false
    val version = MutableStateFlow<String?>(null)

    private val directExt = MediaEntry.VIDEO_EXTENSIONS + MediaEntry.AUDIO_EXTENSIONS + setOf("m3u8", "m3u", "mpd", "pls")

    /** ¿Hay que pasar este enlace por yt-dlp? (no hace falta si ya apunta a un archivo o a una emisión). */
    /**
     * Seguridad: solo direcciones web normales. Un “enlace” que empiece por “-” o lleve espacios o saltos de línea
     * podría colarse como opción de yt-dlp (que puede ejecutar órdenes), así que se rechaza.
     */
    fun isSafeWebUrl(url: String): Boolean {
        if (url.length > 4096 || url.any { it.isWhitespace() || it.code < 32 }) return false
        val u = runCatching { java.net.URI(url) }.getOrNull() ?: return false
        val scheme = u.scheme?.lowercase() ?: return false
        return (scheme == "http" || scheme == "https") && !u.host.isNullOrBlank() && url.startsWith(scheme, ignoreCase = true)
    }

    private fun requireSafe(url: String): String { require(isSafeWebUrl(url)) { I18n.L("Enlace no válido") }; return url }

    fun needsResolve(uri: Uri): Boolean {
        val scheme = uri.scheme?.lowercase() ?: return false
        if (scheme != "http" && scheme != "https") return false
        if (!isSafeWebUrl(uri.toString())) return false
        val ext = uri.lastPathSegment?.substringAfterLast('.', "")?.lowercase().orEmpty()
        return ext !in directExt
    }

    /** Emisión directa de radio/TV (no es una página web): se le pasa tal cual al motor. */
    fun isDirectStream(uri: Uri): Boolean {
        val host = uri.host?.lowercase().orEmpty()
        val web = listOf("youtube.", "youtu.be", "twitch.tv", "dailymotion.", "kick.com").any { it in host }
        return !web
    }

    fun isYoutube(uri: Uri) = uri.host?.let { it.contains("youtube.com") || it.contains("youtu.be") || it.contains("youtube-nocookie") } ?: false

    private suspend fun init(context: Context) = mutex.withLock {
        if (ready) return@withLock
        withContext(Dispatchers.IO) {
            YoutubeDL.getInstance().init(context.applicationContext)
            runCatching { FFmpeg.getInstance().init(context.applicationContext) }
            version.value = currentVersion(context.applicationContext) ?: I18n.L("integrada")
        }
        ready = true
    }

    /** Mensaje del último intento de actualizar yt-dlp (para enseñarlo en Ajustes). */
    val updateMessage = MutableStateFlow<String?>(null)
    private val updateMutex = Mutex()

    private fun ytdlpFile(context: Context) = File(context.noBackupFilesDir, "youtubedl-android/yt-dlp/yt-dlp")

    /** Versión de yt-dlp en uso (la guardada al actualizar, o la que trae la librería). */
    private fun currentVersion(context: Context): String? =
        Prefs.getString("ytdlpVersion")?.takeIf { it.isNotBlank() } ?: runCatching { YoutubeDL.getInstance().version(context) }.getOrNull()

    /**
     * Pone al día yt-dlp (YouTube cambia a menudo). Automático: como mucho una vez al día.
     * Se baja directamente de las versiones de GitHub (sin su API, que en datos móviles suele estar saturada),
     * se comprueba con la huella oficial SHA2-256SUMS y se prueba antes de usarlo; si no arranca, se vuelve al anterior.
     * [nightly]: la versión diaria, que suele arreglar YouTube antes que la estable.
     * Devuelve un mensaje para el usuario, o null si no hacía falta mirar.
     */
    suspend fun update(context: Context, force: Boolean = false, nightly: Boolean? = null): String? {
        val last = Prefs.getString("ytdlpUpdatedAt")?.toLongOrNull() ?: 0
        if (!force && System.currentTimeMillis() - last < 24 * 3600_000L) return null
        // Ahorrando datos: la actualización diaria espera a tener wifi (si falla YouTube, se actualiza igualmente con force).
        if (!force && DataSaver.limitBackground()) return null
        val app = context.applicationContext
        return updateMutex.withLock {
            val msg = runCatching {
                init(app)
                withContext(Dispatchers.IO) {
                    val useNightly = nightly ?: (Prefs.getString("ytdlpChannel") == "nightly")
                    val repo = if (useNightly) "yt-dlp/yt-dlp-nightly-builds" else "yt-dlp/yt-dlp"
                    val tag = dev.xito.player.data.GitHubFiles.latestTag(repo) ?: throw java.io.IOException(I18n.L("GitHub no responde"))
                    Prefs.putString("ytdlpUpdatedAt", System.currentTimeMillis().toString())
                    val cur = currentVersion(app)
                    if (cur == tag && ytdlpFile(app).exists()) return@withContext I18n.L("Ya tienes la última versión ({0})", tag)
                    val base = "https://github.com/$repo/releases/download/$tag"
                    val target = ytdlpFile(app)
                    target.parentFile?.mkdirs()
                    val tmp = File(target.parentFile, "yt-dlp.new")
                    val hash = dev.xito.player.data.GitHubFiles.download("$base/yt-dlp", tmp)
                    val expected = dev.xito.player.data.GitHubFiles.sumFor(dev.xito.player.data.GitHubFiles.readText("$base/SHA2-256SUMS"), "yt-dlp")
                    if (expected == null || !expected.equals(hash, ignoreCase = true)) { tmp.delete(); throw SecurityException(I18n.L("La descarga no coincide con la huella oficial")) }
                    // Cambio con copia de seguridad: si la nueva no arranca, se recupera la anterior.
                    val bak = File(target.parentFile, "yt-dlp.bak")
                    bak.delete()
                    if (target.exists()) target.renameTo(bak)
                    if (!tmp.renameTo(target)) { tmp.copyTo(target, overwrite = true); tmp.delete() }
                    val works = runCatching {
                        YoutubeDL.getInstance().execute(YoutubeDLRequest(emptyList<String>()).addOption("--version")).out.trim()
                    }.getOrNull()?.takeIf { it.isNotBlank() && it.first().isDigit() }
                    if (works == null) {
                        target.delete(); if (bak.exists()) bak.renameTo(target)
                        throw IllegalStateException(I18n.L("La versión nueva no arranca en este teléfono; se mantiene la anterior"))
                    }
                    bak.delete()
                    // Mismo sitio donde la librería guarda su versión, para que no la "actualice" ella encima.
                    app.getSharedPreferences("youtubedl-android", Context.MODE_PRIVATE).edit().putString("dlpVersion", tag).putString("dlpVersionName", tag).apply()
                    Prefs.putString("ytdlpVersion", tag)
                    Prefs.putString("ytdlpChannel", if (useNightly) "nightly" else "stable")
                    version.value = tag
                    I18n.L("Actualizado a {0}", tag)
                }
            }.getOrElse { e ->
                // Plan B: el actualizador de la propia librería.
                val viaLib = runCatching {
                    withContext(Dispatchers.IO) {
                        YoutubeDL.getInstance().updateYoutubeDL(app, if (nightly == true) YoutubeDL.UpdateChannel._NIGHTLY else YoutubeDL.UpdateChannel._STABLE)
                        YoutubeDL.getInstance().version(app)
                    }
                }.getOrNull()
                if (viaLib != null) { version.value = viaLib; Prefs.putString("ytdlpVersion", viaLib); I18n.L("Actualizado a {0}", viaLib) }
                else I18n.L("No se pudo actualizar: {0}", e.message?.take(120) ?: I18n.L("sin conexión"))
            }
            updateMessage.value = msg
            msg
        }
    }

    private fun formatFor(quality: Int, audioOnly: Boolean = false): String {
        // Solo sonido: el mejor audio (Opus o AAC), sin bajar vídeo.
        if (audioOnly) return "ba[acodec^=opus]/ba[ext=m4a]/ba/b"
        val h = listOf(2160, 1080, 720, 480, 360).getOrElse(quality) { 2160 }
        // Se evita AV1 (muchos móviles no lo decodifican por hardware) salvo que no haya otra opción.
        // Si las pistas separadas no van, mejor un HLS con todo junto (hasta 1080p) que el MP4 de 360p.
        return "bv*[height<=?${h}][vcodec!*=av01]+ba/b[height<=?${h}][protocol^=m3u8][vcodec!=none][acodec!=none]/bv*[height<=?${h}]+ba/b[height<=?${h}]/b"
    }

    /** Orden de preferencia: más resolución y fps, imagen normal antes que HDR (el HDR sale lavado en muchas pantallas). */
    private const val SORT = "res,fps,hdr:sdr,vcodec:vp9,acodec:opus"

    /** Un solo archivo con imagen y sonido juntos (más compatible si el motor no puede con las pistas separadas). */
    private fun combinedFormat(quality: Int): String {
        val h = listOf(2160, 1080, 720, 480, 360).getOrElse(quality) { 2160 }
        // Imagen y sonido juntos: los HLS de YouTube llegan a 1080p; el MP4 normal se queda en 360p.
        return "b[height<=?${h}][protocol^=m3u8][vcodec!=none][acodec!=none]/b[height<=?${h}][vcodec!=none][acodec!=none]/b[vcodec!=none][acodec!=none]/b"
    }

    /** Error al abrir un enlace, con un motivo entendible. */
    class ResolveException(message: String) : Exception(message)

    /** Traduce el error de yt-dlp a algo que se entienda. */
    fun friendly(e: Throwable): String {
        if (e is ResolveException) return e.message.orEmpty()
        val raw = (e.message ?: "").lines().firstOrNull { it.contains("ERROR") } ?: e.message.orEmpty()
        val m = raw.lowercase()
        return when {
            "sign in to confirm" in m || "not a bot" in m -> I18n.L("YouTube pide confirmar que no eres un robot. Prueba con otra red (wifi/datos) o más tarde")
            "private video" in m -> I18n.L("Es un vídeo privado")
            "age" in m && ("restricted" in m || "confirm your age" in m) -> I18n.L("El vídeo tiene restricción de edad")
            "video unavailable" in m || "has been removed" in m || "does not exist" in m -> I18n.L("El vídeo no está disponible")
            "live event will begin" in m || "premieres in" in m -> I18n.L("El directo aún no ha empezado")
            "not currently live" in m || "is offline" in m || "not live" in m || "stream is offline" in m -> I18n.L("El canal no está emitiendo ahora")
            "unable to download" in m || "timed out" in m || "network" in m || "resolve host" in m || "connection" in m -> I18n.L("No hay conexión o la web no responde")
            "unsupported url" in m -> I18n.L("Esta web no es compatible")
            raw.isBlank() -> I18n.L("No se pudo abrir el enlace")
            // Mensajes internos sin sentido para el usuario (nombres de clases): se explica en cristiano.
            Regex("^[\\w.$]{1,12}$").matches(raw.trim()) || "exception" in m -> I18n.L("El motor de vídeos no pudo arrancar. Pulsa Reintentar")
            else -> raw.substringAfter("ERROR:").trim().take(160)
        }
    }

    // ---- YouTube: búsqueda y listas ----

    /** Un vídeo de una búsqueda o una lista de YouTube (sin resolver todavía). */
    data class YtVideo(val id: String, val title: String, val channel: String, val durationSec: Long, val live: Boolean, val channelId: String = "") {
        val url get() = "https://www.youtube.com/watch?v=$id"
        val thumb get() = "https://i.ytimg.com/vi/$id/hqdefault.jpg"
        fun entry(): dev.xito.player.data.MediaEntry =
            dev.xito.player.data.MediaEntry.external(Uri.parse(url), title, isVideo = true).copy(artist = channel, thumb = thumb, live = live)
    }

    /** ¿Es una lista o un canal (varios vídeos) en vez de un solo vídeo? */
    fun isYoutubeList(url: String): Boolean {
        val u = runCatching { Uri.parse(url) }.getOrNull() ?: return false
        if (!isYoutube(u)) return false
        val path = u.path.orEmpty()
        return (u.getQueryParameter("list") != null && u.getQueryParameter("v") == null) || path.startsWith("/playlist") ||
            path.startsWith("/@") || path.startsWith("/channel/") || path.startsWith("/c/") || path.startsWith("/user/")
    }

    private fun flatList(target: String, limit: Int): List<YtVideo> {
        val req = YoutubeDLRequest(target)
            .addOption("--flat-playlist").addOption("--no-warnings").addOption("-J")
            .addOption("--playlist-end", limit.toString())
            // Títulos en el idioma del usuario (si no, YouTube los traduce al inglés).
            .addOption("--extractor-args", "youtube:lang=${java.util.Locale.getDefault().language.ifBlank { "es" }}")
        val out = YoutubeDL.getInstance().execute(req).out
        val o = JSONObject(out.substring(out.indexOf('{')))
        val arr = o.optJSONArray("entries") ?: return emptyList()
        val owner = o.optString("channel").ifBlank { o.optString("uploader") }
        val list = ArrayList<YtVideo>()
        for (i in 0 until arr.length()) {
            val e = arr.optJSONObject(i) ?: continue
            // Un canal puede devolver pestañas (Vídeos, Directos…) en vez de vídeos: se entra en la primera.
            if (e.optString("_type") == "playlist" || (e.optString("ie_key") == "YoutubeTab" && e.optString("id").length != 11)) continue
            val id = e.optString("id").takeIf { it.length == 11 } ?: continue
            val live = e.optString("live_status") == "is_live" || e.optBoolean("is_live", false)
            list += YtVideo(id, e.optString("title").ifBlank { id }, e.optString("channel").ifBlank { e.optString("uploader") }.ifBlank { owner }, e.optDouble("duration", 0.0).toLong(), live,
                e.optString("channel_id").takeIf { it.startsWith("UC") }.orEmpty())
        }
        return list
    }

    /** Busca en YouTube (sin abrir la web): los primeros [count] resultados. */
    suspend fun ytSearch(context: Context, query: String, count: Int = 30): List<YtVideo> = withContext(Dispatchers.IO) {
        init(context)
        val q = query.trim().replace('\n', ' ').take(200)
        if (q.isBlank()) return@withContext emptyList()
        try { flatList("ytsearch$count:$q", count) } catch (e: Exception) { throw ResolveException(friendly(e)) }
    }

    /** Todos los vídeos de una lista o un canal (hasta 200). */
    suspend fun ytList(context: Context, url: String, limit: Int = 200): List<YtVideo> = withContext(Dispatchers.IO) {
        init(context)
        var target = requireSafe(url)
        // Un canal sin pestaña: sus vídeos.
        val u = Uri.parse(target); val path = u.path.orEmpty().trimEnd('/')
        if ((path.startsWith("/@") || path.startsWith("/channel/") || path.startsWith("/c/") || path.startsWith("/user/")) && path.count { it == '/' } <= 2) target = "https://www.youtube.com$path/videos"
        try { flatList(target, limit.coerceIn(1, 200)) } catch (e: Exception) { throw ResolveException(friendly(e)) }
    }

    private fun resolveOnce(url: String, format: String, extractorArgs: String?): Stream {
        val req = YoutubeDLRequest(requireSafe(url))
            .addOption("-f", format)
            .addOption("-S", SORT)
            .addOption("--no-playlist")
            .addOption("--no-warnings")
            .addOption("-J")
        if (extractorArgs != null) req.addOption("--extractor-args", extractorArgs)
        val out = YoutubeDL.getInstance().execute(req).out
        val o = JSONObject(out.substring(out.indexOf('{')))
        val headers = HashMap<String, String>()
        o.optJSONObject("http_headers")?.let { h -> h.keys().forEach { k -> headers[k] = h.getString(k) } }
        var video: String? = null
        var audio: String? = null
        val req2 = o.optJSONArray("requested_formats")
        if (req2 != null && req2.length() > 0) {
            for (i in 0 until req2.length()) {
                val f = req2.getJSONObject(i)
                val hasVideo = f.optString("vcodec", "none") != "none"
                if (hasVideo && video == null) video = f.optString("url") else if (!hasVideo && audio == null) audio = f.optString("url")
                f.optJSONObject("http_headers")?.let { h -> h.keys().forEach { k -> headers[k] = h.getString(k) } }
            }
        } else {
            val single = o.optString("url").takeIf { it.isNotBlank() }
            if (o.optString("vcodec", "") == "none") audio = single else video = single
        }
        if (video == null && audio == null) throw IllegalStateException(I18n.L("Sin formatos"))
        val extractor = o.optString("extractor_key").lowercase()
        return Stream(
            title = o.optString("title").ifBlank { url },
            thumbnail = o.optString("thumbnail").takeIf { it.isNotBlank() },
            videoUrl = video, audioUrl = audio, headers = headers,
            durationMs = (o.optDouble("duration", 0.0) * 1000).toLong(),
            youtubeId = if (extractor.contains("youtube")) o.optString("id").takeIf { it.isNotBlank() } else null,
            uploader = o.optString("uploader").ifBlank { o.optString("channel") },
        )
    }

    /**
     * Saca la dirección real del vídeo. Si falla con YouTube, lo intenta solo de otras formas:
     * 1) con otros "clientes" de YouTube, 2) actualizando yt-dlp, 3) con la versión diaria de yt-dlp.
     * [stage] cuenta qué está haciendo (para enseñarlo en pantalla). [combined]: pedir imagen y sonido en un solo archivo.
     */
    // Direcciones ya sacadas (las de YouTube caducan a las pocas horas): así la siguiente canción empieza al momento.
    private val cache = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, Stream>>()

    /** Saca la dirección de antemano (la siguiente canción de la cola). */
    suspend fun prefetch(context: Context, url: String, audioOnly: Boolean) {
        runCatching { resolve(context, url, audioOnly = audioOnly) }
    }

    /** La dirección guardada de [url] ya no sirve (ha fallado al abrirla): la próxima vez se pide de nuevo. */
    fun forget(url: String) { cache.keys.removeAll { it.startsWith("$url|") } }

    suspend fun resolve(context: Context, url: String, combined: Boolean = false, live: Boolean = false, audioOnly: Boolean = false, stage: (String) -> Unit = {}): Stream = withContext(Dispatchers.IO) {
        val cacheKey = "$url|$combined|$audioOnly"
        // 2.19: una hora como mucho (antes tres). Las direcciones van ligadas a la conexión: al pasar de wifi a datos
        // dejaban de abrir y la canción no cargaba.
        cache[cacheKey]?.let { (at, st) -> if (!live && System.currentTimeMillis() - at < 3600_000L) return@withContext st }
        val result = resolveFresh(context, url, combined, live, audioOnly, stage)
        if (!live) {
            cache[cacheKey] = System.currentTimeMillis() to result
            if (cache.size > 60) cache.entries.minByOrNull { it.value.first }?.let { cache.remove(it.key) }
        }
        result
    }

    private suspend fun resolveFresh(context: Context, url: String, combined: Boolean, live: Boolean, audioOnly: Boolean, stage: (String) -> Unit): Stream = withContext(Dispatchers.IO) {
        // Ahorro de datos: calidad máxima más baja y, si se eligió, solo el sonido (no en directos).
        val saverIndex = when (DataSaver.maxHeight()) { 360 -> 4; 480 -> 3; 720 -> 2; else -> 0 }
        val q = maxOf(Prefs.settings.value.netQuality, saverIndex)
        // Camino rápido (YouTube y YouTube Music): menos de un segundo, sin arrancar yt-dlp.
        if (!live && !combined && isYoutube(Uri.parse(url))) {
            val maxH = listOf(2160, 1080, 720, 480, 360).getOrElse(q) { 2160 }
            runCatching { FastYouTube.resolve(url, audioOnly || DataSaver.audioOnly(), maxH) }.getOrNull()?.let { return@withContext it }
        }
        init(context)
        val fmt = if ((audioOnly || DataSaver.audioOnly()) && !live && !combined) formatFor(q, audioOnly = true) else if (combined) combinedFormat(q) else formatFor(q)
        val first = try { return@withContext resolveOnce(url, fmt, null) } catch (e: Exception) { e }
        val reason = friendly(first)
        if (!isYoutube(Uri.parse(url))) throw ResolveException(reason)
        if (reason == I18n.L("Es un vídeo privado") || reason == I18n.L("El vídeo no está disponible") || reason == I18n.L("El directo aún no ha empezado") || reason == I18n.L("El canal no está emitiendo ahora")) throw ResolveException(reason)
        stage(I18n.L("Probando otra forma de abrirlo…"))
        runCatching { return@withContext resolveOnce(url, fmt, "youtube:player_client=default,tv_simply,web_safari,android_vr,mweb") }
        val lastUpd = Prefs.getString("ytdlpUpdatedAt")?.toLongOrNull() ?: 0
        if (System.currentTimeMillis() - lastUpd > 20 * 60_000L) {
            stage(I18n.L("Actualizando el motor de YouTube…"))
            update(context, force = true)
            runCatching { return@withContext resolveOnce(url, fmt, null) }
        }
        val nightlyAt = Prefs.getString("ytdlpNightlyTriedAt")?.toLongOrNull() ?: 0
        if (System.currentTimeMillis() - nightlyAt > 6 * 3600_000L) {
            Prefs.putString("ytdlpNightlyTriedAt", System.currentTimeMillis().toString())
            stage(I18n.L("Probando la versión más reciente del motor…"))
            update(context, force = true, nightly = true)
            val last = try { return@withContext resolveOnce(url, fmt, null) } catch (e: Exception) { e }
            throw ResolveException(friendly(last))
        }
        throw ResolveException(reason)
    }

    // ------------------------------------------------------------------ Descargas

    data class Download(val id: String, val title: String, val progress: Float, val done: Boolean = false, val failed: Boolean = false, val audio: Boolean)
    val downloads = MutableStateFlow<List<Download>>(emptyList())

    private fun setDownload(d: Download) { downloads.value = downloads.value.filter { it.id != d.id } + d }

    /** Descarga el vídeo (o solo el audio) en la mejor calidad y lo guarda en Películas/ZeroPlayer o Música/ZeroPlayer. */
    suspend fun download(context: Context, url: String, audioOnly: Boolean): Uri? = withContext(Dispatchers.IO) {
        val id = "dl${System.currentTimeMillis()}"
        setDownload(Download(id, url, 0f, audio = audioOnly))
        try {
            init(context)
            val dir = File(context.getExternalFilesDir(null), "downloads/${id}").apply { mkdirs() }
            val req = YoutubeDLRequest(requireSafe(url))
                .addOption("--no-playlist")
                // El identificador va en el nombre para poder usar SponsorBlock con el archivo descargado.
                .addOption("-o", "${dir.absolutePath}/%(title).90B [%(id)s].%(ext)s")
                .addOption("--no-mtime")
            if (audioOnly) req.addOption("-f", "ba/b").addOption("-x").addOption("--audio-format", "mp3").addOption("--audio-quality", "0").addOption("--embed-thumbnail").addOption("--add-metadata")
            else req.addOption("-f", formatFor(Prefs.settings.value.netQuality)).addOption("--merge-output-format", "mp4")
            var title = url
            YoutubeDL.getInstance().execute(req, id) { progress, _, line ->
                if (line.contains("Destination:")) title = line.substringAfterLast('/').substringBeforeLast('.')
                setDownload(Download(id, title, (progress / 100f).coerceIn(0f, 1f), audio = audioOnly))
            }
            val file = dir.listFiles()?.filter { it.isFile && !it.name.endsWith(".part") }?.maxByOrNull { it.length() } ?: throw IllegalStateException(I18n.L("Sin archivo"))
            val uri = publish(context, file, audioOnly)
            dir.deleteRecursively()
            setDownload(Download(id, file.nameWithoutExtension, 1f, done = true, audio = audioOnly))
            uri
        } catch (t: Throwable) {
            setDownload(Download(id, url, 0f, failed = true, audio = audioOnly))
            null
        }
    }

    /** Copia el archivo descargado a la galería/biblioteca del teléfono. */
    private fun publish(context: Context, file: File, audio: Boolean): Uri? {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, file.name)
            put(MediaStore.MediaColumns.MIME_TYPE, if (audio) "audio/mpeg" else "video/mp4")
            if (Build.VERSION.SDK_INT >= 29) {
                put(MediaStore.MediaColumns.RELATIVE_PATH, (if (audio) Environment.DIRECTORY_MUSIC else Environment.DIRECTORY_MOVIES) + "/ZeroPlayer")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
        }
        val collection = if (audio) MediaStore.Audio.Media.EXTERNAL_CONTENT_URI else MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        if (Build.VERSION.SDK_INT < 29) {
            // Android 9 o anterior: se copia a la carpeta pública directamente.
            val dest = File(Environment.getExternalStoragePublicDirectory(if (audio) Environment.DIRECTORY_MUSIC else Environment.DIRECTORY_MOVIES), "ZeroPlayer").apply { mkdirs() }.resolve(file.name)
            file.copyTo(dest, overwrite = true)
            android.media.MediaScannerConnection.scanFile(context, arrayOf(dest.absolutePath), null, null)
            return Uri.fromFile(dest)
        }
        val uri = resolver.insert(collection, values) ?: return null
        resolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
        values.clear(); values.put(MediaStore.MediaColumns.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
        return uri
    }
}

/**
 * Salta patrocinios y otros tramos de los vídeos de YouTube con la API oficial de SponsorBlock (https://sponsor.ajay.app).
 * Los datos son de la comunidad de SponsorBlock, con licencia CC BY-NC-SA 4.0 (se cita en Ajustes y en la web).
 */
object SponsorBlock {
    data class Segment(val start: Long, val end: Long, val category: String)

    /** Categoría de SponsorBlock y su nombre (en español; se traduce al mostrarlo). */
    val CATEGORIES = listOf(
        "sponsor" to "Patrocinios", "selfpromo" to "Autopromoción", "interaction" to "Recordatorios de suscribirse",
        "intro" to "Intros", "outro" to "Créditos finales", "music_offtopic" to "Partes sin música (en vídeos musicales)",
        "preview" to "Avances y resúmenes", "filler" to "Relleno",
    )

    const val SITE = "https://sponsor.ajay.app"
    private const val API = "$SITE/api/skipSegments/"
    private val VIDEO_ID = Regex("[A-Za-z0-9_-]{11}")
    // Los últimos vídeos consultados (al volver a uno no se pregunta otra vez).
    private val cache = object : LinkedHashMap<String, List<Segment>>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<Segment>>) = size > 60
    }

    suspend fun segments(id: String, mask: Int): List<Segment> = withContext(Dispatchers.IO) {
        val cats = CATEGORIES.filterIndexed { i, _ -> mask and (1 shl i) != 0 }.map { it.first }
        if (cats.isEmpty() || !VIDEO_ID.matches(id)) return@withContext emptyList()
        val key = "$id:$mask"
        synchronized(cache) { cache[key] }?.let { return@withContext it }
        val found: List<Segment>? = runCatching {
            // Privacidad (lo que recomienda SponsorBlock): no se envía el vídeo, solo los 4 primeros caracteres de su
            // huella SHA-256. El servidor contesta con los tramos de todos los vídeos que empiezan igual y aquí se coge el nuestro.
            val prefix = java.security.MessageDigest.getInstance("SHA-256").digest(id.toByteArray())
                .joinToString("") { "%02x".format(it) }.take(4)
            fun enc(v: String) = java.net.URLEncoder.encode(v, "UTF-8")
            val url = API + prefix + "?categories=" + enc(cats.joinToString(",", "[", "]") { "\"$it\"" }) +
                "&actionTypes=" + enc("[\"skip\"]") + "&service=YouTube"
            val c = java.net.URL(url).openConnection() as java.net.HttpURLConnection
            c.connectTimeout = 6000; c.readTimeout = 8000
            c.setRequestProperty("User-Agent", "ZeroPlayer/${dev.xito.player.BuildConfig.VERSION_NAME} (Android)")
            c.setRequestProperty("Accept", "application/json")
            when (c.responseCode) {
                404 -> emptyList() // ningún vídeo con ese principio tiene tramos
                200 -> {
                    val arr = org.json.JSONArray(c.inputStream.bufferedReader().use { it.readText() })
                    val mine = (0 until arr.length()).map { arr.getJSONObject(it) }.firstOrNull { it.optString("videoID") == id }
                    val segs = mine?.optJSONArray("segments")
                    if (segs == null) emptyList() else (0 until segs.length()).map { segs.getJSONObject(it) }.mapNotNull { o ->
                        if (o.optString("actionType", "skip") != "skip") return@mapNotNull null
                        val seg = o.optJSONArray("segment") ?: return@mapNotNull null
                        Segment((seg.getDouble(0) * 1000).toLong(), (seg.getDouble(1) * 1000).toLong(), o.optString("category"))
                    }.filter { it.end - it.start > 1000 && it.category in cats }.sortedBy { it.start }
                }
                else -> null // fallo del servidor: no se guarda, se volverá a intentar
            }
        }.getOrNull()
        if (found != null) synchronized(cache) { cache[key] = found }
        found.orEmpty()
    }

    fun label(category: String) = when (category) {
        "silence" -> "Silencio"
        "music_offtopic" -> "Parte sin música"
        else -> CATEGORIES.firstOrNull { it.first == category }?.second ?: category
    }
}
