package dev.xito.player.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class AppSettings(
    val themeMode: Int = 0,          // 0 sistema · 1 claro · 2 oscuro
    val amoled: Boolean = false,
    val dynamicColor: Boolean = true, // colores del fondo de pantalla (Android 12+)
    val seed: Int = 0xFF19C37D.toInt(),
    val paletteStyle: Int = 1,
    val wavy: Boolean = true,
    val seekStyle: Int = 1,           // barra de progreso: 0 lisa · 1 ondas · 2 latido · 3 barras · 4 osciloscopio · 5 puntos
    val artColors: Boolean = true,    // el reproductor de música toma los colores de la carátula
    val hwAccel: Boolean = true,
    val seekStep: Int = 10,
    val resume: Boolean = true,
    val videoGrid: Boolean = true,
    val videoSort: Int = 0,           // 0 fecha · 1 nombre · 2 duración · 3 tamaño
    val songSort: Int = 0,            // 0 título · 1 artista · 2 fecha · 3 duración
    val onLeave: Int = 0,             // al salir del vídeo: 0 ventana flotante · 1 seguir como audio · 2 pausar
    val holdSpeed: Boolean = true,    // mantener pulsado para ir a 2×
    val subSize: Int = 1,             // 0 pequeño · 1 normal · 2 grande · 3 enorme
    val subBackground: Boolean = false,
    val subBold: Boolean = false,
    val language: Int = 0,            // idioma preferido de audio y subtítulos: 0 automático · 1 español · 2 inglés
    val restoreQueue: Boolean = true,
    val vivid: Boolean = true,        // colores más intensos
    val swipeAction: Int = 0,         // deslizar de lado en el vídeo: 0 avanzar/retroceder · 1 cambiar de vídeo · 2 nada
    val gestureBrightness: Boolean = true,
    val gestureVolume: Boolean = true,
    val doubleTapSeek: Boolean = true,
    val holdRate: Int = 1,            // velocidad al mantener pulsado: 0 → 1,5× · 1 → 2× · 2 → 3×
    val controlsTimeout: Int = 0,     // los controles se ocultan a los 0 → 4 s · 1 → 6 s · 2 → 10 s
    val defaultScale: Int = 0,        // modo de imagen al abrir un vídeo (índice de ScaleModes)
    val skipIntro: Int = 0,           // intros: 0 botón · 1 saltar sola · 2 desactivado
    val nextSeconds: Int = 20,        // aviso de siguiente vídeo N s antes del final (0 = nunca)
    val autoNext: Boolean = true,     // pasar solo al siguiente cuando acaba la cuenta atrás
    val audioDelay: Int = 0,          // sincronización de audio general (ms)
    val btDelay: Int = 0,             // sincronización extra con auriculares Bluetooth (ms)
    val maxQuality: Boolean = true,
    val autoUpdate: Boolean = true,
    val autoDownloadUpdates: Int = 1, // bajar sola la actualización: 0 no, 1 solo con wifi, 2 también con datos
    val crossfade: Int = 0,           // segundos de fundido entre canciones (0 = desactivado)
    val visualizer: Int = 1,          // reproductor de música: 0 nada · 1 barras · 2 ondas
    val lyricsAuto: Boolean = true,   // buscar letras en internet
    val lyricsTranslate: Boolean = false,
    val recognize: Int = 1,           // reconocer canciones en vídeos: 0 no · 1 a mano · 2 automático
    val auddToken: String = "",
    val voice: Boolean = false,       // asistente de voz
    val voiceLang: Int = 0,           // 0 el de la app · 1 es · 2 en · 3 pt · 4 fr · 5 de · 6 it
    val voiceSensitivity: Int = 1,    // 0 estricto · 1 normal · 2 flexible (cuánto tiene que estar seguro para obedecer)
    val voiceEcho: Boolean = true,    // quitar del micrófono el sonido que sale del propio móvil (la serie)
    val voiceDuck: Boolean = false,   // bajar el volumen al oír la palabra de activación
    val voiceOnlyMine: Boolean = true,// si hay voces registradas, obedecer solo a ellas
    val voiceAlways: Boolean = false, // escuchar «Cero» siempre (también con la app cerrada o la pantalla apagada)
    val onboarded: Boolean = false,
    val startTab: Int = 8,            // pestaña al abrir: 0 vídeos · 1 música · 2 explorar · 3 donde lo dejaste · 4–7 secciones · 8 Inicio
    val showRemaining: Boolean = false,
    val defaultSpeed: Int = 2,        // índice en SPEEDS (2 = 1×)
    val orientation: Int = 0,         // vídeo: 0 según el vídeo · 1 libre · 2 siempre horizontal
    val autoRotate: Boolean = false,  // 2.25.1 · el vídeo gira al girar el móvil aunque el giro automático del sistema esté apagado
    val pinchZoom: Boolean = true,
    val sponsorBlock: Boolean = true,
    val sbCategories: Int = 0b000111, // patrocinio · autopromoción · recordatorios (ver SponsorBlock.CATEGORIES)
    val skipSilence: Boolean = true,  // saltar silencios al principio y al final de las canciones
    val hideShort: Boolean = true,    // ocultar audios de menos de 30 s (notas de voz)
    val lyricsSize: Int = 1,
    val netQuality: Int = 0,          // internet: 0 máxima · 1 1080p · 2 720p · 3 480p
    val notifyUpdates: Boolean = true, // aviso cuando hay versión nueva (aunque no abras la app)
    val notifyNewMedia: Boolean = true, // aviso de vídeos y canciones nuevos en el teléfono
    val notifyContinue: Boolean = true, // recordatorio de un vídeo que dejaste a medias
    val notifyDownloads: Boolean = true, // aviso al terminar una descarga
    val skipNonMusic: Boolean = true, // saltar charla y silencios largos en medio de las canciones
    val autoIntro: Boolean = true,    // detectar intro y créditos comparando episodios
    val skipCredits: Boolean = false, // al llegar a los créditos, pasar ya al siguiente episodio
    val dataSaver: Int = 0,           // ahorro de datos: 0 apagado · 1 solo con datos móviles · 2 siempre
    val saverQuality: Int = 1,        // calidad máxima ahorrando: 0 360p · 1 480p · 2 720p
    val saverAudioOnly: Boolean = false, // ahorrando: vídeos de internet solo con sonido
    val saverImages: Boolean = false, // ahorrando: no cargar carátulas ni logos de internet
    val saverBackground: Boolean = true, // ahorrando: nada de descargas en segundo plano
    val fontScale: Int = 1,           // tamaño de letra: 0 pequeño · 1 normal · 2 grande · 3 muy grande
    val layout: Int = 0,              // diseño: 0 automático · 1 móvil · 2 tablet
    val carMode: Int = 0,             // coche por Bluetooth: 0 automático · 1 cualquier Bluetooth · 2 apagado
    val carWatermark: Boolean = true, // logo pequeño de ZeroPlayer en la carátula que ve el coche
    val carVideoInfo: Boolean = true, // en el coche, enseñar también lo que suena en los vídeos
    val carResume: Boolean = false,   // al subir al coche, seguir con lo que estaba en pausa
    val ytmAutoRadio: Boolean = true, // YouTube Music: al acabar la cola, seguir con canciones parecidas
    val liquidGlass: Boolean = true,  // barras y botones flotantes de cristal (desenfocan lo de detrás)
    val glassTilt: Boolean = true,    // el brillo del cristal se mueve al inclinar el móvil
    val playerBg: Int = 1,            // fondo del reproductor: 0 degradado, 1 carátula viva (difuminada y en movimiento)
    val castQuality: Int = 1,         // al enviar a la tele: 0 ahorro · 1 normal · 2 alta
    val lyricsStyle: Int = 1,         // letras: 0 por líneas · 1 palabra a palabra · 2 desenfoque
    val pauseOnMute: Boolean = true,  // pausar al bajar el volumen a cero y seguir al subirlo
    val resumeOnHeadphones: Boolean = true, // seguir al volver a conectar los auriculares
    val ytmHideVideos: Boolean = false, // YouTube Music: no enseñar vídeos musicales
    val ytmHideShorts: Boolean = true,  // YouTube Music: no enseñar Shorts
    val uiDensity: Int = 1,           // tamaño de la interfaz: 0 compacta · 1 normal · 2 amplia
    val hideArt: Boolean = false,     // reproductor de música: la letra en lugar de la carátula
    val coverBeat: Boolean = false,   // la carátula da un saltito con cada golpe de los graves
)

