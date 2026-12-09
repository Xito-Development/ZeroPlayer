package dev.xito.player.data

import android.content.Context
import android.content.Intent
import android.app.PendingIntent
import androidx.core.content.FileProvider
import dev.xito.player.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Actualizaciones desde las "Releases" del repositorio público de GitHub.
 * El repositorio (usuario/nombre) lo pone GitHub Actions al compilar; sin él, no hace nada.
 */
object Updater {
    sealed interface State {
        data object Idle : State
        data object Checking : State
        data object UpToDate : State
        /** [sha256]: huella que publica GitHub para el archivo (si la da), para comprobar que llega intacto. */
        data class Available(val version: String, val notes: String, val url: String, val sha256: String? = null) : State
        /** [done]/[total] en bytes y [speed] en bytes por segundo. */
        data class Downloading(val version: String, val progress: Float, val done: Long = 0, val total: Long = 0, val speed: Long = 0) : State
        data class Ready(val version: String, val file: File) : State
        /** Instalando: 0 preparando · 1 esperando a que pulses «Instalar» en Android · 2 instalando. */
        data class Installing(val version: String, val file: File, val stage: Int, val progress: Float) : State
        data class Failed(val reason: String) : State
    }

    val state = MutableStateFlow<State>(State.Idle)
    /**
     * Repositorio (usuario/nombre). Si la organización o el repositorio cambian de nombre, se guarda el nombre actual
     * que devuelve GitHub al preguntar por el ID ([BuildConfig.UPDATE_REPO_ID], que nunca cambia).
     */
    val repo: String get() = Prefs.getString("updateRepoLive")?.takeIf { it.contains('/') } ?: BuildConfig.UPDATE_REPO
    val configured: Boolean get() = repo.contains('/')

    /** Saca "usuario/nombre" de un enlace tipo https://github.com/usuario/nombre/releases/tag/v1.2.3 y lo recuerda. */
    private fun rememberRepo(htmlUrl: String) {
        val m = Regex("^https://github\\.com/([A-Za-z0-9._-]+/[A-Za-z0-9._-]+)/releases/").find(htmlUrl) ?: return
        val name = m.groupValues[1]
        if (name != repo) Prefs.putString("updateRepoLive", name)
    }

    /** "v1.2.10" → [1, 2, 10]. */
    private fun parts(v: String) = v.removePrefix("v").split('.', '-', '+').map { p -> p.takeWhile { it.isDigit() }.toIntOrNull() ?: 0 }

    /** ¿[a] es una versión más nueva que [b]? Compara número a número: 1.2.0 > 1.1.8, 1.10.0 > 1.9.3. */
    fun newer(a: String, b: String): Boolean {
        val x = parts(a); val y = parts(b)
        for (i in 0 until maxOf(x.size, y.size)) { val d = x.getOrElse(i) { 0 } - y.getOrElse(i) { 0 }; if (d != 0) return d > 0 }
        return false
    }

    /** Última vez que se miró si había versión nueva (para no preguntar a GitHub en cada vuelta a la app). */
    val lastCheck: Long get() = Prefs.getString("updateCheckedAt")?.toLongOrNull() ?: 0

