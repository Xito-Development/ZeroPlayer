package dev.xito.player.desktop

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/** Saca la dirección real del vídeo de YouTube y otras webs con yt-dlp (como YTDLnis). */
object Resolver {
    data class Stream(val title: String, val uploader: String?, val video: String, val audio: String?, val headers: Map<String, String>, val isVideo: Boolean)

    private val direct = Regex("""\.(mp4|mkv|webm|mov|m3u8|mpd|mp3|flac|m4a|aac|ogg|opus|wav|ts)(\?.*)?$""", RegexOption.IGNORE_CASE)
    /** Seguridad: solo direcciones web normales (nada que yt-dlp pudiera tomar por una opción). */
    fun isSafeWebUrl(url: String): Boolean {
        if (url.length > 4096 || url.any { it.isWhitespace() || it.code < 32 }) return false
        val u = runCatching { java.net.URI(url) }.getOrNull() ?: return false
        val scheme = u.scheme?.lowercase() ?: return false
        return (scheme == "http" || scheme == "https") && !u.host.isNullOrBlank()
    }

    /** ¿Es una página de vídeo (YouTube, Twitch, Dailymotion, Kick) y no una emisión directa? */
    fun isWebVideo(url: String): Boolean {
        val host = runCatching { java.net.URI(url).host.orEmpty().lowercase() }.getOrDefault("")
        return listOf("youtube.", "youtu.be", "twitch.tv", "dailymotion.", "kick.com").any { it in host }
    }

    fun needsResolve(url: String) = isSafeWebUrl(url) && !direct.containsMatchIn(url)

    fun exe(): String? {
        // Copia que se puede actualizar sin permisos de administrador; si no, la que viene con la app.
        userCopy().takeIf { it.exists() }?.let { return it.absolutePath }
        resourcesDir?.resolve("yt-dlp.exe")?.takeIf { it.exists() }?.let { return it.absolutePath }
        return listOf("yt-dlp", "yt-dlp.exe").firstOrNull { name ->
            System.getenv("PATH").orEmpty().split(File.pathSeparator).any { File(it, name).canExecute() }
        }
    }
    private fun userCopy() = File(System.getProperty("user.home"), ".zeroplayer/yt-dlp.exe")

    /** Motor de JavaScript que yt-dlp necesita para YouTube (QuickJS, va dentro de la app). */
    private fun jsRuntime(): String? = resourcesDir?.resolve("qjs.exe")?.takeIf { it.exists() }?.absolutePath

    private fun baseArgs(): List<String> = buildList { jsRuntime()?.let { add("--js-runtimes"); add("quickjs:$it") } }

    private fun run(vararg args: String): String {
        val exe = exe() ?: throw IllegalStateException(t("Falta yt-dlp", "yt-dlp is missing"))
        val p = ProcessBuilder(listOf(exe) + baseArgs() + args).redirectErrorStream(false).start()
        // La salida de errores se lee a la vez: si se llena, yt-dlp se quedaría parado esperando.
        val err = StringBuilder()
        val t = Thread { runCatching { p.errorStream.bufferedReader().forEachLine { err.appendLine(it) } } }.apply { isDaemon = true; start() }
        val out = p.inputStream.bufferedReader().readText()
        val code = p.waitFor(); t.join(2000)
        if (code != 0 && out.isBlank()) throw IllegalStateException(err.lines().lastOrNull { it.contains("ERROR") } ?: err.toString().takeLast(300))
        return out
    }

    private fun format(): String {
        val h = minOf(when (Settings.values.value.netQuality) { 1 -> 1080; 2 -> 720; else -> 4320 }, saverMaxHeight() ?: 4320)
        // Si las pistas separadas no van, mejor un HLS con todo junto (hasta 1080p) que el MP4 de 360p.
        return "bv*[height<=?$h][vcodec!*=av01]+ba/b[height<=?$h][protocol^=m3u8][vcodec!=none][acodec!=none]/bv*[height<=?$h]+ba/b[height<=?$h]/b"
    }

    private fun combinedFormat(): String {
        val h = minOf(when (Settings.values.value.netQuality) { 1 -> 1080; 2 -> 720; else -> 4320 }, saverMaxHeight() ?: 4320)
        return "b[height<=?$h][protocol^=m3u8][vcodec!=none][acodec!=none]/b[height<=?$h][vcodec!=none][acodec!=none]/b[vcodec!=none][acodec!=none]/b"
    }