/** Escala de letra para cada opción de [AppSettings.fontScale]. */
val FONT_SCALES = listOf(0.88f, 1f, 1.14f, 1.3f)

/** Velocidades que se pueden elegir como predeterminadas. */
val SPEEDS = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)

/** Ajustes guardados en el teléfono. */
object Prefs {
    private lateinit var sp: SharedPreferences
    private lateinit var resumeSp: SharedPreferences
    private lateinit var introSp: SharedPreferences
    val introVersion = MutableStateFlow(0)
    private val _settings = MutableStateFlow(AppSettings())
    val settings: StateFlow<AppSettings> = _settings
    val recents = MutableStateFlow<List<String>>(emptyList())
    val servers = MutableStateFlow<List<String>>(emptyList())
    val resumeVersion = MutableStateFlow(0)

    fun init(context: Context) {
        if (::sp.isInitialized) return
        sp = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
        resumeSp = context.getSharedPreferences("resume", Context.MODE_PRIVATE)
        val d = AppSettings()
        _settings.value = AppSettings(
            themeMode = sp.getInt("themeMode", d.themeMode),
            amoled = sp.getBoolean("amoled", d.amoled),
            dynamicColor = sp.getBoolean("dynamicColor", d.dynamicColor),
            seed = sp.getInt("seed", d.seed),
            paletteStyle = sp.getInt("paletteStyle", d.paletteStyle),
            wavy = sp.getBoolean("wavy", d.wavy),
            seekStyle = sp.getInt("seekStyle", if (sp.getBoolean("wavy", d.wavy)) 1 else 0).coerceIn(0, 6),
            artColors = sp.getBoolean("artColors", d.artColors),
            hwAccel = sp.getBoolean("hwAccel", d.hwAccel),
            seekStep = sp.getInt("seekStep", d.seekStep),
            resume = sp.getBoolean("resume", d.resume),
            videoGrid = sp.getBoolean("videoGrid", d.videoGrid),
            videoSort = sp.getInt("videoSort", d.videoSort),
            songSort = sp.getInt("songSort", d.songSort),
            // Compatibilidad con la primera versión, que guardaba "autoPip".
            onLeave = sp.getInt("onLeave", if (sp.getBoolean("autoPip", true)) 0 else 2),
            holdSpeed = sp.getBoolean("holdSpeed", d.holdSpeed),
            subSize = sp.getInt("subSize", d.subSize),
            subBackground = sp.getBoolean("subBackground", d.subBackground),
            subBold = sp.getBoolean("subBold", d.subBold),
            language = sp.getInt("language", d.language),
            restoreQueue = sp.getBoolean("restoreQueue", d.restoreQueue),
            vivid = sp.getBoolean("vivid", d.vivid),
            swipeAction = sp.getInt("swipeAction", d.swipeAction),
            gestureBrightness = sp.getBoolean("gestureBrightness", d.gestureBrightness),
            gestureVolume = sp.getBoolean("gestureVolume", d.gestureVolume),
            doubleTapSeek = sp.getBoolean("doubleTapSeek", d.doubleTapSeek),
            holdRate = sp.getInt("holdRate", d.holdRate),
            controlsTimeout = sp.getInt("controlsTimeout", d.controlsTimeout),
            defaultScale = sp.getInt("defaultScale", d.defaultScale),
            skipIntro = sp.getInt("skipIntro", d.skipIntro),
            nextSeconds = sp.getInt("nextSeconds", d.nextSeconds),
            autoNext = sp.getBoolean("autoNext", d.autoNext),
            audioDelay = sp.getInt("audioDelay", d.audioDelay),
            btDelay = sp.getInt("btDelay", d.btDelay),
            maxQuality = sp.getBoolean("maxQuality", d.maxQuality),
            autoUpdate = sp.getBoolean("autoUpdate", d.autoUpdate),
            crossfade = sp.getInt("crossfade", d.crossfade),
            visualizer = sp.getInt("visualizer", d.visualizer),
            lyricsAuto = sp.getBoolean("lyricsAuto", d.lyricsAuto),
            lyricsTranslate = sp.getBoolean("lyricsTranslate", d.lyricsTranslate),
            recognize = sp.getInt("recognize", d.recognize),
            auddToken = SecureStore.dec(sp.getString("auddToken", d.auddToken)).orEmpty(),
            voice = sp.getBoolean("voice", d.voice),
            voiceLang = sp.getInt("voiceLang", d.voiceLang),
            voiceSensitivity = sp.getInt("voiceSensitivity", d.voiceSensitivity), voiceEcho = sp.getBoolean("voiceEcho", d.voiceEcho),
            voiceDuck = sp.getBoolean("voiceDuck", d.voiceDuck), voiceOnlyMine = sp.getBoolean("voiceOnlyMine", d.voiceOnlyMine), voiceAlways = sp.getBoolean("voiceAlways", d.voiceAlways),
            onboarded = sp.getBoolean("onboarded", d.onboarded),
            startTab = if (sp.contains("startTab2")) sp.getInt("startTab2", d.startTab) else sp.getInt("startTab", 0).let { if (it == 0) d.startTab else it },
            showRemaining = sp.getBoolean("showRemaining", d.showRemaining),
            defaultSpeed = sp.getInt("defaultSpeed", d.defaultSpeed),
            orientation = sp.getInt("orientation", d.orientation),
            autoRotate = sp.getBoolean("autoRotate", d.autoRotate),
            pinchZoom = sp.getBoolean("pinchZoom", d.pinchZoom),
            sponsorBlock = sp.getBoolean("sponsorBlock", d.sponsorBlock),
            sbCategories = sp.getInt("sbCategories", d.sbCategories),
            skipSilence = sp.getBoolean("skipSilence", d.skipSilence),
            hideShort = sp.getBoolean("hideShort", d.hideShort),
            lyricsSize = sp.getInt("lyricsSize", d.lyricsSize),
            netQuality = sp.getInt("netQuality", d.netQuality),
            skipNonMusic = sp.getBoolean("skipNonMusic", d.skipNonMusic),
            notifyUpdates = sp.getBoolean("notifyUpdates", d.notifyUpdates), autoDownloadUpdates = sp.getInt("autoDownloadUpdates", d.autoDownloadUpdates), notifyNewMedia = sp.getBoolean("notifyNewMedia", d.notifyNewMedia),
            notifyContinue = sp.getBoolean("notifyContinue", d.notifyContinue), notifyDownloads = sp.getBoolean("notifyDownloads", d.notifyDownloads),
            autoIntro = sp.getBoolean("autoIntro", d.autoIntro), skipCredits = sp.getBoolean("skipCredits", d.skipCredits),
            dataSaver = sp.getInt("dataSaver", d.dataSaver), saverQuality = sp.getInt("saverQuality", d.saverQuality),
            saverAudioOnly = sp.getBoolean("saverAudioOnly", d.saverAudioOnly), saverImages = sp.getBoolean("saverImages", d.saverImages),
            saverBackground = sp.getBoolean("saverBackground", d.saverBackground),
            fontScale = sp.getInt("fontScale", d.fontScale),
            layout = sp.getInt("layout", d.layout),
            carMode = sp.getInt("carMode", d.carMode), carWatermark = sp.getBoolean("carWatermark", d.carWatermark),
            carVideoInfo = sp.getBoolean("carVideoInfo", d.carVideoInfo), carResume = sp.getBoolean("carResume", d.carResume),
            ytmAutoRadio = sp.getBoolean("ytmAutoRadio", d.ytmAutoRadio), liquidGlass = sp.getBoolean("liquidGlass", d.liquidGlass), glassTilt = sp.getBoolean("glassTilt", d.glassTilt), playerBg = sp.getInt("playerBg", d.playerBg), castQuality = sp.getInt("castQuality", d.castQuality),
            lyricsStyle = sp.getInt("lyricsStyle", d.lyricsStyle), pauseOnMute = sp.getBoolean("pauseOnMute", d.pauseOnMute), resumeOnHeadphones = sp.getBoolean("resumeOnHeadphones", d.resumeOnHeadphones),
            ytmHideVideos = sp.getBoolean("ytmHideVideos", d.ytmHideVideos), ytmHideShorts = sp.getBoolean("ytmHideShorts", d.ytmHideShorts),
            uiDensity = sp.getInt("uiDensity", d.uiDensity), hideArt = sp.getBoolean("hideArt", d.hideArt), coverBeat = sp.getBoolean("coverBeat", d.coverBeat),
        )
        introSp = context.getSharedPreferences("intro", Context.MODE_PRIVATE)
        recents.value = lines("recents")
        servers.value = lines("servers")
    }