    /** Las descargas van en su propio ámbito: no se cortan al cerrar el aviso, girar la pantalla o salir de Ajustes. */
    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)
    private var downloadJob: kotlinx.coroutines.Job? = null

    /** Nombre del archivo de la APK para este teléfono. */
    private fun apkName(): String {
        val abis = android.os.Build.SUPPORTED_ABIS.orEmpty()
        // ZeroPlayer TV tiene sus propias APK (otra app): ZeroPlayer-TV-….apk
        val prefix = if (BuildConfig.IS_TV) "ZeroPlayer-TV-" else "ZeroPlayer-"
        return if (abis.any { it == "arm64-v8a" } || abis.none { it.startsWith("armeabi") }) "${prefix}arm64-v8a.apk" else "${prefix}armeabi-v7a.apk"
    }

    /** Las APK de esta app (móvil o TV), sin mezclar unas con otras. */
    private fun mine(name: String) = name.endsWith(".apk") && name.startsWith("ZeroPlayer-TV-") == BuildConfig.IS_TV

    /**
     * Busca la última versión con la API de GitHub (trae notas y huella). Primero por el ID del repositorio, que no
     * cambia aunque se renombre la organización; si no, por el nombre (GitHub redirige los nombres viejos).
     */
    private fun viaApi(): State {
        val urls = buildList {
            if (BuildConfig.UPDATE_REPO_ID > 0) add("https://api.github.com/repositories/${BuildConfig.UPDATE_REPO_ID}/releases/latest")
            add("https://api.github.com/repos/$repo/releases/latest")
        }
        var last: Exception = java.io.IOException("api")
        for (u in urls) {
            try { return viaApi(u) } catch (e: SecurityException) { throw e } catch (e: Exception) { last = e }
        }
        throw last
    }

    private fun viaApi(url: String): State {
        val c = GitHubFiles.open(url, accept = "application/vnd.github+json")
        try {
            if (c.responseCode != 200) throw java.io.IOException("api ${c.responseCode}")
            val json = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
            // Solo la respuesta por ID dice con seguridad cuál es el repositorio de verdad (un nombre viejo lo podría reclamar otro).
            if ("/repositories/" in url) rememberRepo(json.optString("html_url"))
            val tag = json.getString("tag_name")
            if (!newer(tag, BuildConfig.VERSION_NAME)) return State.UpToDate
            val assets = json.getJSONArray("assets")
            val all = (0 until assets.length()).map { assets.getJSONObject(it) }.filter { mine(it.getString("name")) }
            val apk = all.firstOrNull { it.getString("name") == apkName() } ?: all.firstOrNull { it.getString("name").contains("arm64") } ?: all.firstOrNull()
                ?: return State.UpToDate
            return State.Available(tag.removePrefix("v"), json.optString("body"), apk.getString("browser_download_url"), apk.optString("digest").takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:"))
        } finally { c.disconnect() }
    }

    /**
     * Plan B sin la API (que en datos móviles a menudo dice "demasiadas consultas"): la etiqueta sale de adónde
     * redirige /releases/latest, la huella del archivo SHA256SUMS.txt de la versión y las novedades de changelog.json.
     */
    private fun viaWeb(): State {
        val tag = GitHubFiles.latestTag(repo) ?: throw java.io.IOException("no tag")
        if (!newer(tag, BuildConfig.VERSION_NAME)) return State.UpToDate
        val base = "https://github.com/$repo/releases/download/$tag"
        val sums = runCatching { GitHubFiles.readText("$base/SHA256SUMS.txt") }.getOrNull()
        // Versiones solo para otra plataforma (p. ej. solo la tele): si no trae nuestro archivo, no hay nada nuevo.
        if (sums != null && !sums.contains(apkName())) return State.UpToDate
        val sha = runCatching { GitHubFiles.sumFor(sums ?: "", apkName()) }.getOrNull()
        val version = tag.removePrefix("v")
        val notes = runCatching {
            val arr = org.json.JSONArray(GitHubFiles.readText("https://raw.githubusercontent.com/$repo/main/changelog.json"))
            val e = (0 until arr.length()).map { arr.getJSONObject(it) }.firstOrNull { it.optString("version") == version } ?: arr.getJSONObject(0)
            val items = e.getJSONArray("items").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
            val t = e.getJSONObject("title")
            buildString {
                append("## ${t.optString("en")} · ${t.optString("es")}\n\n")
                items.forEach { append("- ${it.optString("en")}\n") }
                append("\n<details><summary>Español</summary>\n\n")
                items.forEach { append("- ${it.optString("es")}\n") }
                append("\n</details>\n")
            }
        }.getOrDefault("")
        return State.Available(version, notes, "$base/${apkName()}", sha)
    }

    /**
     * [manual]: el usuario pulsó "Buscar". [minGapMs]: en las comprobaciones automáticas, tiempo mínimo desde la anterior
     * (al abrir la app es 0: se mira siempre; al volver a ella, cada 15 minutos).
     */
    suspend fun check(manual: Boolean, minGapMs: Long = 0, context: Context? = null) {
        if (!configured) { if (manual) state.value = State.Failed(I18n.L("Esta copia no tiene configurado el repositorio de actualizaciones")); return }
        val now = state.value
        if (now is State.Downloading || now is State.Ready || now is State.Checking) return
        if (!manual && System.currentTimeMillis() - lastCheck < minGapMs) return
        state.value = State.Checking
        state.value = withContext(Dispatchers.IO) {
            val r = runCatching { viaApi() }.recoverCatching { viaWeb() }
            r.getOrNull()?.also { Prefs.putString("updateCheckedAt", System.currentTimeMillis().toString()) }
                ?: State.Failed(I18n.L("No se pudo comprobar: sin conexión o GitHub no responde"))
        }
        // Nunca se descarga ni se instala sola: el usuario confirma "Descargar" y luego "Instalar".
    }

    /** Empieza (o continúa) la descarga sin depender de ninguna pantalla. */
    fun startDownload(context: Context) {
        val app = context.applicationContext
        synchronized(this) {
            if (downloadJob?.isActive == true) return
            downloadJob = scope.launch { download(app) }
        }
    }

    suspend fun download(context: Context) {
        val a = state.value as? State.Available ?: return
        // Seguridad: solo se descarga desde GitHub y por HTTPS.
        if (!GitHubFiles.trusted(a.url)) { state.value = State.Failed(I18n.L("Origen de la actualización no válido")); return }
        state.value = State.Downloading(a.version, 0f)
        val job = kotlin.coroutines.coroutineContext[kotlinx.coroutines.Job]
        state.value = withContext(Dispatchers.IO) {
            try {
                val dir = File(context.cacheDir, "updates").apply { deleteRecursively(); mkdirs() }
                val out = File(dir, "ZeroPlayer-${a.version}.apk")
                val start = System.currentTimeMillis()
                var lastAt = 0L
                val hash = GitHubFiles.download(a.url, out) { done, total ->
                    if (job?.isActive == false) throw java.util.concurrent.CancellationException()
                    val now = System.currentTimeMillis()
                    // Se avisa unas 10 veces por segundo: el anillo se mueve suave y se ven la velocidad y los MB.
                    if (now - lastAt > 100) {
                        lastAt = now
                        val speed = done * 1000 / (now - start).coerceAtLeast(1)
                        val t = if (total > 0) total else done.coerceAtLeast(1)
                        state.value = State.Downloading(a.version, (done / t.toFloat()).coerceIn(0f, 1f), done, t, speed)
                    }
                }
                if (a.sha256 != null && !a.sha256.equals(hash, ignoreCase = true)) { out.delete(); return@withContext State.Failed(I18n.L("La actualización llegó dañada. Inténtalo otra vez")) }
                verifyApk(context, out)?.let { reason -> out.delete(); return@withContext State.Failed(reason) }
                // Se guardan las novedades para enseñarlas al abrir la versión nueva.
                Prefs.putString("pendingNotesVersion", a.version)
                Prefs.putString("pendingNotes", a.notes)
                State.Ready(a.version, out)
            } catch (e: java.util.concurrent.CancellationException) {
                a
            } catch (e: SecurityException) {
                State.Failed(I18n.L("Origen de la actualización no válido"))
            } catch (e: Exception) {
                State.Failed(I18n.L("La descarga se ha interrumpido. Comprueba la conexión y vuelve a intentarlo"))
            }
        }
        // Descargada: se espera a que el usuario pulse "Instalar". Si la app está detrás, se avisa con una notificación.
        (state.value as? State.Ready)?.let { if (!dev.xito.player.MainActivity.visible) dev.xito.player.features.Notifier.updateReady(context, it.version) }
    }

    /** Enlace para bajarla a mano desde el navegador si algo falla. */
    fun webUrl(): String = "https://github.com/$repo/releases/latest"

    /**
     * Las novedades de una versión, sacadas del texto de la Release (generado desde changelog.json):
     * las líneas “- …” en inglés y, dentro de “<details>”, en español.
     */
    fun notesFor(body: String): Pair<String, List<String>> {
        val lines = body.lines().map { it.trim() }
        val title = lines.firstOrNull { it.startsWith("## ") }?.removePrefix("## ").orEmpty()
        val split = lines.indexOfFirst { it.startsWith("<details") }
        val en = (if (split >= 0) lines.subList(0, split) else lines).filter { it.startsWith("- ") }.map { it.removePrefix("- ") }
        val es = if (split >= 0) lines.subList(split, lines.size).filter { it.startsWith("- ") }.map { it.removePrefix("- ") } else emptyList()
        val spanish = I18n.code.startsWith("es")
        val parts = title.split(" · ")
        val t = if (parts.size == 2) (if (spanish) parts[1] else parts[0]) else title
        return t to (if (spanish && es.isNotEmpty()) es else en.ifEmpty { es })
    }

    /** Si se acaba de actualizar: versión y novedades a enseñar una vez (y se borran). */
    fun takeWhatsNew(): Pair<String, String>? {
        val v = Prefs.getString("pendingNotesVersion") ?: return null
        if (v != BuildConfig.VERSION_NAME) return null
        val notes = Prefs.getString("pendingNotes").orEmpty()
        Prefs.putString("pendingNotesVersion", "")
        return v to notes
    }

    /**
     * Comprueba la APK antes de instalarla: que sea ZeroPlayer, más nueva, y firmada con la MISMA clave que la app instalada.
     * Devuelve el motivo si algo no cuadra (y no se instala).
     */
    @Suppress("DEPRECATION")
    private fun verifyApk(context: Context, file: File): String? {
        val pm = context.packageManager
        val flags = if (android.os.Build.VERSION.SDK_INT >= 28) android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES else android.content.pm.PackageManager.GET_SIGNATURES
        val apk = pm.getPackageArchiveInfo(file.absolutePath, flags) ?: return I18n.L("El archivo descargado no es una app válida")
        if (apk.packageName != context.packageName) return I18n.L("El archivo descargado no es ZeroPlayer")
        val apkCode = if (android.os.Build.VERSION.SDK_INT >= 28) apk.longVersionCode else apk.versionCode.toLong()
        if (apkCode <= BuildConfig.VERSION_CODE) return I18n.L("Ya tienes esta versión o una más nueva")
        val mine = runCatching { pm.getPackageInfo(context.packageName, flags) }.getOrNull() ?: return null
        fun sigs(p: android.content.pm.PackageInfo): Set<String> {
            val list = if (android.os.Build.VERSION.SDK_INT >= 28) p.signingInfo?.let { if (it.hasMultipleSigners()) it.apkContentsSigners else it.signingCertificateHistory }?.toList() else p.signatures?.toList()
            return list.orEmpty().map { s -> java.security.MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) } }.toSet()
        }
        val a = sigs(apk); val b = sigs(mine)
        if (a.isEmpty() || a.intersect(b).isEmpty()) return I18n.L("La actualización no está firmada por ZeroPlayer. No se instalará")
        return null
    }

    /** ¿Puede la app abrir el instalador? (Android pide permiso una vez para "instalar apps desconocidas"). */
    fun canInstall(context: Context) = android.os.Build.VERSION.SDK_INT < 26 || context.packageManager.canRequestPackageInstalls()

    fun askInstallPermission(context: Context) {
        runCatching {
            context.startActivity(Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, android.net.Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    /** Abre el instalador de Android con la APK descargada. */
    /** El usuario pulsó "Instalar" (si tuvo que ir a dar el permiso, al volver se continúa). */
    @Volatile var installRequested = false

    fun install(context: Context, file: File) {
        installRequested = true
        if (!canInstall(context)) { askInstallPermission(context); return }
        installRequested = false
        val version = (state.value as? State.Ready)?.version ?: (state.value as? State.Installing)?.version ?: ""
        val app = context.applicationContext
        state.value = State.Installing(version, file, 0, 0f)
        Prefs.putString("installingVersion", version)
        scope.launch {
            // Instalador de Android por sesiones: así se sabe cuándo se abre la ventana, si se cancela y cómo va.
            runCatching { sessionInstall(app, file, version) }.onFailure {
                kotlinx.coroutines.withContext(Dispatchers.Main) { state.value = State.Ready(version, file); legacyInstall(context, file) }
            }
        }
    }

    /** Lo de siempre: abrir el archivo con el instalador (si el otro método no está disponible). */
    private fun legacyInstall(context: Context, file: File) {
        runCatching {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
            context.startActivity(
                Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }.onFailure { state.value = State.Failed(I18n.L("No se pudo abrir el instalador")) }
    }

    private var sessionId = -1
    private var confirmIntent: Intent? = null
    private var callback: android.content.pm.PackageInstaller.SessionCallback? = null

    private fun sessionInstall(app: Context, file: File, version: String) {
        val pi = app.packageManager.packageInstaller
        val params = android.content.pm.PackageInstaller.SessionParams(android.content.pm.PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(app.packageName)
            setSize(file.length())
            if (android.os.Build.VERSION.SDK_INT >= 26) setInstallReason(android.content.pm.PackageManager.INSTALL_REASON_USER)
            if (android.os.Build.VERSION.SDK_INT >= 33) setPackageSource(android.content.pm.PackageInstaller.PACKAGE_SOURCE_DOWNLOADED_FILE)
        }
        val id = pi.createSession(params)
        sessionId = id
        val cb = object : android.content.pm.PackageInstaller.SessionCallback() {
            override fun onCreated(sid: Int) {}
            override fun onBadgingChanged(sid: Int) {}
            override fun onActiveChanged(sid: Int, active: Boolean) {}
            override fun onProgressChanged(sid: Int, progress: Float) {
                if (sid != id) return
                // Android cuenta hasta 0,8 la copia y de 0,8 a 1 la instalación de verdad.
                val st = state.value as? State.Installing ?: return
                if (progress > 0.81f) state.value = st.copy(stage = 2, progress = ((progress - 0.8f) / 0.2f).coerceIn(0f, 1f))
            }
            override fun onFinished(sid: Int, success: Boolean) { if (sid == id) unregister(app) }
        }
        callback = cb
        android.os.Handler(android.os.Looper.getMainLooper()).post { runCatching { pi.registerSessionCallback(cb) } }
        pi.openSession(id).use { session ->
            val total = file.length().coerceAtLeast(1)
            session.openWrite("base.apk", 0, total).use { out ->
                file.inputStream().use { input ->
                    val buf = ByteArray(256 * 1024)
                    var done = 0L
                    var shown = 0f
                    while (true) {
                        val n = input.read(buf); if (n < 0) break
                        out.write(buf, 0, n); done += n
                        val p = done.toFloat() / total
                        if (p - shown > 0.02f) { shown = p; state.value = State.Installing(version, file, 0, p) }
                    }
                }
                session.fsync(out)
            }
            val intent = Intent(app, InstallReceiver::class.java).setAction(InstallReceiver.ACTION)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (android.os.Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            session.commit(PendingIntent.getBroadcast(app, id, intent, flags).intentSender)
        }
        state.value = State.Installing(version, file, 1, 1f)
    }

    private fun unregister(app: Context) {
        callback?.let { cb -> runCatching { app.packageManager.packageInstaller.unregisterSessionCallback(cb) } }
        callback = null
    }

    /** Android pide confirmación: se abre su ventana encima de la animación. */
    internal fun onConfirmNeeded(context: Context, confirm: Intent) {
        confirmIntent = confirm
        (state.value as? State.Installing)?.let { state.value = it.copy(stage = 1) }
        runCatching { context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    /** Si la ventana de Android se cerró sin elegir, se puede volver a abrir. */
    fun reopenInstaller(context: Context) {
        val c = confirmIntent ?: run { (state.value as? State.Installing)?.let { install(context, it.file) }; return }
        runCatching { context.startActivity(Intent(c).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    fun cancelInstall(context: Context) {
        val st = state.value as? State.Installing ?: return
        runCatching { if (sessionId >= 0) context.packageManager.packageInstaller.abandonSession(sessionId) }
        unregister(context.applicationContext)
        confirmIntent = null; sessionId = -1
        Prefs.putString("installingVersion", "")
        state.value = State.Ready(st.version, st.file)
    }

    internal fun onInstallEnded(context: Context, ok: Boolean, aborted: Boolean, message: String?) {
        unregister(context.applicationContext)
        confirmIntent = null; sessionId = -1
        val st = state.value as? State.Installing
        if (ok) return // Android cierra la app para poner la versión nueva.
        Prefs.putString("installingVersion", "")
        state.value = when {
            st == null -> state.value
            aborted -> State.Ready(st.version, st.file)
            else -> State.Failed(I18n.L("No se pudo instalar") + (message?.takeIf { it.isNotBlank() }?.let { ": $it" } ?: ""))
        }
    }

}
