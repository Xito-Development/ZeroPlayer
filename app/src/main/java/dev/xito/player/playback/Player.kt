package dev.xito.player.playback

import dev.xito.player.features.Diag

import dev.xito.player.data.I18n

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.core.content.ContextCompat
import dev.xito.player.data.Library
import dev.xito.player.data.MediaEntry
import dev.xito.player.data.Prefs
import dev.xito.player.data.formatSize
import dev.xito.player.data.formatTime
import dev.xito.player.features.Resolver
import dev.xito.player.features.YouTubeHistory
import dev.xito.player.data.MediaRepo
import dev.xito.player.features.Silence
import dev.xito.player.features.SponsorBlock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.interfaces.IMedia
import org.videolan.libvlc.util.VLCVideoLayout
import java.io.File
import java.util.concurrent.Executors

/**
 * Motor de reproducción: una única instancia de libVLC (el motor de VLC) compartida
 * por el reproductor de música y el de vídeo.
 */
object Player {
    data class TrackInfo(val id: Int, val name: String)
    data class ChapterInfo(val index: Int, val name: String, val time: Long)

    data class State(
        val queue: List<MediaEntry> = emptyList(),
        val index: Int = -1,
        val playing: Boolean = false,
        val buffering: Boolean = false,
        val holdPaused: Boolean = false, // se pidió pausa mientras cargaba: al estar lista no arranca
        val duration: Long = 0,
        val speed: Float = 1f,
        val shuffle: Boolean = false,
        val repeat: Int = 0, // 0 no · 1 toda la cola · 2 una pista
        val audioTracks: List<TrackInfo> = emptyList(),
        val subTracks: List<TrackInfo> = emptyList(),
        val audioTrack: Int = -1,
        val subTrack: Int = -1,
        val videoWidth: Int = 0,
        val videoHeight: Int = 0,
        val seekable: Boolean = true,
        val error: Boolean = false,
        val sleepUntil: Long = 0,
        val sleepEndOfTrack: Boolean = false,
        val audioDelayMs: Long = 0,
        val subDelayMs: Long = 0,
        val ended: Boolean = false,
        val asAudio: Boolean = false,   // un vídeo que suena como si fuera música
        val abStart: Long = -1,         // repetición A-B
        val abEnd: Long = -1,
        val boost: Int = 100,           // volumen del motor, hasta 200 %
        val chapters: List<ChapterInfo> = emptyList(),
        val vout: Int = 0,              // salidas de vídeo activas (0 = no se está pintando imagen)
        val resolving: Boolean = false, // sacando la dirección real de un enlace de internet
        val resolveStage: String? = null, // qué se está haciendo mientras tanto ("Actualizando el motor…")
        val errorText: String? = null,    // motivo del error, si se sabe
        val casting: String? = null,    // nombre del televisor o altavoz al que se envía
        val audioOnlyStream: Boolean = false,
        val segments: List<SponsorBlock.Segment> = emptyList(),
        val nowPlaying: String? = null, // lo que suena en una radio o emisión (p. ej. "Artista - Canción")
    ) {
        val current: MediaEntry? get() = queue.getOrNull(index)

        /** Cargando una canción o vídeo de internet (se saca la dirección o se llena el búfer antes de sonar). */
        val loading: Boolean get() = current != null && !error && !holdPaused && (resolving || (buffering && !playing))

        /** Hay algo en la cola que debe mostrarse en el reproductor de música. */
        val audioMode: Boolean get() = current?.let { !it.isVideo || asAudio } ?: false
    }

    data class EqState(val enabled: Boolean = false, val preset: Int = 0, val preAmp: Float = 12f, val bands: List<Float> = emptyList())

    val state = MutableStateFlow(State())
    /** Avisos breves para la interfaz (p. ej. "Saltado: patrocinio"). */
    val notices = kotlinx.coroutines.flow.MutableSharedFlow<String>(extraBufferCapacity = 4)
    /** Último enlace de internet resuelto (lo usa el reconocimiento de canciones). */
    var currentStream: Resolver.Stream? = null
        private set
    private var silence: Silence.Bounds? = null
    private val skippedSegments = HashSet<Long>()
    private var renderer: org.videolan.libvlc.RendererItem? = null
    /** Enviando a ZeroPlayer TV: la tele reproduce y aquí solo se manda (la cola sigue en el móvil). */
    private var tv: dev.xito.player.features.TvLink.Device? = null
    /**
     * En ZeroPlayer TV, mientras manda un móvil: al acabar una pista no se pasa a otra (lo decide el móvil, que lleva la cola).
     */
    @Volatile var externalQueue = false
    /** Jam (2.26): escuchando el Jam de otro, «siguiente» y «anterior» se mandan al anfitrión. */
    @Volatile var jamRoute: ((String) -> Boolean)? = null
    /** ZeroPlayer TV mientras manda un móvil: «siguiente» y «anterior» del mando se piden al móvil, que lleva la cola. */
    @Volatile var remoteRoute: ((String) -> Boolean)? = null
    private var watchdog: Job? = null
    val position = MutableStateFlow(0L)
    val eq = MutableStateFlow(EqState())

    private lateinit var app: Context
    private var lib: LibVLC? = null
    private var mp: MediaPlayer? = null
    private var pfd: ParcelFileDescriptor? = null
    private var original: List<MediaEntry> = emptyList()
    private var ended = false
    private var loaded = false        // la pista actual ya está cargada en el motor
    private var needsRecreate = false // han cambiado ajustes que exigen reiniciar el motor
    private var generation = 0
    private var sleepJob: Job? = null
    private var resumeOnFocus = false
    private var hasFocus = false
    private var lastSavedAt = 0L
    private var softwareRetry = false // ya se ha reintentado esta pista sin aceleración por hardware
    private var combinedRetry = false // ya se ha reintentado el enlace pidiendo imagen y sonido juntos
    private var freshRetry = false // ya se ha pedido otra dirección nueva tras fallar la guardada
    private var delayApplied = false
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val background = Executors.newSingleThreadExecutor()