    private fun lines(key: String) = sp.getString(key, "").orEmpty().split('\n').filter { it.isNotBlank() }

    fun update(block: (AppSettings) -> AppSettings) {
        val s = block(_settings.value)
        _settings.value = s
        sp.edit()
            .putInt("themeMode", s.themeMode).putBoolean("amoled", s.amoled)
            .putBoolean("dynamicColor", s.dynamicColor).putInt("seed", s.seed)
            .putInt("paletteStyle", s.paletteStyle).putBoolean("wavy", s.wavy).putInt("seekStyle", s.seekStyle)
            .putBoolean("artColors", s.artColors).putBoolean("hwAccel", s.hwAccel)
            .putInt("seekStep", s.seekStep).putBoolean("resume", s.resume)
            .putBoolean("videoGrid", s.videoGrid).putInt("videoSort", s.videoSort)
            .putInt("songSort", s.songSort).putInt("onLeave", s.onLeave)
            .putBoolean("holdSpeed", s.holdSpeed).putInt("subSize", s.subSize)
            .putBoolean("subBackground", s.subBackground).putBoolean("subBold", s.subBold)
            .putInt("language", s.language).putBoolean("restoreQueue", s.restoreQueue)
            .putBoolean("vivid", s.vivid).putInt("swipeAction", s.swipeAction)
            .putBoolean("gestureBrightness", s.gestureBrightness).putBoolean("gestureVolume", s.gestureVolume)
            .putBoolean("doubleTapSeek", s.doubleTapSeek).putInt("holdRate", s.holdRate)
            .putInt("controlsTimeout", s.controlsTimeout).putInt("defaultScale", s.defaultScale)
            .putInt("skipIntro", s.skipIntro).putInt("nextSeconds", s.nextSeconds)
            .putBoolean("autoNext", s.autoNext).putInt("audioDelay", s.audioDelay)
            .putInt("btDelay", s.btDelay).putBoolean("maxQuality", s.maxQuality)
            .putBoolean("autoUpdate", s.autoUpdate)
            .putInt("crossfade", s.crossfade).putInt("visualizer", s.visualizer)
            .putBoolean("lyricsAuto", s.lyricsAuto).putBoolean("lyricsTranslate", s.lyricsTranslate)
            .putInt("recognize", s.recognize).putString("auddToken", SecureStore.enc(s.auddToken))
            .putBoolean("voice", s.voice).putInt("voiceLang", s.voiceLang)
            .putInt("voiceSensitivity", s.voiceSensitivity).putBoolean("voiceEcho", s.voiceEcho).putBoolean("voiceDuck", s.voiceDuck).putBoolean("voiceOnlyMine", s.voiceOnlyMine).putBoolean("voiceAlways", s.voiceAlways)
            .putBoolean("onboarded", s.onboarded)
            .putInt("startTab2", s.startTab).putBoolean("showRemaining", s.showRemaining)
            .putInt("defaultSpeed", s.defaultSpeed).putInt("orientation", s.orientation).putBoolean("autoRotate", s.autoRotate)
            .putBoolean("pinchZoom", s.pinchZoom).putBoolean("sponsorBlock", s.sponsorBlock)
            .putInt("sbCategories", s.sbCategories).putBoolean("skipSilence", s.skipSilence)
            .putBoolean("hideShort", s.hideShort).putInt("lyricsSize", s.lyricsSize)
            .putInt("netQuality", s.netQuality).putBoolean("skipNonMusic", s.skipNonMusic)
            .putInt("autoDownloadUpdates", s.autoDownloadUpdates).putBoolean("notifyUpdates", s.notifyUpdates).putBoolean("notifyNewMedia", s.notifyNewMedia).putBoolean("notifyContinue", s.notifyContinue).putBoolean("notifyDownloads", s.notifyDownloads)
            .putBoolean("autoIntro", s.autoIntro).putBoolean("skipCredits", s.skipCredits)
            .putInt("dataSaver", s.dataSaver).putInt("saverQuality", s.saverQuality).putBoolean("saverAudioOnly", s.saverAudioOnly)
            .putBoolean("saverImages", s.saverImages).putBoolean("saverBackground", s.saverBackground).putInt("fontScale", s.fontScale).putInt("layout", s.layout)
            .putInt("carMode", s.carMode).putBoolean("carWatermark", s.carWatermark).putBoolean("carVideoInfo", s.carVideoInfo).putBoolean("carResume", s.carResume)
            .putBoolean("ytmAutoRadio", s.ytmAutoRadio).putBoolean("liquidGlass", s.liquidGlass).putBoolean("glassTilt", s.glassTilt).putInt("playerBg", s.playerBg).putInt("castQuality", s.castQuality)
            .putInt("lyricsStyle", s.lyricsStyle).putBoolean("pauseOnMute", s.pauseOnMute).putBoolean("resumeOnHeadphones", s.resumeOnHeadphones)
            .putBoolean("ytmHideVideos", s.ytmHideVideos).putBoolean("ytmHideShorts", s.ytmHideShorts)
            .putInt("uiDensity", s.uiDensity).putBoolean("hideArt", s.hideArt).putBoolean("coverBeat", s.coverBeat)
            .apply()
    }

