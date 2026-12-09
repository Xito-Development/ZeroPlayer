package dev.xito.player.desktop

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.Properties
import java.util.prefs.Preferences

/** Textos en español o inglés según el idioma del sistema. */
val isSpanish = Locale.getDefault().language == "es"
fun t(es: String, en: String) = if (isSpanish) es else en

/** Carpeta con VLC y yt-dlp que se copian junto a la app al instalar. */
val resourcesDir: File? = System.getProperty("compose.application.resources.dir")?.let(::File)

/** Información de la compilación (versión y repositorio de actualizaciones). */
object AppInfo {
    private val props = Properties().apply { runCatching { AppInfo::class.java.getResourceAsStream("/zeroplayer.properties")?.use { load(it) } } }
    val version: String = props.getProperty("version", "1.1.0")
    val repo: String = props.getProperty("repo", "")
    /** ID del repositorio en GitHub: no cambia aunque se renombre la organización (0 = sin ID). */
    val repoId: Long = props.getProperty("repoId", "0").toLongOrNull() ?: 0
}

/** Ajustes guardados en el registro de Windows (o en ~/.java en otros sistemas). */
object Settings {
    private val p = Preferences.userRoot().node("dev/xito/zeroplayer")
    data class Values(
        val theme: Int = 0,            // 0 sistema, 1 claro, 2 oscuro, 3 OLED (negro puro)
        val accent: Int = 0,
        val hwDecoding: Boolean = true,
        val autoUpdate: Boolean = true,
        val resume: Boolean = true,
        val wavy: Boolean = true,
        val volume: Int = 90,
        val netQuality: Int = 1,       // 0 máxima, 1 1080p, 2 720p
        val folders: List<String> = emptyList(),
        val onboarded: Boolean = false,
        val assoc: Boolean = false,
        val macButtons: Boolean = false, // botones de ventana estilo macOS (si no, los de Windows)
        val eq: Int = -1,              // ecualizador: -1 apagado, si no, el preajuste de VLC
        val mediaKeys: Boolean = true, // teclas multimedia del teclado aunque la app no esté delante
        val dataSaver: Boolean = false, // ahorro de datos (conexiones con tarifa limitada)
        val saverQuality: Int = 1,      // calidad máxima ahorrando: 0 360p · 1 480p · 2 720p
        val liquidGlass: Boolean = true, // barras flotantes de cristal
        val autoPip: Boolean = false,    // al minimizar con un vídeo sonando, abrir la mini ventana
        val sponsorBlock: Boolean = true, // saltar tramos de YouTube con SponsorBlock
        val sbCategories: Int = SponsorBlock.DEFAULT_MASK, // qué tramos (ver SponsorBlock.CATEGORIES)
        // Funciones ocultas (se desbloquean tocando 7 veces la versión en Ajustes)
        val hidden: Boolean = false,
        val rpc: Boolean = false,        // estado de Discord ("Escuchando…")
        val rpcAppId: String = "",       // Application ID de tu app de Discord
        val rpcDetails: String = "{title}",
        val rpcState: String = "{artist}",
        val rpcButton: Boolean = true,   // botón "Escuchar en YouTube Music" si es de YouTube
        val seekStyle: Int = 1,          // barra: 0 lisa · 1 ondas · 2 latido · 3 barras · 5 puntos · 6 mar
        val startSection: Int = 0,       // al abrir: índice de Section (0 vídeos…) o −1 = donde lo dejaste
        val artColors: Boolean = true,   // el color de la app sigue a la carátula de lo que suena
        val closeToTray: Boolean = false, // al cerrar con algo sonando, sigue en la bandeja (junto al reloj)
        val trackToasts: Boolean = false, // aviso de Windows al empezar cada canción (con la ventana en segundo plano)
    )
    val values = MutableStateFlow(load())
    private fun load() = Values(
        p.getInt("theme", 0), p.getInt("accent", 0), p.getBoolean("hw", true), p.getBoolean("autoUpdate", true),
        p.getBoolean("resume", true), p.getBoolean("wavy", true), p.getInt("volume", 90), p.getInt("netQuality", 1),
        p.get("folders", "").split('\n').filter { it.isNotBlank() },
        p.getBoolean("onboarded", false), p.getBoolean("assoc", false),
        macButtons = p.getBoolean("macButtons", System.getProperty("os.name").lowercase().contains("mac")),
        eq = p.getInt("eq", -1), mediaKeys = p.getBoolean("mediaKeys", true),
        dataSaver = p.getBoolean("dataSaver", false), saverQuality = p.getInt("saverQuality", 1),
        liquidGlass = p.getBoolean("liquidGlass", true), autoPip = p.getBoolean("autoPip", false),
        sponsorBlock = p.getBoolean("sponsorBlock", true), sbCategories = p.getInt("sbCategories", SponsorBlock.DEFAULT_MASK),
        hidden = p.getBoolean("hidden", false), rpc = p.getBoolean("rpc", false), rpcAppId = p.get("rpcAppId", ""),
        rpcDetails = p.get("rpcDetails", "{title}"), rpcState = p.get("rpcState", "{artist}"), rpcButton = p.getBoolean("rpcButton", true),
        seekStyle = p.getInt("seekStyle", if (p.getBoolean("wavy", true)) 1 else 0).coerceIn(0, 6),
        startSection = p.getInt("startSection", 0).coerceIn(-1, 5), artColors = p.getBoolean("artColors", true),
        closeToTray = p.getBoolean("closeToTray", false), trackToasts = p.getBoolean("trackToasts", false),
    )
    fun update(f: (Values) -> Values) {
        val v = f(values.value); values.value = v
        p.putInt("theme", v.theme); p.putInt("accent", v.accent); p.putBoolean("hw", v.hwDecoding); p.putBoolean("autoUpdate", v.autoUpdate)
        p.putBoolean("resume", v.resume); p.putBoolean("wavy", v.wavy); p.putInt("seekStyle", v.seekStyle); p.putInt("volume", v.volume); p.putInt("netQuality", v.netQuality)
        p.put("folders", v.folders.joinToString("\n"))
        p.putBoolean("onboarded", v.onboarded); p.putBoolean("assoc", v.assoc)
        p.putBoolean("macButtons", v.macButtons); p.putInt("eq", v.eq); p.putBoolean("mediaKeys", v.mediaKeys)
        p.putBoolean("dataSaver", v.dataSaver); p.putInt("saverQuality", v.saverQuality)
        p.putBoolean("liquidGlass", v.liquidGlass); p.putBoolean("autoPip", v.autoPip)
        p.putBoolean("sponsorBlock", v.sponsorBlock); p.putInt("sbCategories", v.sbCategories)
        p.putBoolean("hidden", v.hidden); p.putBoolean("rpc", v.rpc); p.put("rpcAppId", v.rpcAppId.take(30))
        p.put("rpcDetails", v.rpcDetails.take(120)); p.put("rpcState", v.rpcState.take(120)); p.putBoolean("rpcButton", v.rpcButton)
        p.putInt("startSection", v.startSection); p.putBoolean("artColors", v.artColors)
        p.putBoolean("closeToTray", v.closeToTray); p.putBoolean("trackToasts", v.trackToasts)
    }
    /** Última sección abierta (para «Donde lo dejaste»). */
    fun lastSection(): String? = p.get("lastSection", null)
    fun saveLastSection(name: String) = p.put("lastSection", name)
    fun position(key: String): Long = p.node("resume").getLong(key.hashCode().toString(), 0L)
    /** Parte vista (0 a 1) para la barrita de las tarjetas de vídeo. */
    fun watched(key: String): Float {
        val len = p.node("resumeLen").getLong(key.hashCode().toString(), 0L)
        return if (len > 0) (position(key).toFloat() / len).coerceIn(0f, 1f) else 0f
    }
    fun savePosition(key: String, ms: Long, length: Long = 0) {
        val h = key.hashCode().toString()
        p.node("resume").putLong(h, ms)
        if (length > 0) p.node("resumeLen").putLong(h, length)
        p.node("resumeAt").putLong(h, System.currentTimeMillis())
        positionsVersion.value++
    }