    fun isYoutube(url: String) = runCatching { java.net.URI(url).host.orEmpty().lowercase() }.getOrDefault("").let { "youtube.com" in it || "youtu.be" in it }

    /** Error de yt-dlp en palabras entendibles. */
    fun friendly(e: Throwable): String {
        val raw = (e.message ?: "").lines().firstOrNull { it.contains("ERROR") } ?: e.message.orEmpty()
        val m = raw.lowercase()
        return when {
            "sign in to confirm" in m || "not a bot" in m -> t("YouTube pide confirmar que no eres un robot. Prueba más tarde o con otra red", "YouTube wants to confirm you're not a bot. Try later or on another network")
            "private video" in m -> t("Es un vídeo privado", "This video is private")
            "video unavailable" in m || "has been removed" in m -> t("El vídeo no está disponible", "The video is unavailable")
            "not currently live" in m || "is offline" in m || "not live" in m || "live event will begin" in m -> t("El canal no está emitiendo ahora", "The channel isn't live right now")
            "unsupported url" in m -> t("Esta web no es compatible", "This site isn't supported")
            "unable to download" in m || "timed out" in m || "getaddrinfo" in m || "connection" in m -> t("No hay conexión o la web no responde", "No connection or the site isn't responding")
            raw.isBlank() -> t("No se pudo abrir el enlace", "Couldn't open the link")
            else -> raw.substringAfter("ERROR:").trim().take(180)
        }
    }

    private fun parse(url: String, fmt: String, extractorArgs: String?): Stream {
        val args = buildList {
            add("-J"); add("--no-playlist"); add("--no-warnings"); add("-f"); add(fmt)
            // Más resolución y fps primero, e imagen normal antes que HDR (el HDR sale lavado en muchas pantallas).
            add("-S"); add("res,fps,hdr:sdr,vcodec:vp9,acodec:opus")
            if (extractorArgs != null) { add("--extractor-args"); add(extractorArgs) }
            // "--" marca el final de las opciones: lo que va detrás siempre es el enlace.
            add("--"); add(url)
        }
        val j = JSONObject(run(*args.toTypedArray()).let { it.substring(it.indexOf('{').coerceAtLeast(0)) })
        val headers = HashMap<String, String>()
        j.optJSONObject("http_headers")?.let { h -> h.keys().forEach { headers[it] = h.getString(it) } }
        val req = j.optJSONArray("requested_formats")
        var video: String? = null; var audio: String? = null
        if (req != null && req.length() > 0) {
            for (i in 0 until req.length()) {
                val f = req.getJSONObject(i)
                if (f.optString("vcodec", "none") != "none") video = f.getString("url") else audio = f.getString("url")
            }
        }
        if (video == null && audio != null) { video = audio; audio = null }
        if (video == null) video = j.getString("url")
        val isVideo = j.optString("vcodec", "x") != "none" || (req != null && req.length() > 1)
        return Stream(j.optString("title", url), j.optString("uploader").ifBlank { null }, video!!, audio, headers, isVideo)
    }

    /** Qué está haciendo mientras abre un enlace (se enseña en pantalla). */
    val stage = MutableStateFlow<String?>(null)

    /**
     * Saca la dirección real. Si YouTube falla, lo intenta solo de otras formas: otros clientes de YouTube,
     * actualizando yt-dlp y, por último, con su versión diaria.
     */
    // ---- YouTube: búsqueda y listas ----
    data class YtVideo(val id: String, val title: String, val channel: String, val durationSec: Long, val live: Boolean) {
        val url get() = "https://www.youtube.com/watch?v=$id"
        val thumb get() = "https://i.ytimg.com/vi/$id/hqdefault.jpg"
        fun item() = Item(url, title, channel.ifBlank { null }, video = true, remote = true, live = live, art = thumb)
    }

    fun isYoutubeList(url: String): Boolean {
        val u = runCatching { java.net.URI(url) }.getOrNull() ?: return false
        if (!isYoutube(url)) return false
        val path = u.path.orEmpty(); val q = u.rawQuery.orEmpty()
        return ("list=" in q && "v=" !in q) || path.startsWith("/playlist") || path.startsWith("/@") || path.startsWith("/channel/") || path.startsWith("/c/") || path.startsWith("/user/")
    }