    fun addRecent(url: String) {
        val list = (listOf(url) + recents.value.filter { it != url }).take(12)
        recents.value = list
        sp.edit().putString("recents", list.joinToString("\n")).apply()
    }

    fun removeRecent(url: String) {
        val list = recents.value.filter { it != url }
        recents.value = list
        sp.edit().putString("recents", list.joinToString("\n")).apply()
    }

    fun addServer(url: String) {
        val list = (listOf(url) + servers.value.filter { it != url }).take(20)
        servers.value = list
        sp.edit().putString("servers", list.joinToString("\n")).apply()
    }

    fun removeServer(url: String) {
        val list = servers.value.filter { it != url }
        servers.value = list
        sp.edit().putString("servers", list.joinToString("\n")).apply()
    }

    // ---- Texto libre (ecualizador, última comprobación de actualizaciones…) ----
    /** Datos delicados: se guardan cifrados con [SecureStore] (los antiguos sin cifrar se cifran al leerlos). */
    private val SENSITIVE = setOf("ytmCookie", "webCloudSecret", "lbToken")
    private val secretCache = java.util.concurrent.ConcurrentHashMap<String, String>()

    fun getString(key: String): String? {
        if (!::sp.isInitialized) return null
        if (key !in SENSITIVE) return sp.getString(key, null)
        secretCache[key]?.let { return it }
        val raw = sp.getString(key, null) ?: return null
        val plain = if (raw.startsWith(SecureStore.PREFIX)) SecureStore.dec(raw) else raw.also { if (it.isNotEmpty()) sp.edit().putString(key, SecureStore.enc(it)).apply() }
        plain?.let { secretCache[key] = it }
        return plain
    }