    /** Vídeo terminado: se marca como visto y deja de salir en "Seguir viendo". */
    fun markDone(key: String, done: Boolean = true) {
        val h = key.hashCode().toString()
        if (done) { p.node("done").putBoolean(h, true); p.node("resume").remove(h); p.node("resumeAt").remove(h) } else p.node("done").remove(h)
        positionsVersion.value++
    }
    fun isDone(key: String): Boolean = p.node("done").getBoolean(key.hashCode().toString(), false)
    fun lastAt(key: String): Long = p.node("resumeAt").getLong(key.hashCode().toString(), 0L)
    val positionsVersion = kotlinx.coroutines.flow.MutableStateFlow(0)

    /** Orden de la lista de vídeos y de cada carpeta. */
    var videoSort: Int get() = p.getInt("videoSort", 0); set(v) { p.putInt("videoSort", v) }
    fun folderSort(folder: String): Int = p.node("fsort").getInt(folder.hashCode().toString(), 0)
    fun setFolderSort(folder: String, v: Int) = p.node("fsort").putInt(folder.hashCode().toString(), v)

    /** Tamaño y posición de la ventana (para abrirla como la dejaste). */
    fun windowBounds(): IntArray? = p.get("window", null)?.split(',')?.mapNotNull { it.toIntOrNull() }?.takeIf { it.size == 5 }?.toIntArray()
    fun saveWindow(x: Int, y: Int, w: Int, h: Int, maximized: Boolean) = p.put("window", "$x,$y,$w,$h,${if (maximized) 1 else 0}")
}

