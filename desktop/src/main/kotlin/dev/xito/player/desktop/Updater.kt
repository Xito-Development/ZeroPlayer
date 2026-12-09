package dev.xito.player.desktop

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.URI
import kotlin.system.exitProcess

/** Busca versiones nuevas en las Releases de GitHub, descarga el instalador y lo ejecuta en silencio. */
object Updater {
    sealed interface Status {
        data object Idle : Status
        /** [sha256]: huella del instalador que publica GitHub, para comprobar que llega intacto. */
        data class Available(val version: String, val url: String, val notes: String, val sha256: String? = null) : Status
        data class Downloading(val version: String, val progress: Float, val done: Long = 0, val total: Long = 0, val speed: Long = 0) : Status
        data class Ready(val version: String, val file: File) : Status
        data class Failed(val message: String) : Status
        data object UpToDate : Status
    }
    val status = MutableStateFlow<Status>(Status.Idle)

    private fun parts(v: String) = v.removePrefix("v").split('.', '-').map { p -> p.takeWhile { it.isDigit() }.toIntOrNull() ?: 0 }
    private fun newer(a: String, b: String): Boolean {
        val x = parts(a); val y = parts(b)
        for (i in 0 until maxOf(x.size, y.size)) { val d = x.getOrElse(i) { 0 } - y.getOrElse(i) { 0 }; if (d != 0) return d > 0 }
        return false
    }

    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)
    private var job: kotlinx.coroutines.Job? = null

    /**
     * Nombre actual del repositorio (usuario/nombre). Si la organización o el repositorio se renombran, se toma el nombre
     * nuevo de la respuesta de GitHub al preguntar por el ID ([AppInfo.repoId], que nunca cambia).
     */
    @Volatile private var liveRepo: String? = null
    private val repo: String get() = liveRepo ?: AppInfo.repo

    /** Primero por el ID del repositorio (no cambia con un renombre); si no, por el nombre (GitHub redirige los viejos). */
    private fun viaApi(): Status {
        val urls = buildList {
            if (AppInfo.repoId > 0) add("https://api.github.com/repositories/${AppInfo.repoId}/releases/latest")
            add("https://api.github.com/repos/${AppInfo.repo}/releases/latest")
        }
        var last: Throwable = IllegalStateException("api")
        for (u in urls) {
            try { return viaApi(u) } catch (e: SecurityException) { throw e } catch (e: Exception) { last = e }
        }
        throw last
    }

    private fun viaApi(url: String): Status {
        val c = GitHub.open(url, accept = "application/vnd.github+json")
        try {
            if (c.responseCode != 200) error("api ${c.responseCode}")
            val j = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
            // Solo la respuesta por ID dice con seguridad cuál es el repositorio de verdad (un nombre viejo lo podría reclamar otro).
            if ("/repositories/" in url) Regex("^https://github\\.com/([A-Za-z0-9._-]+/[A-Za-z0-9._-]+)/releases/").find(j.optString("html_url"))?.let { liveRepo = it.groupValues[1] }
            val tag = j.getString("tag_name").removePrefix("v")
            val assets = j.getJSONArray("assets")
            val exe = (0 until assets.length()).map { assets.getJSONObject(it) }.firstOrNull { it.getString("name").endsWith(".exe", true) } ?: return Status.UpToDate
            return if (newer(tag, AppInfo.version)) Status.Available(tag, exe.getString("browser_download_url"), j.optString("body"), exe.optString("digest").takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:"))
            else Status.UpToDate
        } finally { c.disconnect() }
    }

    /** Sin la API (si GitHub dice "demasiadas consultas"): etiqueta por redirección y novedades de changelog.json. */
    private fun viaWeb(): Status {
        val tag = GitHub.latestTag(repo) ?: error("tag")
        val v = tag.removePrefix("v")
        if (!newer(v, AppInfo.version)) return Status.UpToDate
        val base = "https://github.com/$repo/releases/download/$tag"
        val sums = runCatching { GitHub.readText("$base/SHA256SUMS-windows.txt") }.getOrNull()
        // Versiones solo para el móvil o la tele: no traen el instalador de Windows, así que no hay nada nuevo aquí.
        if (sums == null && runCatching { GitHub.readText("$base/SHA256SUMS.txt") }.isSuccess) return Status.UpToDate
        val sha = runCatching { GitHub.sumFor(sums ?: "", "ZeroPlayer-Setup.exe") }.getOrNull()
        val notes = runCatching {
            val arr = org.json.JSONArray(GitHub.readText("https://raw.githubusercontent.com/$repo/main/changelog.json"))
            val e = (0 until arr.length()).map { arr.getJSONObject(it) }.firstOrNull { it.optString("version") == v } ?: arr.getJSONObject(0)
            val items = e.getJSONArray("items").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
            val ti = e.getJSONObject("title")
            "## ${ti.optString("en")} · ${ti.optString("es")}\n\n" + items.joinToString("\n") { "- " + it.optString("en") } +
                "\n\n<details><summary>Español</summary>\n\n" + items.joinToString("\n") { "- " + it.optString("es") } + "\n\n</details>"
        }.getOrDefault("")
        return Status.Available(v, "$base/ZeroPlayer-Setup.exe", notes, sha)
    }

    suspend fun check(manual: Boolean = false) = withContext(Dispatchers.IO) {
        if (AppInfo.repo.isBlank()) { if (manual) status.value = Status.Failed(t("Esta compilación no tiene repositorio de actualizaciones", "This build has no update repository")); return@withContext }
        val cur = status.value
        if (cur is Status.Downloading || cur is Status.Ready) return@withContext
        val r = runCatching { viaApi() }.recoverCatching { viaWeb() }
        r.onSuccess { st -> if (st is Status.Available || manual) status.value = st }
         .onFailure { if (manual) status.value = Status.Failed(t("No se pudo comprobar: sin conexión o GitHub no responde", "Couldn't check: offline or GitHub isn't responding")) }
    }

    /** La descarga va aparte: no se corta aunque se cierre la tarjeta. */
    fun startDownload() { synchronized(this) { if (job?.isActive == true) return; job = scope.launch { download() } } }

    fun webUrl() = "https://github.com/$repo/releases/latest"

    suspend fun download() = withContext(Dispatchers.IO) {
        val a = status.value as? Status.Available ?: return@withContext
        status.value = Status.Downloading(a.version, 0f)
        runCatching {
            require(GitHub.trusted(a.url)) { "origen" }
            // Carpeta temporal nueva y solo nuestra: otro programa no puede cambiar el instalador antes de abrirlo.
            val dir = java.nio.file.Files.createTempDirectory("zeroplayer-update").toFile()
            val out = File(dir, "ZeroPlayer-Setup-${a.version.filter { it.isLetterOrDigit() || it == '.' }}.exe")
            val start = System.currentTimeMillis(); var lastAt = 0L
            val hash = GitHub.download(a.url, out) { done, total ->
                val now = System.currentTimeMillis()
                if (now - lastAt > 80) {
                    lastAt = now
                    val tt = if (total > 0) total else done.coerceAtLeast(1)
                    status.value = Status.Downloading(a.version, (done.toFloat() / tt).coerceIn(0f, 1f), done, tt, done * 1000 / (now - start).coerceAtLeast(1))
                }
            }
            // 2.20 · La lista de huellas tiene que venir FIRMADA con la clave de ZeroPlayer (la misma que firma la app de
            // Android, que nunca está en GitHub): así nadie puede colar otro instalador aunque llegue a publicar en la Release.
            val signed = signedSum(a.url.substringBeforeLast('/'))
            if (signed == null) { out.delete(); error(t("No se pudo comprobar la firma de la actualización", "Couldn't verify the update's signature")) }
            if (!signed.equals(hash, true) || (a.sha256 != null && !a.sha256.equals(hash, true))) { out.delete(); error(t("La actualización llegó dañada", "The update arrived damaged")) }
            if (out.inputStream().use { val b = ByteArray(2); it.read(b); String(b) } != "MZ") { out.delete(); error(t("El archivo no es un instalador", "The file isn't an installer")) }
            status.value = Status.Ready(a.version, out)
        }.onFailure { e -> status.value = Status.Failed(t("La descarga falló. ", "Download failed. ") + (e.message?.takeIf { it.length < 80 && !it.startsWith("HTTP") && it != "origen" } ?: t("Comprueba la conexión", "Check your connection"))) }
    }

    /** Clave pública de ZeroPlayer (RSA, la del certificado 4348f73f…efb1b con el que se firma también la APK). */
    private const val UPDATE_KEY = "MIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEAtlpPfhCEZv4qThfuu8oVfuJvHV2mDdsN7Z0krni/5pOhlhFFbmDsy1kSKzgb+2rpiMNiHxeBYcve2rBk+PQYCrjZZFUxnGtFwbnLD9hgtQcyoZovuxwJoyha8HYPWw9bajIwKfRJ8melR82O5V6yaEriAguF1688UFWeSE5dhgc3VItUw37IAx0vViN0E4N7fY4TbOypi94JSaDJ1QA3EPl6lperlaem9yEEikrK4yT0ioy0BLr3xatuPEf5PnqlAHyeaLItP0H4pYCdiBbyeaKNX8LBneHRqxwsyTy0cduEQBj49Vq/9bGv5LLJlEU29AX2xyBy+A5oLhnIs7iTkwIDAQAB"

    /** Huella del instalador según la lista firmada de esa versión (null si falta o la firma no vale). */
    private fun signedSum(base: String): String? = runCatching {
        require(GitHub.trusted("$base/SHA256SUMS-windows.txt"))
        val sums = GitHub.readText("$base/SHA256SUMS-windows.txt")
        val sig = java.util.Base64.getMimeDecoder().decode(GitHub.readText("$base/SHA256SUMS-windows.sig").trim())
        val key = java.security.KeyFactory.getInstance("RSA").generatePublic(java.security.spec.X509EncodedKeySpec(java.util.Base64.getDecoder().decode(UPDATE_KEY)))
        val ok = java.security.Signature.getInstance("SHA256withRSA").run { initVerify(key); update(sums.toByteArray(Charsets.ISO_8859_1)); verify(sig) }
        if (ok) GitHub.sumFor(sums, "ZeroPlayer-Setup.exe") else null
    }.getOrNull()

    /** Novedades de la Release (generada desde changelog.json): título y líneas en el idioma del sistema. */
    fun notesFor(body: String): Pair<String, List<String>> {
        val lines = body.lines().map { it.trim() }
        val title = lines.firstOrNull { it.startsWith("## ") }?.removePrefix("## ").orEmpty()
        val split = lines.indexOfFirst { it.startsWith("<details") }
        val en = (if (split >= 0) lines.subList(0, split) else lines).filter { it.startsWith("- ") }.map { it.removePrefix("- ") }
        val es = if (split >= 0) lines.subList(split, lines.size).filter { it.startsWith("- ") }.map { it.removePrefix("- ") } else emptyList()
        val parts = title.split(" · ")
        val t = if (parts.size == 2) (if (isSpanish) parts[1] else parts[0]) else title
        return t to (if (isSpanish && es.isNotEmpty()) es else en.ifEmpty { es })
    }

    /** El instalador se ejecuta sin preguntas, cierra ZeroPlayer, lo actualiza y lo vuelve a abrir. */
    fun install() {
        val r = status.value as? Status.Ready ?: return
        runCatching {
            ProcessBuilder(r.file.absolutePath, "/SILENT", "/SUPPRESSMSGBOXES", "/NORESTART", "/CLOSEAPPLICATIONS").start()
            Engine.release()
            exitProcess(0)
        }.onFailure { status.value = Status.Failed(t("No se pudo abrir el instalador", "Couldn't open the installer")) }
    }
}