    fun putString(key: String, value: String) {
        if (!::sp.isInitialized) return
        if (key in SENSITIVE) { secretCache.remove(key); if (value.isNotEmpty()) secretCache[key] = value }
        sp.edit().putString(key, if (key in SENSITIVE) SecureStore.enc(value) else value).apply()
    }

    // ---- Intro y créditos marcados a mano para todos los vídeos de una carpeta (serie) ----
    /** Devuelve inicio y fin de la intro en ms, o null. */
    fun introOf(folder: String): Pair<Long, Long>? {
        if (!::introSp.isInitialized || folder.isBlank()) return null
        val v = introSp.getString("i:$folder", null) ?: return null
        val a = v.substringBefore('/').toLongOrNull() ?: return null
        val b = v.substringAfter('/').toLongOrNull() ?: return null
        return if (b > a) a to b else null
    }

    fun setIntro(folder: String, start: Long, end: Long) {
        if (!::introSp.isInitialized || folder.isBlank()) return
        introSp.edit().putString("i:$folder", "$start/$end").apply(); introVersion.value++
    }

    /** Milisegundos antes del final en los que empiezan los créditos, o 0. */
    fun creditsOf(folder: String): Long = if (!::introSp.isInitialized || folder.isBlank()) 0 else introSp.getLong("c:$folder", 0)