    private val audioManager by lazy { app.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> { resumeOnFocus = false; hasFocus = false; pause() }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> if (state.value.playing) { resumeOnFocus = true; mp?.pause() }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> mp?.volume = state.value.boost * 35 / 100
            AudioManager.AUDIOFOCUS_GAIN -> {
                mp?.volume = state.value.boost
                if (resumeOnFocus) { resumeOnFocus = false; mp?.play() }
            }
        }
    }
    private val focusRequest by lazy {
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setOnAudioFocusChangeListener(focusListener)
            .build()
    }

    /** Cuándo se pausó por desconectar los auriculares (para seguir al volver a conectarlos). */
    @Volatile var noisyPausedAt = 0L

    fun init(context: Context) {
        if (::app.isInitialized) return
        app = context.applicationContext
        state.update { it.copy(speed = dev.xito.player.data.SPEEDS.getOrElse(Prefs.settings.value.defaultSpeed) { 1f }) }
        // Recupera el ecualizador de la última vez.
        runCatching {
            Prefs.getString("eq")?.split('|')?.let { p ->
                eq.value = EqState(p[0] == "1", p[1].toInt(), p[2].toFloat(), p[3].split(',').filter { it.isNotBlank() }.map { it.toFloat() })
            }
        }
        // Pausa al desconectar los auriculares.
        ContextCompat.registerReceiver(app, object : BroadcastReceiver() {
            override fun onReceive(c: Context?, i: Intent?) { if (state.value.playing) { pause(); noisyPausedAt = android.os.SystemClock.elapsedRealtime() } }
        }, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    val vlcVersion: String get() = runCatching { ensure(); LibVLC.version() }.getOrDefault("3")

    /** Instancia de libVLC, para el explorador de red. */
    fun libVlc(): LibVLC? = runCatching { ensure(); lib }.getOrNull()

    private fun engineOptions(): ArrayList<String> {
        val s = Prefs.settings.value
        val o = arrayListOf(
            "--audio-time-stretch", "--no-stats", "--network-caching=${if (s.maxQuality) 3000 else 1500}",
            "--freetype-rel-fontsize=${listOf(22, 16, 12, 9).getOrElse(s.subSize) { 16 }}",
            "--freetype-background-opacity=${if (s.subBackground) 150 else 0}",
        )
        if (s.subBold) o += "--freetype-bold"
        if (s.maxQuality) {
            // Sin atajos de decodificación y, en emisiones adaptativas (HLS/DASH), siempre la mejor variante.
            o += listOf("--avcodec-skiploopfilter=0", "--avcodec-skip-frame=0", "--avcodec-skip-idct=0", "--adaptive-logic=highest", "--preferred-resolution=-1")
        }
        val lang = when (s.language) { 1 -> "es,spa,spanish"; 2 -> "en,eng,english"; else -> null }
        if (lang != null) { o += "--audio-language=${lang}"; o += "--sub-language=${lang}" }
        return o
    }

    /** Sesión de audio fija: la usan el analizador de espectro y el ecualizador del sistema. */
    val audioSessionId: Int by lazy { runCatching { audioManager.generateAudioSessionId() }.getOrDefault(0) }

    private fun ensure(): MediaPlayer {
        mp?.let { return it }
        // Si alguna opción no fuera válida en este teléfono, se prueba quitando opciones hasta arrancar.
        val full = engineOptions()
        val attempts = listOf(
            full + "--audiotrack-session-id=${audioSessionId}",
            full,
            arrayListOf("--audio-time-stretch", "--no-stats"),
        )
        var l: LibVLC? = null
        for (o in attempts) {
            l = runCatching { LibVLC(app, ArrayList(o)) }.onFailure { Diag.e("player", "opciones del motor no aceptadas", it) }.getOrNull()
            if (l != null) break
        }
        l = l ?: LibVLC(app)
        val m = MediaPlayer(l)
        m.setEventListener(::onEvent)
        lib = l
        mp = m
        needsRecreate = false
        return m
    }

    /** Los ajustes de subtítulos e idioma solo se aplican al reiniciar el motor. */
    fun applyEngineSettings() {
        if (mp == null) return
        if (!loaded) releaseEngine() else needsRecreate = true
    }

    private fun releaseEngine() {
        val m = mp
        val l = lib
        mp = null
        lib = null
        needsRecreate = false
        background.execute { runCatching { m?.release() }; runCatching { l?.release() } }
    }

    private fun onEvent(e: MediaPlayer.Event) {
        // Mientras se busca la dirección de la siguiente canción, lo que cuente la anterior ya no vale: antes su
        // «se acabó» saltaba otra canción más y su tiempo movía la barra de la nueva.
        if (state.value.resolving) return
        when (e.type) {
            MediaPlayer.Event.Playing -> {
                // Pausa pedida mientras cargaba: se queda lista pero parada.
                if (state.value.holdPaused) { state.update { it.copy(holdPaused = false, buffering = false) }; mp?.pause(); return }
                ended = false
                liveStartedAt = System.currentTimeMillis()
                state.update { it.copy(playing = true, buffering = false, error = false, ended = false) }
                refreshTracks()
                if (!delayApplied) { delayApplied = true; applyAudioSync() }
                startWatchdog()
                if (PlaybackService.shouldRun(state.value)) PlaybackService.start(app)
            }
            MediaPlayer.Event.Paused -> state.update { it.copy(playing = false) }
            MediaPlayer.Event.Stopped -> state.update { it.copy(playing = false, buffering = false) }
            MediaPlayer.Event.EndReached -> onEnded()
            MediaPlayer.Event.EncounteredError -> {
                Diag.e("player", "error del motor · ${if (state.value.current?.isNetwork == true) "internet" else "archivo"}${if (renderer != null) " · enviando a la tele" else ""}")
                if (renderer != null) {
                    // El televisor no ha podido con ello (o se ha desconectado): se sigue en el móvil donde iba.
                    val name = state.value.casting.orEmpty()
                    notices.tryEmit(I18n.L("No se pudo enviar a {0}. Sigue en el móvil", name))
                    dev.xito.player.features.Cast.select(null)
                    return
                }
                val cur = state.value.current
                // Dirección de internet caducada (o de otra conexión): se pide otra nueva y se sigue donde iba.
                if (currentStream != null && !freshRetry && cur != null && !cur.live) {
                    freshRetry = true
                    Resolver.forget(cur.uri.toString())
                    loadCurrent(position.value.coerceAtLeast(0), fresh = true)
                // Enlace de internet con vídeo y audio separados que el motor no abre: se pide en un solo archivo.
                } else if (currentStream?.videoUrl != null && currentStream?.audioUrl != null && !combinedRetry && cur != null) {
                    combinedRetry = true
                    loadCurrent(position.value, combined = true)
                } else if (tryNextSignal()) {
                    // Canal en directo: se prueba la siguiente señal del mismo canal.
                } else if (Prefs.settings.value.hwAccel && !softwareRetry && state.value.current != null && state.value.current?.live != true) {
                // Si falla con aceleración por hardware, se reintenta una vez por software.
                    softwareRetry = true
                    loadCurrent(position.value, software = true)
                } else state.update { it.copy(playing = false, buffering = false, error = true, errorText = if (it.current?.live == true) liveDownText() else it.errorText) }
            }
            MediaPlayer.Event.TimeChanged -> onTime(e.timeChanged)
            MediaPlayer.Event.LengthChanged -> if (e.lengthChanged > 0) state.update { it.copy(duration = e.lengthChanged) }
            MediaPlayer.Event.Buffering -> {
                val b = e.buffering < 100f
                if (state.value.buffering != b) state.update { it.copy(buffering = b) }
            }
            MediaPlayer.Event.SeekableChanged -> state.update { it.copy(seekable = e.seekable) }
            MediaPlayer.Event.Vout -> { state.update { it.copy(vout = e.voutCount) }; refreshTracks() }
            MediaPlayer.Event.ESAdded, MediaPlayer.Event.ESDeleted, MediaPlayer.Event.ESSelected -> refreshTracks()
        }
    }

    private var metaCheckedAt = 0L

    /** En radios y directos, el título de lo que suena cambia con el tiempo: se mira cada pocos segundos. */
    private fun refreshNowPlaying() {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - metaCheckedAt < 4_000) return
        metaCheckedAt = now
        val m = mp?.media ?: return
        val np = try { m.getMeta(IMedia.Meta.NowPlaying)?.trim()?.takeIf { it.isNotBlank() && !it.startsWith("http", true) } } catch (_: Throwable) { null } finally { m.release() }
        if (np != state.value.nowPlaying) state.update { it.copy(nowPlaying = np) }
    }

    private fun onTime(t: Long) {
        maybeCrossfade(t)
        maybePrefetch(t)
        val s = state.value
        if (s.current?.live == true || s.current?.isNetwork == true && s.duration <= 0) refreshNowPlaying()
        // SponsorBlock: salta los tramos marcados de los vídeos de YouTube.
        s.segments.firstOrNull { t >= it.start && t < it.end - 600 && it.start !in skippedSegments }?.let { seg ->
            skippedSegments += seg.start
            mp?.setTime(seg.end)
            position.value = seg.end
            notices.tryEmit(dev.xito.player.data.I18n.L("Saltado: {0}", dev.xito.player.data.I18n.L(SponsorBlock.label(seg.category))))
            return
        }
        // Silencio al final de una canción: pasa a la siguiente.
        silence?.let { b ->
            if (!s.audioMode || s.current?.isVideo == true) return@let
            if (b.endMs < s.duration && t >= b.endMs && s.duration - t > 1200 && fadeJob?.isActive != true && s.repeat != 2) {
                silence = null
                if (s.index < s.queue.lastIndex || s.repeat == 1) next()
                return
            }
        }
        // Intro y créditos: saltar solos (según Ajustes). Una vez por vídeo, para poder volver atrás a propósito.
        if (autoSkipCheck(s, t)) return
        if (s.abEnd > 0 && s.abStart >= 0 && t >= s.abEnd) {
            position.value = s.abStart
            mp?.setTime(s.abStart)
            return
        }
        position.value = t
        // Guarda la posición cada pocos segundos por si Android cierra la app.
        val now = System.currentTimeMillis()
        if (now - lastSavedAt > 8000) {
            lastSavedAt = now
            if (s.current?.isVideo == false && s.current?.live != true) Library.savePosition(t)
        }
    }

    private fun refreshTracks() {
        val m = mp ?: return
        runCatching {
            val audio = m.audioTracks?.filter { it.id != -1 }?.map { TrackInfo(it.id, it.name ?: I18n.L("Pista {0}", it.id)) }.orEmpty()
            val subs = m.spuTracks?.filter { it.id != -1 }?.map { TrackInfo(it.id, it.name ?: I18n.L("Subtítulo {0}", it.id)) }.orEmpty()
            val v = m.currentVideoTrack
            // Los vídeos grabados en vertical vienen "tumbados": se intercambian ancho y alto.
            val turned = v != null && v.orientation >= 4
            val vw = if (v == null) 0 else if (turned) v.height else v.width
            val vh = if (v == null) 0 else if (turned) v.width else v.height
            val chapters = runCatching {
                m.getChapters(-1)?.mapIndexed { i, c -> ChapterInfo(i, c.name?.takeIf { n -> n.isNotBlank() } ?: I18n.L("Capítulo {0}", i + 1), c.timeOffset) }
            }.getOrNull().orEmpty()
            state.update {
                it.copy(
                    audioTracks = audio, subTracks = subs, audioTrack = m.audioTrack, subTrack = m.spuTrack,
                    videoWidth = if (vw > 0) vw else it.videoWidth, videoHeight = if (vh > 0) vh else it.videoHeight,
                    chapters = if (chapters.size > 1) chapters else emptyList(),
                )
            }
        }
    }

    // ------------------------------------------------------------------ Cola

    fun playQueue(items: List<MediaEntry>, index: Int, shuffle: Boolean = false, asAudio: Boolean = false) {
        if (items.isEmpty()) return
        saveResume()
        setArtistMode(null)
        setAnchors(items, index)
        parkFor(items[index.coerceIn(0, items.lastIndex)].isVideo)
        original = items
        val start = index.coerceIn(0, items.lastIndex)
        if (shuffle) {
            val first = items[start]
            val q = listOf(first) + (items - first).shuffled()
            state.update { it.copy(queue = q, index = 0, shuffle = true, asAudio = asAudio) }
        } else {
            state.update { it.copy(queue = items, index = start, shuffle = false, asAudio = asAudio) }
        }
        loadCurrent()
    }

    fun playShuffled(items: List<MediaEntry>) {
        if (items.isNotEmpty()) playQueue(items, items.indices.random(), shuffle = true)
    }

    /** Deja preparada la última cola de música, en pausa, sin cargar nada todavía. */
    fun restore(items: List<MediaEntry>, index: Int, at: Long) {
        if (items.isEmpty() || state.value.current != null) return
        original = items
        restoreArtistMode()
        loaded = false
        ended = false
        val i = index.coerceIn(0, items.lastIndex)
        state.update { State(queue = items, index = i, duration = items[i].duration, speed = it.speed, repeat = it.repeat) }
        position.value = at.coerceAtLeast(0)
    }

    /** Añade varias al final de la cola sin cortar lo que suena (radio de YouTube Music…). */
    fun appendQueue(items: List<MediaEntry>) {
        if (items.isEmpty()) return
        if (state.value.queue.isEmpty()) { playQueue(items, 0); return }
        val known = state.value.queue.mapTo(HashSet()) { it.key }
        val fresh = items.filter { it.key !in known }
        original = original + fresh
        state.update { it.copy(queue = it.queue + fresh) }
        saveSession()
    }

    fun addToQueue(item: MediaEntry) {
        if (state.value.queue.isEmpty()) { playQueue(listOf(item), 0); return }
        original = original + item
        state.update { it.copy(queue = it.queue + item) }
        saveSession()
    }

    fun playNext(item: MediaEntry) {
        val s = state.value
        if (s.queue.isEmpty()) { playQueue(listOf(item), 0); return }
        original = original + item
        state.update { it.copy(queue = it.queue.toMutableList().apply { add(s.index + 1, item) }) }
        saveSession()
    }

    /** Mete [item] en la posición [at] de la cola (Jam: las canciones de los invitados van en orden de llegada). */
    fun insertAt(at: Int, item: MediaEntry) {
        val s = state.value
        if (s.queue.isEmpty()) { playQueue(listOf(item), 0); return }
        original = original + item
        state.update { it.copy(queue = it.queue.toMutableList().apply { add(at.coerceIn(it.index + 1, size), item) }) }
        saveSession()
    }

    fun jumpTo(index: Int) {
        if (index !in state.value.queue.indices) return
        saveResume()
        state.update { it.copy(index = index) }
        loadCurrent()
    }

    fun removeAt(index: Int) {
        val s = state.value
        if (index !in s.queue.indices || index == s.index) return
        val item = s.queue[index]
        original = original - item
        state.update { it.copy(queue = it.queue.toMutableList().apply { removeAt(index) }, index = if (index < it.index) it.index - 1 else it.index) }
        saveSession()
    }

    /** «Deshacer» al quitar de la cola: vuelve a su sitio exacto (también si estaba antes de la que suena). */
    fun restoreAt(index: Int, item: MediaEntry) {
        val s = state.value
        if (s.queue.isEmpty()) { playQueue(listOf(item), 0); return }
        val at = index.coerceIn(0, s.queue.size)
        original = original + item
        state.update { it.copy(queue = it.queue.toMutableList().apply { add(at, item) }, index = if (at <= it.index) it.index + 1 else it.index) }
        saveSession()
    }

    /** Pone la canción [index] justo después de la que suena (2.26). */
    fun moveNext(index: Int) {
        val s = state.value
        if (index !in s.queue.indices || index == s.index || index == s.index + 1) return
        val q = s.queue.toMutableList()
        val item = q.removeAt(index)
        val cur = if (index < s.index) s.index - 1 else s.index
        q.add(cur + 1, item)
        state.update { it.copy(queue = q, index = cur) }
        saveSession()
    }

    /** Quita todo lo que viene después de la que suena (2.26). */
    fun clearUpcoming() {
        val s = state.value
        if (s.index + 1 >= s.queue.size) return
        val keep = s.queue.subList(0, s.index + 1).toList()
        original = original.filter { o -> keep.any { it === o } }
        state.update { it.copy(queue = keep) }
        saveSession()
    }

    /** Mueve una pista de la cola una posición arriba o abajo. */
    fun moveInQueue(index: Int, delta: Int) {
        val s = state.value
        val to = index + delta
        if (index !in s.queue.indices || to !in s.queue.indices) return
        val q = s.queue.toMutableList()
        val item = q.removeAt(index)
        q.add(to, item)
        val newIndex = when (s.index) { index -> to; to -> index; else -> s.index }
        state.update { it.copy(queue = q, index = newIndex) }
        saveSession()
    }

    /** Retraso de audio guardado en Ajustes (más el extra si hay auriculares Bluetooth). */
    private fun applyAudioSync() {
        val s = Prefs.settings.value
        val bluetooth = runCatching {
            audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any {
                it.type == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || (android.os.Build.VERSION.SDK_INT >= 31 && it.type == android.media.AudioDeviceInfo.TYPE_BLE_HEADSET)
            }
        }.getOrDefault(false)
        val ms = s.audioDelay + if (bluetooth) s.btDelay else 0
        if (ms != 0) setAudioDelay(ms.toLong())
    }

    /** Crea el Media de una entrada; si hace falta abrir un descriptor, queda guardado en [pfd]. */
    private fun buildMedia(l: LibVLC, entry: MediaEntry): Media {
        val file = entry.path?.let { File(it) }
        return when {
            file != null && file.canRead() -> Media(l, file.absolutePath)
            entry.uri.scheme == "content" -> {
                val d = app.contentResolver.openFileDescriptor(entry.uri, "r") ?: throw IllegalStateException(I18n.L("No se pudo abrir"))
                pfd = d
                Media(l, d.fileDescriptor)
            }
            else -> Media(l, entry.uri)
        }
    }

    // ------------------------------------------------------------ Crossfade

    private var fadeJob: Job? = null

    /** Cerca del final de una canción, arranca la siguiente y funde una con otra. */
    private fun maybeCrossfade(t: Long) {
        val cf = Prefs.settings.value.crossfade * 1000L
        if (cf <= 0 || fadeJob?.isActive == true) return
        val s = state.value
        val cur = s.current ?: return
        if (!s.playing || cur.isVideo || cur.isNetwork || s.asAudio || s.repeat == 2 || s.sleepEndOfTrack || s.abEnd > 0) return
        if (s.duration < cf * 3 || s.duration - t > cf) return
        val nextIndex = if (s.index < s.queue.lastIndex) s.index + 1 else if (s.repeat == 1) 0 else return
        val next = s.queue[nextIndex]
        if (next.isVideo || next.isNetwork) return
        crossfadeTo(nextIndex, s.duration - t)
    }

    private fun crossfadeTo(nextIndex: Int, ms: Long) {
        val old = mp ?: return
        val l = lib ?: return
        val entry = state.value.queue[nextIndex]
        val oldPfd = pfd
        pfd = null
        val next = MediaPlayer(l)
        val media = try { buildMedia(l, entry) } catch (t: Throwable) { pfd = oldPfd; next.release(); return }
        media.setHWDecoderEnabled(Prefs.settings.value.hwAccel, false)
        next.media = media
        media.release()
        old.setEventListener(null)
        next.setEventListener(::onEvent)
        next.volume = 0
        next.play()
        next.rate = state.value.speed
        mp = next
        generation++
        ended = false
        loaded = true
        delayApplied = false
        softwareRetry = false
        position.value = 0
        state.update {
            it.copy(
                index = nextIndex, duration = entry.duration, playing = true, buffering = false, error = false, ended = false,
                audioTracks = emptyList(), subTracks = emptyList(), audioTrack = -1, subTrack = -1, abStart = -1, abEnd = -1, chapters = emptyList(), nowPlaying = null,
            )
        }
        applyEq(save = false)
        Library.addHistory(entry.key)
        saveSession()
        fadeJob = scope.launch {
            val steps = (ms.coerceIn(500, 15_000) / 50).toInt()
            try {
                for (i in 1..steps) {
                    val f = i / steps.toFloat()
                    val boost = state.value.boost
                    // Curva de igual potencia: el volumen total no baja a mitad del fundido.
                    runCatching { old.volume = (boost * kotlin.math.cos(f * Math.PI / 2)).toInt() }
                    runCatching { if (mp === next) next.volume = (boost * kotlin.math.sin(f * Math.PI / 2)).toInt() }
                    delay(50)
                }
            } finally {
                if (mp === next) runCatching { next.volume = state.value.boost }
                background.execute { runCatching { old.stop() }; runCatching { old.release() }; runCatching { oldPfd?.close() } }
            }
        }
    }

    /** Volver a intentarlo tras un error (botón "Reintentar"). */
    fun retry() {
        softwareRetry = false; combinedRetry = false; freshRetry = false
        state.value.current?.let { Resolver.forget(it.uri.toString()) }
        state.update { it.copy(error = false, errorText = null) }
        loadCurrent(position.value.coerceAtLeast(0))
    }

    private fun loadCurrent(startAt: Long = -1, software: Boolean = false, combined: Boolean = false, fresh: Boolean = false) {
        // Lo último que se abrió (vídeo o música), para ofrecer "seguir" al volver a abrir la app.
        state.value.current?.let { e -> if (!e.live) Prefs.putString("lastKind", if (e.isVideo && !state.value.asAudio) "video" else "music") }
        fadeJob?.cancel()
        val entry = state.value.current ?: return
        if (needsRecreate && renderer == null) releaseEngine()
        val m = ensure()
        val l = lib ?: return
        // Motor nuevo (ajustes cambiados, tras un fundido…) con la pantalla abierta: se le engancha, o solo se oiría.
        attachedLayout?.let { lay -> if (viewsOn !== m) runCatching { m.attachViews(lay, null, true, useTexture); viewsOn = m } }
        generation++
        ended = false
        loaded = true
        delayApplied = false
        if (!software) softwareRetry = false
        if (!combined && !software && !fresh) { combinedRetry = false; freshRetry = false }
        runCatching { pfd?.close() }
        pfd = null
        val resumeAt = when {
            startAt >= 0 -> startAt
            entry.isVideo && Prefs.settings.value.resume -> Prefs.resumePosition(entry.key)
            else -> 0L
        }
        position.value = resumeAt
        state.update {
            it.copy(
                duration = entry.duration, buffering = true, error = false, errorText = null, playing = false, ended = false,
                audioTracks = emptyList(), subTracks = emptyList(), audioTrack = -1, subTrack = -1,
                videoWidth = 0, videoHeight = 0, seekable = true, audioDelayMs = 0, subDelayMs = 0,
                abStart = -1, abEnd = -1, chapters = emptyList(), vout = 0, nowPlaying = null,
            )
        }
        currentStream = null
        silence = null
        skippedSegments.clear()
        state.update { it.copy(resolving = false, audioOnlyStream = false, segments = emptyList()) }
        val gen = generation
        tv?.let { d ->
            background.execute { runCatching { m.stop() } }
            sendToTv(d, entry, resumeAt, gen)
            return
        }
        if (Resolver.needsResolve(entry.uri) && !(entry.live && Resolver.isDirectStream(entry.uri))) {
            // Enlace de YouTube u otra web: primero se saca la dirección real con yt-dlp.
            state.update { it.copy(resolving = true, resolveStage = null, holdPaused = false) }
            // Lo anterior se calla ya (antes seguía sonando unos segundos con la canción nueva en pantalla).
            if (renderer == null) background.execute { if (gen == generation) runCatching { m.stop() } }
            scope.launch {
                val result = runCatching {
                    // Chromecast (motor de VLC): no le llega el sonido si va aparte → un solo archivo (o solo el audio en música).
                    val audioOnly = !entry.isVideo || state.value.asAudio
                    Resolver.resolve(app, entry.uri.toString(), combined || (renderer != null && !audioOnly), live = entry.live, audioOnly = audioOnly) { st -> if (gen == generation) state.update { it.copy(resolveStage = st) } }
                }
                if (gen != generation) return@launch
                state.update { it.copy(resolving = false, resolveStage = null) }
                val stream = result.getOrNull()
                if (stream == null) {
                    Diag.e("resolver", "no se pudo abrir el enlace", result.exceptionOrNull())
                    val reason = result.exceptionOrNull()?.let { Resolver.friendly(it) }
                    if (entry.live && tryNextSignal()) return@launch
                    if (entry.live) { state.update { it.copy(buffering = false, playing = false, error = true, errorText = reason ?: liveDownText()) }; return@launch }
                    if (Resolver.isYoutube(entry.uri)) {
                        // YouTube sin yt-dlp no funciona: mejor decir por qué.
                        state.update { it.copy(buffering = false, playing = false, error = true, errorText = reason) }
                    } else {
                        // yt-dlp no lo reconoce: se prueba directamente con el motor.
                        state.update { it.copy(errorText = reason) }
                        startMedia(m, l, entry, null, resumeAt, software)
                    }
                    return@launch
                }
                currentStream = stream
                // Historial de YouTube (para "Seguir viendo" en la pantalla de YouTube).
                stream.youtubeId?.let { id -> if (!entry.live && id.length == 11 && entry.isVideo) YouTubeHistory.add(Resolver.YtVideo(id, stream.title, stream.uploader, stream.durationMs / 1000, false)) }
                // Un canal de TV conserva su nombre y su logo; un vídeo normal toma los de la web.
                // Canciones de YouTube Music: se quedan con su título, artista y carátula cuadrada.
                val updated = if (entry.live) entry.copy(remoteId = null, duration = 0)
                    else if (!entry.isVideo && entry.remoteId != null && entry.thumb != null) entry.copy(duration = stream.durationMs.takeIf { it > 0 } ?: entry.duration)
                    else entry.copy(title = stream.title, artist = stream.uploader, thumb = stream.thumbnail, remoteId = stream.youtubeId, duration = stream.durationMs)
                state.update { st ->
                    st.copy(queue = st.queue.toMutableList().also { q -> if (st.index in q.indices) q[st.index] = updated }, duration = stream.durationMs, audioOnlyStream = stream.videoUrl == null)
                }
                startMedia(m, l, updated, stream, resumeAt, software)
                if (stream.youtubeId != null && Prefs.settings.value.sponsorBlock) {
                    val segs = SponsorBlock.segments(stream.youtubeId, Prefs.settings.value.sbCategories)
                    if (gen == generation) state.update { it.copy(segments = segs) }
                }
            }
            return
        }
        startMedia(m, l, entry, null, resumeAt, software)
        analyzeLocal(entry, gen)
        // Silencio al principio y al final de las canciones.
        if (!entry.isVideo && !entry.isNetwork && Prefs.settings.value.skipSilence && resumeAt == 0L) {
            scope.launch(Dispatchers.IO) {
                val b = Silence.analyze(app, entry, entry.duration) ?: return@launch
                kotlinx.coroutines.withContext(Dispatchers.Main) {
                    if (gen != generation) return@withContext
                    silence = b
                    if (b.startMs > 0 && position.value < b.startMs) seekTo(b.startMs)
                }
            }
        }
    }

    /**
     * Archivos del teléfono: patrocinios con SponsorBlock si el nombre lleva el identificador de YouTube,
     * partes sin música en canciones y detección automática de intro y créditos en series.
     */
    private fun analyzeLocal(entry: MediaEntry, gen: Int) {
        if (entry.isNetwork) return
        val cfg = Prefs.settings.value
        scope.launch(Dispatchers.IO) {
            val found = ArrayList<SponsorBlock.Segment>()
            val yt = dev.xito.player.features.ContentScan.youtubeIdOf(entry)
            if (yt != null && cfg.sponsorBlock) found += SponsorBlock.segments(yt, cfg.sbCategories)
            val audioLike = !entry.isVideo || state.value.asAudio
            if (audioLike && cfg.skipNonMusic && entry.duration > 0) found += dev.xito.player.features.ContentScan.analyze(app, entry, entry.duration)
            if (found.isNotEmpty()) kotlinx.coroutines.withContext(Dispatchers.Main) {
                if (gen == generation) state.update { it.copy(segments = (it.segments + found).sortedBy { s -> s.start }) }
            }
            if (entry.isVideo && !state.value.asAudio && cfg.autoIntro && cfg.skipIntro != 2 && Prefs.introOf(entry.folderPath) == null) {
                delay(6000) // que el vídeo arranque primero
                if (gen != generation) return@launch
                val d = state.value.duration.takeIf { it > 0 } ?: entry.duration
                // Se compara con el episodio siguiente y, si no aparece la intro, con el anterior.
                for (dir in listOf(1, -1)) {
                    if (gen != generation) return@launch
                    val other = folderNeighbor(entry, dir) ?: continue
                    val m = runCatching { dev.xito.player.features.IntroDetector.analyze(app, entry, d, other, other.duration) }.getOrNull()
                    if (m != null && m.hasIntro) break
                }
            }
        }
    }

    private var saverNoticeShown = false

    /** Prepara el Media y lo lanza. Las llamadas pesadas del motor van en su propio hilo para no congelar la pantalla. */
    private fun startMedia(m: MediaPlayer, l: LibVLC, entry: MediaEntry, stream: Resolver.Stream?, resumeAt: Long, software: Boolean) {
        val oldPfd = pfd
        pfd = null
        val media: Media = try {
            if (stream != null) Media(l, Uri.parse(stream.videoUrl ?: stream.audioUrl)) else buildMedia(l, entry)
        } catch (t: Throwable) {
            runCatching { oldPfd?.close() }
            state.update { it.copy(buffering = false, error = true) }
            return
        }
        media.setHWDecoderEnabled(Prefs.settings.value.hwAccel && !software, false)
        // Pantalla de un móvil que se está duplicando en la tele: lo más al momento posible.
        if (entry.uri.path?.startsWith("/zpm/") == true) {
            media.addOption(":network-caching=300"); media.addOption(":clock-jitter=0"); media.addOption(":clock-synchro=0")
        }
        if (resumeAt > 0 && !entry.live) media.addOption(":start-time=${resumeAt / 1000}")
        entry.subs.forEach { runCatching { media.addSlave(IMedia.Slave(IMedia.Slave.Type.Subtitle, 4, it)) } }
        // Título y artista de verdad (si no, el Chromecast y los mandos del coche enseñan «videoplayback» o la dirección).
        if (entry.title.isNotBlank()) media.addOption(":meta-title=${entry.title.replace('\n', ' ')}")
        if (entry.artist.isNotBlank()) { media.addOption(":meta-artist=${entry.artist.replace('\n', ' ')}"); media.addOption(":meta-author=${entry.artist.replace('\n', ' ')}") }
        // Enviando a la tele: calidad de la conversión según Ajustes (0 ahorro · 1 normal · 2 alta).
        if (renderer != null) media.addOption(":sout-chromecast-conversion-quality=" + when (Prefs.settings.value.castQuality) { 0 -> 2; 2 -> 0; else -> 1 })
        // Canales de la lista mundial que piden cabeceras para abrirse.
        if (stream == null && entry.live) dev.xito.player.data.LiveTv.headersFor(entry.uri.toString()).let { h ->
            h["User-Agent"]?.let { media.addOption(":http-user-agent=$it") }
            h["Referer"]?.let { media.addOption(":http-referrer=$it") }
        }
        // Ahorro de datos: las emisiones que se adaptan (directos, HLS, DASH) no pasan de la calidad elegida.
        if (stream != null || entry.isNetwork) dev.xito.player.features.DataSaver.maxHeight()?.let { h ->
            media.addOption(":adaptive-maxheight=$h"); media.addOption(":adaptive-maxwidth=${h * 16 / 9}")
            if (!saverNoticeShown) { saverNoticeShown = true; notices.tryEmit(dev.xito.player.data.I18n.L("Ahorro de datos: calidad hasta {0}p", h)) }
        }
        if (stream != null) {
            stream.headers["User-Agent"]?.let { media.addOption(":http-user-agent=${it}") }
            stream.headers["Referer"]?.let { media.addOption(":http-referrer=${it}") }
            // YouTube da el vídeo y el audio por separado en la mejor calidad: el audio entra como pista extra.
            if (stream.videoUrl != null && stream.audioUrl != null) {
                if (renderer != null && !combinedRetry) {
                    combinedRetry = true
                    media.release()
                    loadCurrent(resumeAt, combined = true)
                    return
                }
                media.addSlave(IMedia.Slave(IMedia.Slave.Type.Audio, 4, stream.audioUrl))
            }
            // Cuánto se guarda antes de empezar: poco para música (empieza antes); algo más para vídeo.
            val caching = when {
                stream.videoUrl == null || !entry.isVideo || state.value.asAudio -> 1000
                Prefs.settings.value.maxQuality -> 2500
                else -> 2000
            }
            media.addOption(":network-caching=$caching")
        }
        requestFocus()
        val gen = generation
        val speed = state.value.speed
        val volume = state.value.boost
        background.execute {
            if (gen != generation) { media.release(); runCatching { oldPfd?.close() }; return@execute }
            runCatching {
                m.setRenderer(renderer)
                m.media = media
                media.release()
                m.volume = volume
                m.play()
                m.rate = speed
            }
            runCatching { oldPfd?.close() }
            scope.launch { if (gen == generation) applyEq(save = false) }
        }
        if (!entry.isNetwork) Library.addHistory(entry.key)
        saveSession()
    }

    /** Si un vídeo suena pero no se ve (fallo del decodificador del móvil), se reintenta por software. */
    private fun startWatchdog() {
        watchdog?.cancel()
        val s = state.value
        val cur = s.current ?: return
        if (!cur.isVideo || s.asAudio || renderer != null || attachedLayout == null) return
        val gen = generation
        watchdog = scope.launch {
            delay(3500)
            val now = state.value
            if (gen != generation || !now.playing || now.vout > 0 || now.audioOnlyStream || attachedLayout == null) return@launch
            val m = mp ?: return@launch
            val hasVideo = runCatching { m.videoTracksCount > 0 }.getOrDefault(false)
            if (!hasVideo) return@launch
            if (Prefs.settings.value.hwAccel && !softwareRetry) {
                softwareRetry = true
                loadCurrent(position.value, software = true)
            } else {
                runCatching { if (m.videoTrack == -1) m.videoTracks?.firstOrNull { it.id != -1 }?.let { m.setVideoTrack(it.id) }; m.updateVideoSurfaces() }
            }
        }
    }

    private var castVolume = 100

    /** Enviando a la tele: los botones de volumen del móvil cambian el de la tele. Devuelve true si se ha usado. */
    fun castVolumeStep(up: Boolean): Boolean {
        if (tv != null) { dev.xito.player.features.TvLink.volumeStep(up); return true }
        if (renderer == null) return false
        val m = mp ?: return false
        castVolume = (castVolume + if (up) 10 else -10).coerceIn(0, 100)
        runCatching { m.volume = castVolume }
        notices.tryEmit(I18n.L("Volumen de la tele: {0} %", castVolume))
        return true
    }

    /** Envía la reproducción a un Chromecast u otro receptor (o la devuelve al teléfono con null). */
    fun setRenderer(item: org.videolan.libvlc.RendererItem?) {
        if (item != null && tv != null) { tv = null; dev.xito.player.features.TvLink.disconnect(stopTv = true) }
        castVolume = 100
        renderer = item
        state.update { it.copy(casting = item?.let { r -> r.displayName ?: r.name }) }
        val m = mp ?: return
        if (state.value.current != null && loaded) {
            val at = position.value
            background.execute { runCatching { m.stop() } }
            loadCurrent(at)
        } else runCatching { m.setRenderer(item) }
    }

    // ------------------------------------------------------------ ZeroPlayer TV

    /** Envía la reproducción a ZeroPlayer TV (o la devuelve al móvil con null), siguiendo por donde iba. */
    fun setTv(d: dev.xito.player.features.TvLink.Device?, stopTv: Boolean = true, resumeHere: Boolean = true) {
        val old = tv
        if (d != null && renderer != null) { renderer = null; dev.xito.player.features.Cast.current.value = null; runCatching { mp?.setRenderer(null) } }
        if (old != null && old != d) dev.xito.player.features.TvLink.disconnect(stopTv)
        tv = d
        dev.xito.player.features.TvLink.current.value = d
        state.update { it.copy(casting = d?.name) }
        val at = position.value
        if (state.value.current != null && (loaded || d != null)) {
            if (d == null && !resumeHere) {
                // Se ha perdido la tele: queda en pausa en el móvil, por donde iba (al darle a reproducir sigue aquí).
                loaded = false
                state.update { it.copy(playing = false, buffering = false) }
            } else loadCurrent(at)
        }
    }

    private fun sendToTv(d: dev.xito.player.features.TvLink.Device, entry: MediaEntry, startAt: Long, gen: Int) {
        val asAudio = state.value.asAudio
        remoteEnded = false
        state.update { it.copy(buffering = true) }
        scope.launch {
            val err = dev.xito.player.features.TvLink.load(d, entry, startAt.coerceAtLeast(0), asAudio)
            if (gen != generation || tv != d) return@launch
            if (err != null) {
                notices.tryEmit(err)
                setTv(null, stopTv = false, resumeHere = false)
            } else {
                Library.addHistory(entry.key)
                saveSession()
            }
        }
    }

    private var remoteEnded = false

    /** Lo que cuenta ZeroPlayer TV de lo que está reproduciendo (cada segundo). */
    fun remoteStatus(playing: Boolean, buffering: Boolean, position: Long, duration: Long, ended: Boolean, error: Boolean, errorText: String?) {
        if (tv == null) return
        this.position.value = position
        state.update {
            it.copy(playing = playing, buffering = buffering && !playing, duration = if (duration > 0) duration else it.duration,
                error = error, errorText = if (error) errorText else null, ended = false)
        }
        if (playing && PlaybackService.shouldRun(state.value)) PlaybackService.start(app)
        if (ended && !remoteEnded) { remoteEnded = true; this.ended = true; onEnded() }
        if (!ended) remoteEnded = false
    }

    /** ZeroPlayer TV: reproduce lo que llega del móvil, empezando en [startAt]. */
    fun playAt(items: List<MediaEntry>, index: Int, startAt: Long, asAudio: Boolean = false) {
        if (items.isEmpty()) return
        original = items
        state.update { it.copy(queue = items, index = index.coerceIn(0, items.lastIndex), shuffle = false, asAudio = asAudio) }
        loadCurrent(startAt.coerceAtLeast(0))
    }

    /** Directo: reconexiones seguidas (si se corta la señal, se vuelve a conectar al mismo canal, no se pasa al siguiente). */
    private var liveReconnects = 0
    private var liveStartedAt = 0L

    private fun liveDownText() = if (state.value.current?.uri?.path?.startsWith("/zpm/") == true) I18n.L("El móvil ha dejado de duplicar su pantalla")
        else I18n.L("Este canal no emite ahora mismo. Algunos canales solo se ven desde España")

    /** Cambia a la siguiente señal del canal en directo actual. Devuelve false si no quedan. */
    private fun tryNextSignal(): Boolean {
        val s = state.value
        val cur = s.current ?: return false
        if (!cur.live || cur.alts.isEmpty()) return false
        val nextEntry = cur.copy(uri = Uri.parse(cur.alts.first()), alts = cur.alts.drop(1))
        state.update { st -> st.copy(queue = st.queue.toMutableList().also { q -> if (st.index in q.indices) q[st.index] = nextEntry }) }
        softwareRetry = false; combinedRetry = false
        loadCurrent(-1)
        return true
    }

    private fun onEnded() {
        if (externalQueue) {
            // ZeroPlayer TV mandada desde el móvil: el móvil decide qué viene ahora.
            ended = true
            state.update { it.copy(playing = false, buffering = false, ended = true) }
            return
        }
        val s = state.value
        val entry = s.current
        if (entry != null && entry.live) {
            // Una emisión en directo no "acaba": si se corta, se reconecta (hasta 3 veces seguidas).
            if (System.currentTimeMillis() - liveStartedAt > 60_000) liveReconnects = 0
            if (liveReconnects < 3) { liveReconnects++; loadCurrent(-1); return }
            liveReconnects = 0
            if (tryNextSignal()) return
            state.update { it.copy(playing = false, buffering = false, error = true, errorText = liveDownText()) }
            return
        }
        if (entry != null && entry.isVideo) Prefs.saveResume(entry.key, 0, 0)
        if (s.sleepEndOfTrack) {
            state.update { it.copy(sleepEndOfTrack = false, playing = false, ended = !it.audioMode) }
            ended = true
            position.value = 0
            return
        }
        when {
            s.repeat == 2 -> loadCurrent(0)
            s.index < s.queue.lastIndex -> { state.update { it.copy(index = it.index + 1) }; loadCurrent(0) }
            s.repeat == 1 && s.queue.isNotEmpty() -> { state.update { it.copy(index = 0) }; loadCurrent(0) }
            // YouTube Music: al acabar la cola sigue sonando música parecida (como en la app de YouTube Music).
            entry != null && !entry.isVideo && entry.remoteId != null && Prefs.settings.value.ytmAutoRadio -> continueWithRadio(entry)
            // Serie: al acabar un episodio empieza el siguiente de la carpeta.
            entry != null && entry.isVideo && !s.asAudio && Prefs.settings.value.autoNext && folderNeighbor(entry, 1) != null -> next()
            else -> {
                ended = true
                position.value = 0
                state.update { it.copy(playing = false, buffering = false, ended = !it.audioMode) }
            }
        }
    }

    /** Añade a la cola canciones parecidas a [seed] (radio de YouTube Music) y sigue con la primera nueva. */
    private fun continueWithRadio(seed: MediaEntry) {
        state.update { it.copy(buffering = true) }
        scope.launch {
            val more = radioBatch(seed, 25)
            if (more.isEmpty()) {
                ended = true; position.value = 0
                state.update { it.copy(playing = false, buffering = false) }
                return@launch
            }
            original = original + more
            state.update { it.copy(queue = it.queue + more, index = it.queue.size) }
            loadCurrent(0)
        }
    }

    /**
     * Cola inteligente (como el "Echo Brain" de Echo Music): cuando empieza la última canción de YouTube Music,
     * se añaden ya las siguientes, parecidas a esta y a otra de las últimas (para que no sea siempre el mismo estilo).
     * Así la siguiente se puede preparar antes y no hay silencio entre canciones.
     */
    private var extendingFor: String? = null
    private fun maybeExtendQueue(t: Long) {
        val s = state.value
        val cur = s.current ?: return
        if (externalQueue) return
        if (t < 5000 || !Prefs.settings.value.ytmAutoRadio || cur.isVideo || s.asAudio || cur.remoteId == null || s.repeat != 0) return
        if (s.index < s.queue.lastIndex || extendingFor == cur.key) return
        extendingFor = cur.key
        scope.launch {
            val more = radioBatch(cur, 20)
            // Si mientras tanto has cambiado de canción o de lista, no se toca nada.
            val now = state.value
            if (more.isEmpty() || now.current?.key != cur.key || now.index < now.queue.lastIndex) return@launch
            original = original + more
            state.update { it.copy(queue = it.queue + more) }
        }
    }

    /**
     * Siguiente tanda de radio para la cola: mezcla la radio de [seed] con la de otra canción reciente de la cola
     * y la de una de tus favoritas, y la filtra con [dev.xito.player.features.QueueBrain] (sin repetidas, sin
     * lo escuchado hace poco, repartiendo artistas).
     */
    /**
     * Las canciones que TÚ elegiste para esta cola (no las que añadió la radio): la radio vuelve siempre a ellas,
     * para no ir derivando canción a canción hacia cosas que no tienen nada que ver.
     */
    private var anchors: List<MediaEntry> = emptyList()

    private fun setAnchors(items: List<MediaEntry>, index: Int) {
        val music = items.filter { it.remoteId != null && !it.isVideo }
        val chosen = items.getOrNull(index)?.takeIf { it.remoteId != null && !it.isVideo }
        anchors = (listOfNotNull(chosen) + music.filter { it != chosen }.shuffled().take(5)).distinctBy { it.remoteId }
    }

    /** La radio se ancla solo a esta canción (cuando la cola ya viene con su radio detrás). */
    fun anchorOn(e: MediaEntry) { if (e.remoteId != null) anchors = listOf(e) }

    /**
     * Cola de un artista: si pones algo desde la página de un artista, al acabarse sigue SOLO con canciones suyas
     * (antes seguía con la radio, que mete a otros artistas). [pool] son todas sus canciones conocidas.
     */
    private class ArtistMode(val name: String, val pool: List<MediaEntry>, val id: String? = null)
    @Volatile private var artistMode: ArtistMode? = null

    private fun setArtistMode(m: ArtistMode?) {
        artistMode = m
        Prefs.putString("queueArtist", m?.name.orEmpty())
        Prefs.putString("queueArtistId", m?.id.orEmpty())
    }

    fun playArtist(name: String, songs: List<MediaEntry>, index: Int, shuffle: Boolean = false, id: String? = null) {
        if (songs.isEmpty()) return
        if (shuffle) playShuffled(songs) else playQueue(songs, index)
        setArtistMode(ArtistMode(name, songs, id))
    }

    /** Han llegado más canciones del artista (su lista completa tarda un poco más que su página). */
    fun artistSongsLoaded(name: String, songs: List<MediaEntry>) {
        val m = artistMode ?: return
        if (m.name == name) artistMode = ArtistMode(name, (m.pool + songs).distinctBy { it.remoteId }, m.id)
    }

    /** Al abrir la app con la cola de la última vez: si era de un artista, sigue siéndolo. */
    private fun restoreArtistMode() {
        val name = Prefs.getString("queueArtist").orEmpty()
        if (name.isNotBlank() && artistMode == null) artistMode = ArtistMode(name, emptyList(), Prefs.getString("queueArtistId")?.ifBlank { null })
    }

    private suspend fun artistBatch(m: ArtistMode, limit: Int): List<MediaEntry> {
        val q = state.value.queue
        val inQueue = q.mapNotNullTo(HashSet()) { it.remoteId }
        var pool = m.pool
        var fresh = pool.filter { it.remoteId !in inQueue }
        if (fresh.size < limit) {
            // Se buscan más canciones suyas (solo suyas: las de otros artistas se descartan).
            val more = runCatching { dev.xito.player.features.YtMusic.artistSearch(m.name, id = m.id) }.getOrDefault(emptyList()).map { it.entry() }
            pool = (pool + more).distinctBy { it.remoteId }
            if (artistMode === m) artistMode = ArtistMode(m.name, pool, m.id)
            fresh = pool.filter { it.remoteId !in inQueue }
        }
        if (fresh.isEmpty()) {
            // Ya han sonado todas: vuelven a sonar mezcladas, sin repetir las últimas.
            val last = q.takeLast(minOf(20, pool.size / 2)).mapNotNullTo(HashSet()) { it.remoteId }
            fresh = pool.filter { it.remoteId !in last }
        }
        val recent = dev.xito.player.features.MusicHistory.recent(40).mapTo(HashSet()) { it.id }
        return (fresh.filter { it.remoteId !in recent }.shuffled() + fresh.filter { it.remoteId in recent }.shuffled()).take(limit)
    }

    private suspend fun radioBatch(seed: MediaEntry, limit: Int): List<MediaEntry> {
        artistMode?.let { m -> artistBatch(m, limit).takeIf { it.isNotEmpty() }?.let { return it } }
        val q = state.value.queue
        // Semillas: lo que suena y una de las que elegiste tú (antes también una al azar del historial, y eso
        // hacía que la cola se fuera a otros estilos e idiomas).
        val anchor = anchors.firstOrNull { it.remoteId != seed.remoteId }?.takeIf { anchors.size == 1 || Math.random() < 0.6 }
            ?: anchors.filter { it.remoteId != seed.remoteId }.randomOrNull()
        val seeds = listOfNotNull(seed, anchor).distinctBy { it.remoteId }
        val lists = kotlinx.coroutines.coroutineScope {
            seeds.map { e -> async { runCatching { dev.xito.player.features.YtMusic.radio(e.remoteId!!) }.getOrDefault(emptyList()).filter { it.id != e.remoteId } } }.map { it.await() }
        }
        val brain = dev.xito.player.features.QueueBrain
        return brain.radioBatch(
            lists, knownIds = q.mapNotNullTo(HashSet()) { it.remoteId }, knownKeys = q.mapTo(HashSet()) { brain.songKey(it.title, it.artist) },
            recentIds = dev.xito.player.features.MusicHistory.recent(40).mapTo(HashSet()) { it.id },
            lastArtists = q.takeLast(2).map { brain.mainArtist(it.artist) }, limit = limit,
            seedTexts = (seeds + anchors).map { it.title + " " + it.artist },
            seedArtists = (seeds + anchors).map { brain.mainArtist(it.artist) }.toSet(),
        ).map { it.entry() }
    }

    /** Añade ya una tanda de canciones parecidas al final de la cola (botón de la cola). */
    fun extendNow() {
        val seed = state.value.current?.takeIf { it.remoteId != null && !it.isVideo } ?: state.value.queue.lastOrNull { it.remoteId != null && !it.isVideo } ?: return
        scope.launch {
            val more = radioBatch(seed, 15)
            if (more.isEmpty()) return@launch
            original = original + more
            state.update { it.copy(queue = it.queue + more) }
            saveSession()
        }
    }

    /** Mezcla solo lo que queda por sonar, repartiendo los artistas. */
    fun shuffleUpNext() {
        val s = state.value
        if (s.index !in s.queue.indices) return
        val head = s.queue.subList(0, s.index + 1)
        val rest = dev.xito.player.features.QueueBrain.smartShuffle(s.queue.drop(s.index + 1)) { dev.xito.player.features.QueueBrain.mainArtist(it.artist) }
        state.update { it.copy(queue = head + rest) }
        saveSession()
    }

    /** Quita todo lo que queda por sonar (la canción actual sigue). */
    fun clearUpNext() {
        val s = state.value
        if (s.index !in s.queue.indices) return
        val keep = s.queue.subList(0, s.index + 1).toList()
        original = original.filter { it in keep }
        state.update { it.copy(queue = keep) }
        saveSession()
    }

    /** Mueve una canción de [from] a [to] (arrastrar en la cola). */
    fun moveTo(from: Int, to: Int) {
        val s = state.value
        if (from !in s.queue.indices || to !in s.queue.indices || from == to) return
        val q = s.queue.toMutableList()
        val item = q.removeAt(from); q.add(to, item)
        val cur = s.current
        state.update { it.copy(queue = q, index = q.indexOf(cur).coerceAtLeast(0)) }
        saveSession()
    }

    /** Prepara la siguiente canción de internet mientras suena la actual, para que empiece sin esperar. */
    private var prefetchedFor: String? = null
    private fun maybePrefetch(t: Long) {
        maybeExtendQueue(t)
        val s = state.value
        val cur = s.current ?: return
        // A los pocos segundos de empezar ya se prepara la siguiente (así no hay espera entre canciones).
        if (!cur.isNetwork || cur.live || s.duration <= 0 || t < 6_000) return
        val next = s.queue.getOrNull(s.index + 1) ?: return
        if (!Resolver.needsResolve(next.uri) || prefetchedFor == next.key) return
        prefetchedFor = next.key
        scope.launch { Resolver.prefetch(app, next.uri.toString(), audioOnly = !next.isVideo || s.asAudio) }
    }

    // ------------------------------------------------------------ Controles

    fun play() {
        if (state.value.current == null) return
        if (tv != null) {
            if (ended || state.value.error || !loaded) { loadCurrent(if (ended) 0 else position.value); return }
            dev.xito.player.features.TvLink.cmd("play"); state.update { it.copy(playing = true) }; return
        }
        // Todavía cargando: no se vuelve a empezar, solo se quita la pausa pedida.
        if (state.value.resolving) { state.update { it.copy(holdPaused = false) }; return }
        if (!loaded) { loadCurrent(position.value); return }
        if (ended || state.value.error) { loadCurrent(0); return }
        requestFocus()
        ensure().play()
    }

    fun pause() {
        if (tv != null) { dev.xito.player.features.TvLink.cmd("pause"); state.update { it.copy(playing = false) }; saveResume(); return }
        if (state.value.resolving) { state.update { it.copy(holdPaused = true) }; return }
        mp?.pause()
        saveResume()
        if (state.value.current?.isVideo == false) Library.savePosition(position.value)
    }

    fun toggle() {
        val s = state.value
        // Mientras carga, el botón alterna entre "empezará sola" y "quedará en pausa".
        if (s.resolving) { state.update { it.copy(holdPaused = !it.holdPaused) }; return }
        if (s.playing) pause() else play()
    }

    /** Natural: "Episodio 2" va antes que "Episodio 10". */
    private fun naturalKey(t: String) = t.lowercase().replace(Regex("\\d+")) { it.value.padStart(8, '0') }

    /** El vídeo anterior o siguiente de la misma carpeta (episodios de una serie). */
    fun folderNeighbor(cur: MediaEntry, dir: Int): MediaEntry? {
        if (!cur.isVideo || cur.isNetwork) return null
        val folder = cur.folderPath.ifEmpty { cur.path?.substringBeforeLast('/') ?: return null }
        // Mismo orden que el elegido para la carpeta (por defecto, por nombre como episodios).
        val list = MediaRepo.sortFolder(MediaRepo.videos.value.filter { it.folderPath.ifEmpty { it.path?.substringBeforeLast('/').orEmpty() } == folder }, Prefs.folderSort(folder))
        val i = list.indexOfFirst { it.key == cur.key }
        return if (i < 0) null else list.getOrNull(i + dir)
    }

    /** Lo que sonará después: el siguiente de la cola o, con vídeos, el siguiente episodio de la carpeta. */
    fun upcoming(): MediaEntry? {
        val s = state.value
        s.queue.getOrNull(s.index + 1)?.let { return it }
        val cur = s.current ?: return null
        return if (cur.isVideo && !s.asAudio) folderNeighbor(cur, 1) else null
    }

    /** Tramo de la intro del vídeo actual: capítulos del archivo, marca de la serie o detección automática. */
    fun introRange(): Pair<Long, Long>? {
        val s = state.value
        val e = s.current ?: return null
        if (e.live) return null // en directo no hay intros ni créditos que saltar
        val words = listOf("intro", "opening", "apertura", "cabecera")
        val i = s.chapters.indexOfFirst { c -> words.any { c.name.lowercase().contains(it) } || c.name.trim().lowercase() == "op" }
        if (i >= 0) { val end = s.chapters.getOrNull(i + 1)?.time ?: s.duration; if (end > s.chapters[i].time) return s.chapters[i].time to end }
        Prefs.introOf(e.folderPath)?.let { return it }
        return dev.xito.player.features.IntroDetector.marksOf(e.key)?.takeIf { it.hasIntro }?.let { it.introStart to it.introEnd }
    }

    private var introSkippedFor: String? = null
    private var creditsSkippedFor: String? = null
    private var lastSkipCheck = 0L

    private fun autoSkipCheck(s: State, t: Long): Boolean {
        val e = s.current ?: return false
        if (!e.isVideo || s.asAudio || e.live || s.duration <= 0) return false
        val now = System.currentTimeMillis()
        if (now - lastSkipCheck < 400) return false
        lastSkipCheck = now
        val cfg = Prefs.settings.value
        if (cfg.skipIntro == 1 && introSkippedFor != e.key) {
            introRange()?.let { (a, b) ->
                if (t >= a + 300 && t < b - 1500) {
                    introSkippedFor = e.key
                    mp?.setTime(b); position.value = b
                    notices.tryEmit(dev.xito.player.data.I18n.L("Intro saltada"))
                    return true
                }
            }
        }
        if (cfg.skipCredits && creditsSkippedFor != e.key && s.repeat != 2) {
            val c = creditsStart()
            if (c != null && t >= c && s.duration - t > 3000 && upcoming() != null) {
                creditsSkippedFor = e.key
                notices.tryEmit(dev.xito.player.data.I18n.L("Créditos saltados"))
                next()
                return true
            }
        }
        return false
    }

    /** Dónde empiezan los créditos: capítulos del archivo → marca de la serie → detección automática (solo si es al final). */
    fun creditsStart(): Long? {
        val s = state.value
        val e = s.current ?: return null
        if (e.live) return null
        val d = s.duration.takeIf { it > 0 } ?: return null
        val words = listOf("credit", "crédito", "credito", "ending", "outro", "cierre")
        val i = s.chapters.indexOfFirst { c -> words.any { c.name.lowercase().contains(it) } || c.name.trim().lowercase() == "ed" }
        if (i >= 0 && s.chapters[i].time > d / 2) return s.chapters[i].time
        Prefs.creditsOf(e.folderPath).takeIf { it > 0 && d > it }?.let { return d - it }
        return dev.xito.player.features.IntroDetector.marksOf(e.key)
            ?.takeIf { it.hasCredits && it.creditsStart >= d * 0.72 && it.creditsStart < d - 5_000 }?.creditsStart
    }

    /** Salta al final de la intro. Devuelve false si este vídeo no tiene intro conocida. */
    fun skipIntro(): Boolean {
        val r = introRange() ?: return false
        seekTo(r.second)
        return true
    }

    fun next() {
        if (jamRoute?.invoke("next") == true) return
        if (externalQueue && remoteRoute?.invoke("next") == true) return
        val s = state.value
        if (s.queue.isEmpty()) return
        // Vídeos: al acabar la cola se pasa al siguiente episodio de la carpeta (también con la orden de voz “siguiente”).
        val cur = s.current
        if (cur != null && cur.isVideo && !cur.live && !s.asAudio && s.index >= s.queue.lastIndex) {
            val n = folderNeighbor(cur, 1)
            if (n != null) {
                saveResume()
                state.update { it.copy(queue = it.queue + n, index = it.queue.size) }
                loadCurrent(-1)
                return
            }
        }
        saveResume()
        val n = if (s.index < s.queue.lastIndex) s.index + 1 else 0
        state.update { it.copy(index = n) }
        loadCurrent(if (s.queue[n].isVideo) -1 else 0)
    }

    fun previous() {
        if (jamRoute?.invoke("prev") == true) return
        if (externalQueue && remoteRoute?.invoke("prev") == true) return
        val s = state.value
        if (s.queue.isEmpty()) return
        val cur = s.current
        if (position.value <= 4000 && s.index == 0 && cur != null && cur.isVideo && !cur.live && !s.asAudio) {
            val p = folderNeighbor(cur, -1)
            if (p != null) {
                saveResume()
                state.update { it.copy(queue = listOf(p) + it.queue, index = 0) }
                loadCurrent(-1)
                return
            }
        }
        if (cur?.live == true) {
            // Directo: "anterior" es el canal anterior (no volver al principio).
            if (s.index == 0) { if (s.queue.size > 1) { state.update { it.copy(index = it.queue.lastIndex) }; loadCurrent(-1) } else loadCurrent(-1); return }
            state.update { it.copy(index = it.index - 1) }; loadCurrent(-1); return
        }
        if (position.value > 4000 || s.index == 0) {
            if (!loaded || ended) loadCurrent(0) else seekTo(0)
            return
        }
        saveResume()
        state.update { it.copy(index = it.index - 1) }
        loadCurrent(if (s.queue[s.index - 1].isVideo) -1 else 0)
    }

    fun seekTo(ms: Long) {
        val d = state.value.duration
        val target = if (d > 0) ms.coerceIn(0, (d - 500).coerceAtLeast(0)) else ms.coerceAtLeast(0)
        if (!loaded) { position.value = target; return }
        if (ended) { loadCurrent(target); return }
        position.value = target
        if (tv != null) { dev.xito.player.features.TvLink.cmd("seek", target); return }
        mp?.setTime(target)
    }

    fun seekBy(deltaMs: Long) = seekTo(position.value + deltaMs)

    fun setSpeed(speed: Float) {
        val v = speed.coerceIn(0.25f, 4f)
        mp?.rate = v
        state.update { it.copy(speed = v) }
    }

    /** Velocidad 2× mientras se mantiene el dedo en la pantalla. */
    fun holdSpeed(on: Boolean) { mp?.rate = if (on) listOf(1.5f, 2f, 3f).getOrElse(Prefs.settings.value.holdRate) { 2f } else state.value.speed }

    fun toggleShuffle() {
        val s = state.value
        val cur = s.current ?: return
        if (!s.shuffle) {
            val q = listOf(cur) + dev.xito.player.features.QueueBrain.smartShuffle(s.queue - cur) { dev.xito.player.features.QueueBrain.mainArtist(it.artist) }
            state.update { it.copy(queue = q, index = 0, shuffle = true) }
        } else {
            val q = original.ifEmpty { s.queue }
            state.update { it.copy(queue = q, index = q.indexOf(cur).coerceAtLeast(0), shuffle = false) }
        }
        saveSession()
    }

    fun cycleRepeat() = state.update { it.copy(repeat = (it.repeat + 1) % 3) }

    /** Repetición A-B: primer toque marca A, segundo marca B, tercero la quita. */
    fun cycleAb() {
        val s = state.value
        val p = position.value
        when {
            s.abStart < 0 -> state.update { it.copy(abStart = p, abEnd = -1) }
            s.abEnd < 0 && p > s.abStart + 1000 -> state.update { it.copy(abEnd = p) }
            else -> state.update { it.copy(abStart = -1, abEnd = -1) }
        }
    }

    /** Amplificación del sonido, de 100 a 200 %. */
    fun setBoost(percent: Int) {
        val v = percent.coerceIn(0, 200)
        mp?.volume = v
        state.update { it.copy(boost = v) }
    }

    fun setChapter(index: Int) { runCatching { mp?.chapter = index } }

    // ------------------------------------------------- Música y vídeo a la vez

    /** Lo que sonaba antes (música o vídeo) cuando se empezó lo otro: se puede recuperar donde se quedó. */
    data class Parked(val queue: List<MediaEntry>, val index: Int, val position: Long, val video: Boolean, val asAudio: Boolean) {
        val current: MediaEntry? get() = queue.getOrNull(index)
    }
    val parked = MutableStateFlow<Parked?>(null)

    /** Al empezar vídeo con música puesta (o al revés), lo de antes se guarda en vez de perderse. */
    private fun parkFor(newVideo: Boolean) {
        val s = state.value
        val cur = s.current ?: return
        if (cur.isVideo != newVideo) {
            if (cur.isVideo) saveResume() else saveSession()
            parked.value = Parked(s.queue, s.index, position.value, cur.isVideo, s.asAudio)
        }
    }

    /**
     * Cambia entre la música y el vídeo: lo que suena se guarda donde está y vuelve lo otro.
     * La música empieza a sonar; un vídeo vuelve en pausa (se pone a pantalla completa al darle a reproducir).
     */
    fun swapSession() {
        val p = parked.value ?: return
        val s = state.value
        val cur = s.current
        if (cur != null) {
            if (s.playing) mp?.pause()
            if (cur.isVideo) saveResume() else saveSession()
            parked.value = Parked(s.queue, s.index, position.value, cur.isVideo, s.asAudio)
        } else parked.value = null
        bringBack(p, autoplay = !p.video)
    }

    /** Cierra lo que suena y deja lo guardado en su sitio, en pausa. */
    fun closeCurrent() {
        val p = parked.value ?: run { stop(); return }
        saveResume()
        parked.value = null
        if (state.value.playing) mp?.pause()
        bringBack(p, autoplay = false)
    }

    private fun bringBack(p: Parked, autoplay: Boolean) {
        val gen = ++generation
        val m = mp
        background.execute { if (gen == generation) runCatching { m?.stop() } }
        loaded = false
        ended = false
        original = p.queue
        val i = p.index.coerceIn(0, p.queue.lastIndex)
        state.update {
            it.copy(queue = p.queue, index = i, shuffle = false, asAudio = p.asAudio, playing = false, buffering = false, error = false, errorText = null,
                ended = false, duration = p.queue[i].duration, resolving = false)
        }
        position.value = p.position
        if (autoplay) play()
    }

    /** Pasa el vídeo actual al reproductor de música (solo sonido). */
    fun playVideoAsAudio() {
        if (state.value.current == null) return
        state.update { it.copy(asAudio = true, ended = false) }
        if (state.value.playing) PlaybackService.start(app)
    }

    fun backToVideo() = state.update { it.copy(asAudio = false) }

    /** Detiene todo y vacía la cola. */
    fun stop() {
        fadeJob?.cancel()
        mini.value = false
        saveResume()
        sleepJob?.cancel()
        val gen = ++generation
        val m = mp
        val oldFile = pfd
        pfd = null
        loaded = false
        state.value = State(speed = state.value.speed, boost = state.value.boost)
        position.value = 0
        abandonFocus()
        background.execute {
            if (gen == generation) runCatching { m?.stop() }
            runCatching { oldFile?.close() }
        }
        if (needsRecreate) releaseEngine()
    }

    private fun saveResume() {
        val s = state.value
        val e = s.current ?: return
        // Archivos del móvil y vídeos de YouTube (no directos): se recuerda por dónde ibas.
        val yt = e.isNetwork && !e.live && Resolver.isYoutube(e.uri) && s.duration > 60_000
        if (e.isVideo && (!e.isNetwork || yt) && !ended && loaded) Prefs.saveResume(e.key, position.value, s.duration, e.title)
    }

    /** Recuerda la cola de música para recuperarla al volver a abrir la app. */
    private fun saveSession() {
        val s = state.value
        if (s.current?.isVideo == false && s.queue.none { it.live }) {
            Library.saveSession(s.queue, s.index, position.value)
            Library.savePosition(position.value)
        }
    }

    // ---------------------------------------------------------------- Vídeo

    /** Vídeo en ventana pequeña dentro de la app. */
    val mini = MutableStateFlow(false)
    private var attachedLayout: VLCVideoLayout? = null
    /** El motor que tiene enganchada la pantalla (si el motor se rehace, hay que volver a engancharla). */
    private var viewsOn: MediaPlayer? = null
    private var useTexture = true

    /**
     * [textureView]: true en el móvil (se puede animar y poner en ventana pequeña); false en la tele, donde muchas
     * teles y Fire TV solo pintan el vídeo acelerado en una superficie normal (con la otra se oía pero se veía negro).
     */
    fun attach(layout: VLCVideoLayout, textureView: Boolean = true) {
        val m = ensure()
        runCatching { m.detachViews() }
        useTexture = textureView
        m.attachViews(layout, null, true, textureView)
        attachedLayout = layout
        viewsOn = m
        // Al volver de segundo plano, el motor puede haber apagado la pista de vídeo: se vuelve a encender.
        runCatching {
            if (state.value.current?.isVideo == true && m.videoTrack == -1) m.videoTracks?.firstOrNull { it.id != -1 }?.let { m.setVideoTrack(it.id) }
            m.updateVideoSurfaces()
        }
        recoverVideo(layout)
    }

    /**
     * La pantalla ha llegado cuando el vídeo ya sonaba (p. ej. la tele abre el reproductor al recibir del móvil, o
     * vuelves a la app): si no se pinta imagen, se vuelve a encender la pista de vídeo y, si aun así no sale, se
     * vuelve a abrir por donde iba. Antes se oía pero la pantalla se quedaba en negro.
     */
    private fun recoverVideo(layout: VLCVideoLayout) {
        // Solo si ya estaba sonando al llegar la pantalla (si llega antes, el vigilante normal se encarga).
        if (!state.value.playing || state.value.vout > 0) return
        val gen = generation
        scope.launch {
            repeat(2) { attempt ->
                delay(1600)
                val s = state.value
                val cur = s.current ?: return@launch
                if (gen != generation || attachedLayout !== layout || s.vout > 0 || !cur.isVideo || s.asAudio || s.audioOnlyStream) return@launch
                if (!loaded || tv != null || renderer != null || s.resolving || s.error || !s.playing) return@launch
                val m = mp ?: return@launch
                val ids = runCatching { m.videoTracks?.map { it.id }?.filter { it != -1 } }.getOrNull().orEmpty()
                if (ids.isEmpty()) return@launch
                if (attempt == 0) {
                    runCatching { m.setVideoTrack(-1); m.setVideoTrack(ids.first()); m.updateVideoSurfaces() }
                } else {
                    // Sigue sin imagen: se abre otra vez sin aceleración (el decodificador de algunas teles falla).
                    Diag.e("player", "sin imagen tras enganchar la pantalla: se vuelve a abrir")
                    val sw = Prefs.settings.value.hwAccel && !softwareRetry
                    if (sw) softwareRetry = true
                    loadCurrent(if (cur.live) -1 else position.value, software = sw)
                }
            }
        }
    }

    /** Suelta la imagen solo si sigue pintándose en [layout] (otra pantalla puede haberla cogido ya). */
    fun detach(layout: VLCVideoLayout? = null) {
        if (layout != null && layout !== attachedLayout) return
        runCatching { mp?.detachViews() }
        attachedLayout = null
        viewsOn = null
    }

    fun setScale(type: MediaPlayer.ScaleType) { mp?.videoScale = type }

    fun setAudioTrack(id: Int) { mp?.setAudioTrack(id); state.update { it.copy(audioTrack = id) } }

    fun setSubTrack(id: Int) { mp?.setSpuTrack(id); state.update { it.copy(subTrack = id) } }

    fun setAudioDelay(ms: Long) { mp?.setAudioDelay(ms * 1000); state.update { it.copy(audioDelayMs = ms) } }

    fun setSubDelay(ms: Long) { mp?.setSpuDelay(ms * 1000); state.update { it.copy(subDelayMs = ms) } }

    /** Añade un archivo de subtítulos elegido por el usuario. */
    fun addSubtitle(context: Context, uri: Uri, name: String) {
        scope.launch(Dispatchers.IO) {
            runCatching {
                val safe = name.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "subtitulos.srt" }
                val out = File(context.cacheDir, "subs").apply { mkdirs() }.resolve(safe)
                context.contentResolver.openInputStream(uri)?.use { input -> out.outputStream().use { input.copyTo(it) } }
                mp?.addSlave(IMedia.Slave.Type.Subtitle, Uri.fromFile(out), true)
            }
        }
    }

    /** Datos técnicos de lo que está sonando, para la hoja de información. */
    fun mediaInfo(): List<Pair<String, String>> {
        val s = state.value
        val e = s.current ?: return emptyList()
        val out = ArrayList<Pair<String, String>>()
        out += I18n.L("Nombre") to e.title
        if (e.path != null) out += I18n.L("Ubicación") to e.path else out += I18n.L("Dirección") to e.uri.toString()
        if (e.size > 0) out += I18n.L("Tamaño") to formatSize(e.size)
        if (s.duration > 0) out += I18n.L("Duración") to formatTime(s.duration)
        runCatching {
            val media = mp?.media ?: return@runCatching
            try {
                for (i in 0 until media.trackCount) {
                    when (val t = media.getTrack(i)) {
                        is IMedia.VideoTrack -> {
                            val fps = if (t.frameRateDen > 0) I18n.L(" · %.2f fps").format(t.frameRateNum / t.frameRateDen.toFloat()) else ""
                            out += I18n.L("Vídeo") to "${t.codec ?: "?"} · ${t.width}×${t.height}${fps}" + bitrate(t.bitrate)
                        }
                        is IMedia.AudioTrack -> {
                            val lang = t.language?.takeIf { it.isNotBlank() }?.let { " · ${it}" } ?: ""
                            val channels = when (t.channels) { 1 -> "mono"; 2 -> I18n.L("estéreo"); else -> I18n.L("{0} canales", t.channels) }
                            out += I18n.L("Audio") to I18n.L("{0} · {1} · {2} Hz", t.codec ?: "?", channels, t.rate) + bitrate(t.bitrate) + lang
                        }
                        is IMedia.SubtitleTrack -> out += I18n.L("Subtítulos") to listOfNotNull(t.codec, t.language?.takeIf { it.isNotBlank() }).joinToString(" · ")
                        else -> {}
                    }
                }
            } finally {
                media.release()
            }
        }
        return out
    }

    private fun bitrate(b: Int) = if (b > 0) I18n.L(" · {0} kb/s", b / 1000) else ""

    // --------------------------------------------------------- Temporizador

    fun setSleep(minutes: Int) {
        sleepJob?.cancel()
        if (minutes <= 0) { state.update { it.copy(sleepUntil = 0, sleepEndOfTrack = false) }; return }
        val until = System.currentTimeMillis() + minutes * 60_000L
        state.update { it.copy(sleepUntil = until, sleepEndOfTrack = false) }
        sleepJob = scope.launch {
            delay(minutes * 60_000L)
            pause()
            state.update { it.copy(sleepUntil = 0) }
        }
    }

    fun setSleepEndOfTrack() {
        sleepJob?.cancel()
        state.update { it.copy(sleepUntil = 0, sleepEndOfTrack = true) }
    }

    // ----------------------------------------------------------- Ecualizador

    val eqPresets: List<String> by lazy {
        runCatching { ensure(); (0 until MediaPlayer.Equalizer.getPresetCount()).map { MediaPlayer.Equalizer.getPresetName(it) } }.getOrDefault(emptyList())
    }
    val eqFrequencies: List<Float> by lazy {
        runCatching { ensure(); (0 until MediaPlayer.Equalizer.getBandCount()).map { MediaPlayer.Equalizer.getBandFrequency(it) } }.getOrDefault(emptyList())
    }

    fun setEqEnabled(on: Boolean) {
        var s = eq.value.copy(enabled = on)
        if (on && s.bands.isEmpty()) s = presetState(s.preset).copy(enabled = true)
        eq.value = s
        applyEq()
    }

    fun setEqPreset(index: Int) {
        eq.value = presetState(index).copy(enabled = true)
        applyEq()
    }

    fun setEqBand(band: Int, value: Float) {
        val b = eq.value.bands.toMutableList()
        if (band !in b.indices) return
        b[band] = value
        eq.value = eq.value.copy(bands = b, preset = -1)
        applyEq()
    }

    private fun presetState(index: Int): EqState = runCatching {
        ensure()
        val e = MediaPlayer.Equalizer.createFromPreset(index)
        EqState(true, index, e.preAmp, (0 until MediaPlayer.Equalizer.getBandCount()).map { e.getAmp(it) })
    }.getOrDefault(EqState())

    private fun applyEq(save: Boolean = true) {
        val s = eq.value
        if (save) Prefs.putString("eq", "${if (s.enabled) 1 else 0}|${s.preset}|${s.preAmp}|${s.bands.joinToString(",")}")
        val m = mp ?: return
        runCatching {
            if (!s.enabled || s.bands.isEmpty()) { m.setEqualizer(null); return }
            val e = MediaPlayer.Equalizer.create()
            e.preAmp = s.preAmp
            s.bands.forEachIndexed { i, v -> e.setAmp(i, v) }
            m.setEqualizer(e)
        }
    }

    // ------------------------------------------------------------- Audio focus

    private fun requestFocus() {
        if (hasFocus) return
        hasFocus = audioManager.requestAudioFocus(focusRequest) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    private fun abandonFocus() {
        if (!hasFocus) return
        runCatching { audioManager.abandonAudioFocusRequest(focusRequest) }
        hasFocus = false
    }
}