    private fun flatList(target: String, limit: Int): List<YtVideo> {
        val lang = java.util.Locale.getDefault().language.ifBlank { "es" }
        val out = run("--flat-playlist", "--no-warnings", "-J", "--playlist-end", limit.toString(), "--extractor-args", "youtube:lang=$lang", "--", target)
        val o = JSONObject(out.substring(out.indexOf('{')))
        val arr = o.optJSONArray("entries") ?: return emptyList()
        val owner = o.optString("channel").ifBlank { o.optString("uploader") }
        return (0 until arr.length()).mapNotNull { i ->
            val e = arr.optJSONObject(i) ?: return@mapNotNull null
            val id = e.optString("id").takeIf { it.length == 11 } ?: return@mapNotNull null
            YtVideo(id, e.optString("title").ifBlank { id }, e.optString("channel").ifBlank { e.optString("uploader") }.ifBlank { owner },
                e.optDouble("duration", 0.0).let { if (it.isNaN()) 0L else it.toLong() }, e.optString("live_status") == "is_live" || e.optBoolean("is_live", false))
        }
    }

    suspend fun ytSearch(query: String, count: Int = 30): List<YtVideo> = withContext(Dispatchers.IO) {
        val q = query.trim().replace('\n', ' ').take(200)
        if (q.isBlank()) emptyList() else try { flatList("ytsearch$count:$q", count) } catch (e: Exception) { throw IllegalStateException(friendly(e)) }
    }

    suspend fun ytList(url: String): List<YtVideo> = withContext(Dispatchers.IO) {
        require(isSafeWebUrl(url))
        var target = url
        val path = runCatching { java.net.URI(url).path.orEmpty().trimEnd('/') }.getOrDefault("")
        if ((path.startsWith("/@") || path.startsWith("/channel/") || path.startsWith("/c/") || path.startsWith("/user/")) && path.count { it == '/' } <= 2) target = "https://www.youtube.com$path/videos"
        try { flatList(target, 200) } catch (e: Exception) { throw IllegalStateException(friendly(e)) }
    }

    suspend fun resolve(url: String, combined: Boolean = false): Stream = withContext(Dispatchers.IO) {
        require(isSafeWebUrl(url)) { t("Enlace no válido", "Invalid link") }
        val fmt = if (combined) combinedFormat() else format()
        // Camino rápido (menos de un segundo, sin arrancar yt-dlp).
        if (!combined && isYoutube(url)) {
            val h = minOf(when (Settings.values.value.netQuality) { 1 -> 1080; 2 -> 720; else -> 4320 }, saverMaxHeight() ?: 4320)
            runCatching { FastYouTube.resolve(url, h, audioOnly = url.startsWith("https://music.youtube.com/")) }.getOrNull()?.let { return@withContext it }
        }
        try {
            val first = runCatching { parse(url, fmt, null) }
            first.getOrNull()?.let { return@withContext it }
            val err = first.exceptionOrNull()!!
            val reason = friendly(err)
            if (!isYoutube(url) || reason == t("Es un vídeo privado", "This video is private") || reason == t("El vídeo no está disponible", "The video is unavailable") || reason == t("El canal no está emitiendo ahora", "The channel isn't live right now")) throw IllegalStateException(reason)
            stage.value = t("Probando otra forma de abrirlo…", "Trying another way…")
            runCatching { parse(url, fmt, "youtube:player_client=default,tv_simply,web_safari,android_vr,mweb") }.getOrNull()?.let { return@withContext it }
            stage.value = t("Actualizando el motor de YouTube…", "Updating the YouTube engine…")
            selfUpdate(force = true)
            runCatching { parse(url, fmt, null) }.getOrNull()?.let { return@withContext it }
            stage.value = t("Probando la versión más reciente del motor…", "Trying the newest engine…")
            selfUpdate(force = true, nightly = true)
            runCatching { parse(url, fmt, null) }.getOrElse { throw IllegalStateException(friendly(it)) }
        } finally { stage.value = null }
    }

    data class Download(val id: Long, val title: String, val progress: Float, val done: Boolean = false, val failed: Boolean = false)
    val downloads = MutableStateFlow<List<Download>>(emptyList())