    fun setCredits(folder: String, beforeEnd: Long) {
        if (!::introSp.isInitialized || folder.isBlank()) return
        introSp.edit().putLong("c:$folder", beforeEnd).apply(); introVersion.value++
    }

    fun clearMarks(folder: String) {
        if (!::introSp.isInitialized) return
        introSp.edit().remove("i:$folder").remove("c:$folder").apply(); introVersion.value++
    }

    // ---- Punto de reanudación de cada vídeo ----
    fun saveResume(key: String, position: Long, duration: Long, title: String? = null) {
        if (!::resumeSp.isInitialized) return
        val finished = duration > 0 && position > duration - 8000
        val keep = position >= 5000 && !finished
        val e = resumeSp.edit()
        if (finished) e.putBoolean("__w:$key", true)
        if (keep) {
            e.putString(key, "$position/$duration").putString("__last", key).putLong("__lastAt", System.currentTimeMillis())
            if (title != null) e.putString("__lastTitle", title)
        } else {
            // Vídeo terminado o apenas empezado: ya no hay nada que continuar.
            e.remove(key)
            if (resumeSp.getString("__last", "") == key) e.putString("__last", "")
        }
        e.apply()
        resumeVersion.value++
    }

    /** ¿Se ha visto entero alguna vez? */
    fun isWatched(key: String): Boolean = ::resumeSp.isInitialized && resumeSp.getBoolean("__w:$key", false)