data class Item(val location: String, val title: String, val artist: String?, val video: Boolean, val remote: Boolean = false, val sizeBytes: Long = 0, val folder: String = "", val live: Boolean = false, val art: String? = null, val alts: List<String> = emptyList(), val epg: String? = null) {
    val key get() = location
}

/** Orden "natural": "Episodio 2" va antes que "Episodio 10". */
fun naturalKey(t: String) = t.lowercase().replace(Regex("\\d+")) { it.value.padStart(8, '0') }

val VideoSorts get() = listOf(t("Nombre (episodios)", "Name (episodes)"), t("Nombre, al revés", "Name, reversed"), t("Más recientes", "Newest"), t("Más antiguos", "Oldest"), t("Tamaño", "Size"))
fun sortVideos(list: List<Item>, mode: Int): List<Item> = when (mode) {
    1 -> list.sortedByDescending { naturalKey(it.title) }
    2 -> list.sortedByDescending { java.io.File(it.location).lastModified() }
    3 -> list.sortedBy { java.io.File(it.location).lastModified() }
    4 -> list.sortedByDescending { it.sizeBytes }
    else -> list.sortedBy { naturalKey(it.title) }
}

/** Altura máxima de vídeo por el ahorro de datos (null = sin límite). */
fun saverMaxHeight(): Int? = Settings.values.value.let { if (it.dataSaver) listOf(360, 480, 720).getOrElse(it.saverQuality) { 480 } else null }

/** Busca vídeos y música en las carpetas del usuario. */
object Library {
    val VIDEO = setOf("mp4", "mkv", "avi", "mov", "webm", "wmv", "flv", "m4v", "ts", "m2ts", "mpg", "mpeg", "3gp", "ogv")
    val AUDIO = setOf("mp3", "flac", "m4a", "aac", "ogg", "opus", "wav", "wma", "aiff", "ape", "mka")
    val videos = MutableStateFlow<List<Item>>(emptyList())
    val music = MutableStateFlow<List<Item>>(emptyList())
    val scanning = MutableStateFlow(false)

    fun defaultFolders(): List<File> {
        val home = File(System.getProperty("user.home"))
        return listOf("Videos", "Music", "Downloads", "Vídeos", "Música", "Descargas", "OneDrive/Videos", "OneDrive/Music")
            .map { home.resolve(it) }.filter { it.isDirectory }.distinctBy { it.canonicalPath }
    }
    fun folders(): List<File> = Settings.values.value.folders.map(::File).filter { it.isDirectory }.ifEmpty { defaultFolders() }

    fun itemFor(f: File): Item? {
        val ext = f.extension.lowercase()
        val video = ext in VIDEO
        if (!video && ext !in AUDIO) return null
        val base = f.nameWithoutExtension.replace('_', ' ')
        val dash = base.indexOf(" - ")
        return if (!video && dash > 0) Item(f.absolutePath, base.substring(dash + 3).trim(), base.substring(0, dash).trim(), false, sizeBytes = f.length(), folder = f.parentFile?.name.orEmpty())
        else Item(f.absolutePath, base, null, video, sizeBytes = f.length(), folder = f.parentFile?.name.orEmpty())
    }

    private val scanLock = kotlinx.coroutines.sync.Mutex()