    /** Descarga a Vídeos/ZeroPlayer o Música/ZeroPlayer. Sin FFmpeg: elige formatos que no necesitan unirse. */
    suspend fun download(url: String, audioOnly: Boolean) = withContext(Dispatchers.IO) {
        val id = System.currentTimeMillis()
        fun set(d: Download) { downloads.value = downloads.value.filter { it.id != id } + d }
        set(Download(id, url, 0f))
        runCatching {
            val home = File(System.getProperty("user.home"))
            val dir = home.resolve(if (audioOnly) "Music/ZeroPlayer" else "Videos/ZeroPlayer").apply { mkdirs() }
            val exe = exe() ?: error("yt-dlp")
            val fmt = if (audioOnly) "ba[ext=m4a]/ba" else "b[ext=mp4]/b"
            require(isSafeWebUrl(url))
            val p = ProcessBuilder(listOf(exe) + baseArgs() + listOf("--newline", "--no-playlist", "-f", fmt, "-o", dir.absolutePath + File.separator + "%(title).90B [%(id)s].%(ext)s", "--", url)).redirectErrorStream(true).start()
            var title = url
            p.inputStream.bufferedReader().forEachLine { line ->
                Regex("""Destination: (.+)$""").find(line)?.let { title = File(it.groupValues[1]).nameWithoutExtension }
                Regex("""\[download]\s+([\d.]+)%""").find(line)?.let { set(Download(id, title, it.groupValues[1].toFloat() / 100f)) }
            }
            if (p.waitFor() != 0) error("exit")
            set(Download(id, title, 1f, done = true))
            Library.scan()
        }.onFailure { set(Download(id, url, 0f, failed = true)) }
    }

    /** Versión de yt-dlp en uso y resultado de la última actualización (para Ajustes). */
    val version = MutableStateFlow<String?>(null)
    val updateMessage = MutableStateFlow<String?>(null)
    private val updateLock = Any()

    fun readVersion() { runCatching { version.value = run("--version").trim().lines().firstOrNull() } }

    /**
     * yt-dlp cambia a menudo para seguir funcionando con YouTube: se actualiza solo una vez al día (o al momento con [force]).
     * Primero con su propio "-U"; si no puede, se baja de GitHub y se comprueba con la huella oficial.
     */
    suspend fun selfUpdate(force: Boolean = false, nightly: Boolean = false) = withContext(Dispatchers.IO) {
        synchronized(updateLock) {
            val msg = runCatching {
                val bundled = resourcesDir?.resolve("yt-dlp.exe")?.takeIf { it.exists() }
                val copy = userCopy()
                if (!copy.exists()) {
                    if (bundled == null) return@runCatching null
                    copy.parentFile.mkdirs(); bundled.copyTo(copy, overwrite = true)
                }
                if (!force && System.currentTimeMillis() - copy.lastModified() < 24 * 3600_000L) return@runCatching null
                val before = runCatching { run("--version").trim() }.getOrNull()
                val args = if (nightly) listOf("--update-to", "nightly") else listOf("-U")
                val p = ProcessBuilder(listOf(copy.absolutePath) + args).redirectErrorStream(true).start()
                val out = p.inputStream.bufferedReader().readText(); p.waitFor()
                var after = runCatching { run("--version").trim() }.getOrNull()
                if (after == null || (after == before && !out.contains("up to date", true) && !out.contains("up-to-date", true))) {
                    // Plan B: descarga directa desde GitHub, comprobada con SHA2-256SUMS.
                    val repo = if (nightly) "yt-dlp/yt-dlp-nightly-builds" else "yt-dlp/yt-dlp"
                    val tag = GitHub.latestTag(repo) ?: error(t("GitHub no responde", "GitHub isn't responding"))
                    val base = "https://github.com/$repo/releases/download/$tag"
                    val tmp = File(copy.parentFile, "yt-dlp.new.exe")
                    val hash = GitHub.download("$base/yt-dlp.exe", tmp)
                    val want = GitHub.sumFor(GitHub.readText("$base/SHA2-256SUMS"), "yt-dlp.exe")
                    if (want == null || !want.equals(hash, true)) { tmp.delete(); error(t("La descarga no coincide con la huella oficial", "Download doesn't match the official checksum")) }
                    val bak = File(copy.parentFile, "yt-dlp.bak.exe"); bak.delete(); copy.renameTo(bak)
                    tmp.renameTo(copy)
                    after = runCatching { run("--version").trim() }.getOrNull()
                    if (after == null) { copy.delete(); bak.renameTo(copy); error(t("La versión nueva no arranca", "The new version doesn't start")) }
                    bak.delete()
                }
                copy.setLastModified(System.currentTimeMillis())
                version.value = after
                if (after == before) t("Ya tienes la última versión ({0})", "Already up to date ({0})").replace("{0}", after ?: "") else t("Actualizado a {0}", "Updated to {0}").replace("{0}", after ?: "")
            }.getOrElse { e -> t("No se pudo actualizar: ", "Couldn't update: ") + (e.message ?: "").take(120) }
            if (msg != null) updateMessage.value = msg
        }
    }
}