    fun setWatched(key: String, watched: Boolean) {
        if (!::resumeSp.isInitialized) return
        resumeSp.edit().apply { if (watched) putBoolean("__w:$key", true).remove(key) else remove("__w:$key") }.apply()
        resumeVersion.value++
    }

    /** Orden elegido para una carpeta (0 por nombre, como episodios). Se usa también para "siguiente" y la cola. */
    fun folderSort(folder: String): Int = getString("fsort:$folder")?.toIntOrNull() ?: 0
    fun setFolderSort(folder: String, mode: Int) { putString("fsort:$folder", mode.toString()); folderSortVersion.value++ }
    val folderSortVersion = kotlinx.coroutines.flow.MutableStateFlow(0)

    fun resumePosition(key: String): Long =
        if (!::resumeSp.isInitialized) 0 else resumeSp.getString(key, null)?.substringBefore('/')?.toLongOrNull() ?: 0

    /** Fracción vista (0..1) para dibujar la barrita de progreso en las miniaturas. */
    fun resumeFraction(key: String): Float {
        if (!::resumeSp.isInitialized) return 0f
        val v = resumeSp.getString(key, null) ?: return 0f
        val p = v.substringBefore('/').toFloatOrNull() ?: return 0f
        val d = v.substringAfter('/').toFloatOrNull() ?: return 0f
        return if (d > 0) (p / d).coerceIn(0f, 1f) else 0f
    }

    /** Último vídeo a medias: título, fracción vista y cuándo se dejó (para el aviso "Sigue viendo"). */
    fun lastVideoInfo(): Triple<String, Float, Long>? {
        if (!::resumeSp.isInitialized) return null
        val k = lastVideoKey().takeIf { it.isNotEmpty() } ?: return null
        val title = resumeSp.getString("__lastTitle", null) ?: k.substringAfterLast('/').substringBeforeLast('.')
        return Triple(title, resumeFraction(k), resumeSp.getLong("__lastAt", 0))
    }

    fun lastVideoKey(): String = if (!::resumeSp.isInitialized) "" else resumeSp.getString("__last", "").orEmpty()
}