    /** Busca en las carpetas. Va enseñando lo que encuentra por el camino (antes no salía nada hasta terminar). */
    suspend fun scan() = scanLock.withLock {
        withContext(Dispatchers.IO) {
            scanning.value = true
            try {
                val found = LinkedHashMap<String, Item>()
                var lastPublish = System.currentTimeMillis()
                fun publish() {
                    val all = found.values
                    videos.value = all.filter { it.video }.sortedBy { it.title.lowercase() }
                    music.value = all.filter { !it.video && it.sizeBytes > 200_000 }.sortedBy { (it.artist ?: "").lowercase() + it.title.lowercase() }
                }
                folders().forEach { root ->
                    runCatching {
                        root.walkTopDown().maxDepth(6)
                            .onEnter { !it.name.startsWith(".") && !it.name.startsWith("$") && it.name != "node_modules" && it.name != "AppData" }
                            .onFail { _, _ -> }
                            .filter { it.isFile }
                            .forEach { f ->
                                itemFor(f)?.let { found[it.location] = it }
                                if (System.currentTimeMillis() - lastPublish > 700) { lastPublish = System.currentTimeMillis(); publish() }
                            }
                    }
                }
                publish()
            } finally { scanning.value = false }
        }
    }
}


private interface ShellNotify : com.sun.jna.Library { fun SHChangeNotify(eventId: Int, flags: Int, item1: com.sun.jna.Pointer?, item2: com.sun.jna.Pointer?) }

/** Integración con Windows: abrir vídeos y música con ZeroPlayer y acceso directo en el escritorio. */
object WinShell {
    val isWindows = System.getProperty("os.name").lowercase().contains("win")
    private val exe: String? get() = System.getProperty("jpackage.app-path")
    private val EXTS = listOf("mp4", "mkv", "avi", "mov", "webm", "wmv", "m4v", "ts", "mp3", "flac", "m4a", "ogg", "opus", "wav")

    private fun reg(vararg args: String) = runCatching { ProcessBuilder(listOf("reg") + args).redirectErrorStream(true).start().apply { inputStream.readBytes(); waitFor() }.exitValue() == 0 }.getOrDefault(false)

    /** Añade o quita ZeroPlayer de “Abrir con” para los formatos de vídeo y música (solo para este usuario). */
    fun setAssociations(on: Boolean): Boolean {
        if (!isWindows) return false
        val app = exe ?: return false
        val base = "HKCU\\Software\\Classes"
        if (on) {
            reg("add", "$base\\ZeroPlayer.media", "/ve", "/d", "ZeroPlayer", "/f")
            reg("add", "$base\\ZeroPlayer.media\\DefaultIcon", "/ve", "/d", "\"$app\",0", "/f")
            reg("add", "$base\\ZeroPlayer.media\\shell\\open\\command", "/ve", "/d", "\"$app\" \"%1\"", "/f")
            EXTS.forEach { reg("add", "$base\\.$it\\OpenWithProgids", "/v", "ZeroPlayer.media", "/t", "REG_NONE", "/f") }
        } else {
            EXTS.forEach { reg("delete", "$base\\.$it\\OpenWithProgids", "/v", "ZeroPlayer.media", "/f") }
            reg("delete", "$base\\ZeroPlayer.media", "/f")
        }
        // Avisa al Explorador para que lo note al momento.
        runCatching { com.sun.jna.Native.load("shell32", ShellNotify::class.java).SHChangeNotify(0x08000000, 0, null, null) }
        return true
    }

    /** Abre la carpeta del archivo con el archivo seleccionado. */
    fun reveal(f: File) {
        runCatching {
            if (isWindows) ProcessBuilder("explorer.exe", "/select,", f.absolutePath).start()
            else java.awt.Desktop.getDesktop().open(f.parentFile)
        }
    }

    fun desktopShortcut(): File? = runCatching {
        val desktop = KnownDirs.desktop()
        File(desktop, "ZeroPlayer.lnk")
    }.getOrNull()

    /** Crea o borra el acceso directo del escritorio. */
    fun setShortcut(on: Boolean) {
        if (!isWindows) return
        val lnk = desktopShortcut() ?: return
        if (!on) { lnk.delete(); return }
        val app = exe ?: return
        val ps = "\$s=(New-Object -COM WScript.Shell).CreateShortcut('${lnk.absolutePath.replace("'", "''")}');\$s.TargetPath='${app.replace("'", "''")}';\$s.Save()"
        runCatching { ProcessBuilder("powershell", "-NoProfile", "-WindowStyle", "Hidden", "-Command", ps).redirectErrorStream(true).start().apply { inputStream.readBytes(); waitFor() } }
    }
}
