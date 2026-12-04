package dev.xito.player.desktop

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import com.sun.jna.NativeLibrary
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.ImageInfo
import uk.co.caprica.vlcj.factory.MediaPlayerFactory
import uk.co.caprica.vlcj.factory.discovery.NativeDiscovery
import uk.co.caprica.vlcj.factory.discovery.strategy.NativeDiscoveryStrategy
import uk.co.caprica.vlcj.media.Meta
import uk.co.caprica.vlcj.player.base.MediaPlayer
import uk.co.caprica.vlcj.player.base.MediaPlayerEventAdapter
import uk.co.caprica.vlcj.player.embedded.EmbeddedMediaPlayer
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.BufferFormat
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.BufferFormatCallback
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.RenderCallback
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.format.RV32BufferFormat
import java.io.File
import java.nio.ByteBuffer

/** Motor de reproducción: libVLC (el mismo de VLC) a través de vlcj. El vídeo se dibuja dentro de la ventana de Compose. */
object Engine {
    data class State(
        val current: Item? = null,
        val title: String = "",
        val artist: String? = null,
        val playing: Boolean = false,
        val time: Long = 0,
        val length: Long = 0,
        val buffering: Boolean = false,
        val resolving: Boolean = false,
        val error: String? = null,
        val art: String? = null,
        val volume: Int = Settings.values.value.volume,
        val muted: Boolean = false,
        val rate: Float = 1f,
        val shuffle: Boolean = false,
        val repeat: Int = 0, // 0 no, 1 todo, 2 una
        val videoW: Int = 0,
        val videoH: Int = 0,
    ) { val isVideo get() = current?.video == true || videoW > 0 }

    data class Track(val id: Int, val name: String)

    val state = MutableStateFlow(State())
    val queue = MutableStateFlow<List<Item>>(emptyList())
    val notices = MutableSharedFlow<String>(extraBufferCapacity = 4)
    /** Sube cada vez que llega un fotograma nuevo (la vista de vídeo lo lee para volver a dibujar). */
    val frameTick = mutableStateOf(0L)
    /** El vídeo ya ha enseñado al menos un fotograma. */
    val hasFrame = mutableStateOf(false)
    /** Momento (System.nanoTime) en que llegó el último tiempo de VLC, para mover la barra con suavidad entre avisos. */
    @Volatile var timeStamp = 0L; private set
    var available = false; private set
    var initError: String? = null; private set

    private var factory: MediaPlayerFactory? = null
    private var player: EmbeddedMediaPlayer? = null
    private var index = 0
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var frameW = 0; private var frameH = 0
    // Tres imágenes que se turnan: VLC escribe en una mientras la ventana pinta otra (sin copias extra ni tirones).
    private val bitmaps = arrayOfNulls<org.jetbrains.skia.Bitmap>(3)
    @Volatile private var frontIndex = -1
    private val retired = ArrayList<org.jetbrains.skia.Bitmap>()
    private var writeIndex = 0
    /** Fotograma listo para pintar. */
    val front: org.jetbrains.skia.Bitmap? get() = frontIndex.takeIf { it >= 0 }?.let { bitmaps[it] }

    private val ready = kotlinx.coroutines.CompletableDeferred<Boolean>()
    /** Arranca VLC en segundo plano (cargar sus módulos tarda): la ventana sale al momento. */
    fun initAsync() { scope.launch(Dispatchers.IO) { init() } }
    suspend fun awaitReady(): Boolean = ready.await()
    val factoryOrNull: MediaPlayerFactory? get() = factory
    /** Lo que suena ahora (clave, dirección, opciones), para sacar el ritmo de la canción. */
    @Volatile var analysisSource: Triple<String, String, List<String>>? = null
    /** Jam (2.26): escuchando el Jam de otro, el que decide qué viene después es el anfitrión. */
    @Volatile var externalQueue = false
    @Volatile var jamRoute: ((String) -> Boolean)? = null

    @Synchronized
    fun init() {
        if (player != null || ready.isCompleted) return
        runCatching {
            // VLC viene dentro de la app (carpeta vlc). Si no está (al probar en otro sistema), se busca un VLC instalado.
            val bundled = resourcesDir?.resolve("vlc")?.takeIf { File(it, "libvlc.dll").exists() }
            val discovery = if (bundled != null) NativeDiscovery(object : NativeDiscoveryStrategy {
                override fun supported() = true
                override fun discover(): String = bundled.absolutePath
                override fun onFound(path: String): Boolean {
                    NativeLibrary.addSearchPath("libvlc", path); NativeLibrary.addSearchPath("libvlccore", path); return true
                }
                // En Windows, VLC encuentra la carpeta plugins junto a libvlc.dll por sí solo.
                override fun onSetPluginPath(path: String) = true
            }) else NativeDiscovery()
            val args = buildList {
                add("--no-video-title-show"); add("--quiet"); add("--no-snapshot-preview")
                add(if (Settings.values.value.hwDecoding) "--avcodec-hw=any" else "--avcodec-hw=none")
            }
            val f = MediaPlayerFactory(discovery, *args.toTypedArray())
            val p = f.mediaPlayers().newEmbeddedMediaPlayer()
            p.videoSurface().set(f.videoSurfaces().newVideoSurface(formatCallback, renderCallback, true))
            p.events().addMediaPlayerEventListener(events)
            p.audio().setVolume(state.value.volume)
            factory = f; player = p; available = true
            applyEqualizer(Settings.values.value.eq)
        }.onFailure { initError = it.message ?: it.javaClass.simpleName }
        ready.complete(available)
    }

    private val formatCallback = object : BufferFormatCallback {
        override fun getBufferFormat(sourceWidth: Int, sourceHeight: Int): BufferFormat {
            frameW = sourceWidth; frameH = sourceHeight
            frontIndex = -1
            val info = ImageInfo(sourceWidth, sourceHeight, ColorType.BGRA_8888, ColorAlphaType.OPAQUE)
            // Las imágenes del vídeo anterior se liberan en el siguiente cambio (no ahora: la ventana podría estar pintándolas).
            retired.forEach { runCatching { it.close() } }; retired.clear()
            bitmaps.filterNotNull().forEach { retired += it }
            for (i in bitmaps.indices) bitmaps[i] = org.jetbrains.skia.Bitmap().apply { allocPixels(info) }
            state.value = state.value.copy(videoW = sourceWidth, videoH = sourceHeight)
            return RV32BufferFormat(sourceWidth, sourceHeight)
        }
        override fun allocatedBuffers(buffers: Array<out ByteBuffer>) {}
    }

    private val renderCallback = object : RenderCallback {
        override fun display(mediaPlayer: MediaPlayer, nativeBuffers: Array<out ByteBuffer>, bufferFormat: BufferFormat) {
            val src = nativeBuffers[0]
            // Elige una imagen que no sea la que se está enseñando.
            var w = writeIndex
            if (w == frontIndex) w = (w + 1) % bitmaps.size
            val bmp = bitmaps[w] ?: return
            val pm = bmp.peekPixels() ?: return
            val size = frameW * frameH * 4
            // Copia directa de memoria de VLC a la imagen (una sola copia por fotograma).
            val dst = org.jetbrains.skia.impl.BufferUtil.getByteBufferFromPointer(pm.addr, size)
            src.rewind(); src.limit(minOf(size, src.capacity())); dst.put(src); src.clear()
            bmp.notifyPixelsChanged()
            frontIndex = w
            writeIndex = (w + 1) % bitmaps.size
            if (!hasFrame.value) hasFrame.value = true
            frameTick.value = frameTick.value + 1
        }
    }

    private val events = object : MediaPlayerEventAdapter() {
        override fun playing(mediaPlayer: MediaPlayer) { liveStartedAt = System.currentTimeMillis(); skips = 0; restored = false; state.value = state.value.copy(playing = true, buffering = false, error = null) ; readMeta(mediaPlayer); reapplyVolume(); scope.launch { kotlinx.coroutines.delay(600); reapplyVolume() } }
        // El volumen se vuelve a poner al empezar a sonar: VLC no lo aplica hasta que hay salida de audio, y a veces
        // arrancaba en silencio hasta tocar la barra del volumen (2.26).
        override fun audioDeviceChanged(mediaPlayer: MediaPlayer, audioDevice: String?) { reapplyVolume() }
        override fun muted(mediaPlayer: MediaPlayer, muted: Boolean) { if (muted != state.value.muted) reapplyVolume() }
        override fun volumeChanged(mediaPlayer: MediaPlayer, volume: Float) {
            if (volume < 0f || kotlin.math.abs(volume * 100f - state.value.volume) <= 2f || System.currentTimeMillis() - volumeFixAt < 400) return
            // Al arrancar (los primeros segundos) manda la barra; después, si lo cambias desde el mezclador de Windows, la barra lo sigue.
            if (System.currentTimeMillis() - liveStartedAt < 4000) reapplyVolume()
            else state.value = state.value.copy(volume = (volume * 100f).toInt().coerceIn(0, 150))
        }
        override fun paused(mediaPlayer: MediaPlayer) { state.value = state.value.copy(playing = false); savePosition() }
        override fun stopped(mediaPlayer: MediaPlayer) { state.value = state.value.copy(playing = false) }
        override fun timeChanged(mediaPlayer: MediaPlayer, newTime: Long) {
            timeStamp = System.nanoTime()
            state.value = state.value.copy(time = newTime)
            if (newTime - lastSavedAt > 10_000 || newTime < lastSavedAt) { lastSavedAt = newTime; savePosition(); saveSession() }
            maybePrefetch(newTime)
            // SponsorBlock: salta los tramos marcados de los vídeos de YouTube (una vez cada uno: si vuelves atrás, se respeta).
            segments.firstOrNull { newTime >= it.start && newTime < it.end - 600 && it.start !in skippedSegments }?.let { seg ->
                skippedSegments += seg.start
                mediaPlayer.submit { mediaPlayer.controls().setTime(seg.end) }
                notices.tryEmit(t("Saltado: ", "Skipped: ") + SponsorBlock.label(seg.category))
            }
        }
        override fun lengthChanged(mediaPlayer: MediaPlayer, newLength: Long) { state.value = state.value.copy(length = newLength) }
        override fun buffering(mediaPlayer: MediaPlayer, newCache: Float) { state.value = state.value.copy(buffering = newCache < 100f) }
        override fun finished(mediaPlayer: MediaPlayer) {
            state.value.current?.let { Settings.savePosition(it.key, 0) }
            mediaPlayer.submit { onFinished() }
        }
        override fun error(mediaPlayer: MediaPlayer) {
            val cur = state.value.current
            if (cur != null && cur.remote && Resolver.needsResolve(cur.location) && !combinedTried) {
                combinedTried = true; combined = true
                mediaPlayer.submit { load(index, keepCombined = true) }
                return
            }
            if (cur?.live == true) { mediaPlayer.submit { if (!tryNextSignal()) liveDown() }; return }
            if (cur != null && skipUnplayable(cur)) return
            state.value = state.value.copy(playing = false, buffering = false, error = t("No se puede reproducir este archivo", "This file can't be played"))
        }
    }

    // ---- Directo: otras señales del mismo canal y reconexión si se corta ----
    private var liveReconnects = 0
    @Volatile private var liveStartedAt = 0L

    private fun liveDown() { state.value = state.value.copy(playing = false, buffering = false, resolving = false, error = t("Este canal no emite ahora mismo. Algunos canales solo se ven desde España", "This channel isn't broadcasting right now. Some channels only work from Spain")) }

    /** Cambia a la siguiente señal del canal actual. Devuelve false si no quedan. */
    private fun tryNextSignal(): Boolean {
        val cur = queue.value.getOrNull(index) ?: return false
        if (!cur.live || cur.alts.isEmpty()) return false
        val next = cur.copy(location = cur.alts.first(), alts = cur.alts.drop(1))
        queue.value = queue.value.toMutableList().also { it[index] = next }
        load(index)
        return true
    }

    private fun readMeta(p: MediaPlayer) {
        runCatching {
            val m = p.media().meta()
            val loc = state.value.current?.location.orEmpty()
            val fname = loc.substringAfterLast('/').substringAfterLast('\\')
            val title = m.get(Meta.TITLE)?.takeIf { it.isNotBlank() && !it.contains('\\') && !it.contains('/') && it != fname && it != fname.substringBeforeLast('.') }
            val artist = m.get(Meta.ARTIST)?.takeIf { it.isNotBlank() }
            val art = m.get(Meta.ARTWORK_URL)?.takeIf { it.isNotBlank() }
            // En los canales en directo se quedan el nombre y el logo del canal (la radio a veces manda la canción: va como artista).
            state.value = if (state.value.current?.live == true) state.value.copy(artist = (title ?: artist) ?: state.value.artist)
                // Sin carátula en el archivo (las canciones de YouTube no la llevan) se queda la que ya había.
                else state.value.copy(title = title ?: state.value.title, artist = artist ?: state.value.artist, art = art ?: state.value.art)
        }
    }

    @Volatile private var lastSavedAt = 0L
    /** Tramos de SponsorBlock del vídeo que suena y los que ya se han saltado. */
    @Volatile private var segments: List<SponsorBlock.Segment> = emptyList()
    private val skippedSegments = java.util.Collections.synchronizedSet(HashSet<Long>())

    private fun savePosition() {
        val s = state.value; val c = s.current ?: return
        // Archivos del ordenador y vídeos de YouTube (no directos): se recuerda por dónde ibas.
        val yt = c.remote && !c.live && Resolver.isYoutube(c.location)
        if (!c.video || (c.remote && !yt) || s.length <= 60_000) return
        // Casi al final (créditos): ya cuenta como visto.
        if (s.time >= s.length - maxOf(15_000L, s.length / 20)) { if (!Settings.isDone(c.key)) Settings.markDone(c.key); return }
        if (Settings.values.value.resume && s.time > 5_000) Settings.savePosition(c.key, s.time, s.length)
    }

    private fun onFinished() {
        if (externalQueue) { state.value = state.value.copy(playing = false, time = 0); return }
        val cur = queue.value.getOrNull(index)
        if (cur != null && cur.video && !cur.remote) Settings.markDone(cur.key)
        if (cur?.live == true) {
            // Un directo no "acaba": si se corta, se vuelve a conectar (hasta 3 veces seguidas), luego otra señal.
            if (System.currentTimeMillis() - liveStartedAt > 60_000) liveReconnects = 0
            if (liveReconnects < 3) { liveReconnects++; load(index); return }
            liveReconnects = 0
            if (!tryNextSignal()) liveDown()
            return
        }
        when {
            state.value.repeat == 2 -> load(index)
            index < queue.value.lastIndex -> load(index + 1)
            state.value.repeat == 1 && queue.value.isNotEmpty() -> load(0)
            // YouTube Music: al acabar la cola sigue con canciones parecidas (radio), como en la app.
            YtMusic.idOf(cur) != null -> radioAfter(cur!!)
            else -> { state.value = state.value.copy(playing = false, time = 0) }
        }
    }

    /**
     * Cola de un artista: si pones algo desde la página de un artista, al acabarse sigue SOLO con canciones suyas
     * (la radio mete a otros artistas).
     */
    @Volatile private var artistName: String? = null
    @Volatile private var artistId: String? = null
    @Volatile private var artistPool: List<YtMusic.Track> = emptyList()

    fun playArtist(name: String, songs: List<YtMusic.Track>, start: Int, id: String? = null) {
        if (songs.isEmpty()) return
        playQueue(songs.map { it.item() }, start)
        artistName = name; artistId = id; artistPool = songs
    }

    /** Han llegado más canciones del artista (la lista completa tarda un poco más que su página). */
    fun artistSongsLoaded(name: String, songs: List<YtMusic.Track>) {
        if (artistName == name) artistPool = (artistPool + songs).distinctBy { it.id }
    }

    private suspend fun artistBatch(name: String, limit: Int): List<Item> {
        val q = queue.value
        val inQueue = q.mapNotNullTo(HashSet()) { YtMusic.idOf(it) }
        var fresh = artistPool.filter { it.id !in inQueue }
        if (fresh.size < limit) {
            val more = runCatching { YtMusic.artistSearch(name, id = artistId) }.getOrDefault(emptyList())
            if (artistName == name) artistPool = (artistPool + more).distinctBy { it.id }
            fresh = artistPool.filter { it.id !in inQueue }
        }
        if (fresh.isEmpty()) {
            val last = q.takeLast(minOf(20, artistPool.size / 2)).mapNotNullTo(HashSet()) { YtMusic.idOf(it) }
            fresh = artistPool.filter { it.id !in last }
        }
        return fresh.shuffled().take(limit).map { it.item() }
    }

    /** YouTube Music: al acabar la cola sigue con canciones parecidas (radio), como en la app. */
    private fun radioAfter(cur: Item) {
        val id = YtMusic.idOf(cur) ?: return
        artistName?.let { name ->
            scope.launch {
                val more = artistBatch(name, 20)
                if (more.isNotEmpty() && state.value.current == cur) { queue.value = queue.value + more; load(index + 1) }
                else if (state.value.current == cur) state.value = state.value.copy(playing = false, time = 0)
            }
            return
        }
        scope.launch {
            // Radio de esta y de otra reciente de la cola, sin repetidas ni otras versiones, repartiendo artistas.
            val q = queue.value
            val other = q.mapNotNull { YtMusic.idOf(it) }.filter { it != id }.takeLast(8).randomOrNull()
            val lists = listOfNotNull(id, other).map { s -> async { runCatching { YtMusic.radio(s) }.getOrDefault(emptyList()).filter { it.id != s } } }.map { it.await() }
            val more = QueueBrain.radioBatch(lists, q.mapNotNullTo(HashSet()) { YtMusic.idOf(it) }, q.mapTo(HashSet()) { QueueBrain.songKey(it.title, it.artist.orEmpty()) },
                emptySet(), q.takeLast(2).map { QueueBrain.mainArtist(it.artist.orEmpty()) }, limit = 20).map { it.item() }
            if (more.isNotEmpty() && state.value.current == cur) { queue.value = queue.value + more; load(index + 1) }
            else if (state.value.current == cur) state.value = state.value.copy(playing = false, time = 0)
        }
    }

    /** Añade canciones al final de la cola (sin repetir). */
    fun enqueue(items: List<Item>) {
        val have = queue.value.map { it.location }.toSet()
        queue.value = queue.value + items.filter { it.location !in have }
    }

    // ---------------------------------------------------------------- Editar la cola (2.26)

    /** Quita la canción [i] de la cola (la que suena no se quita). Devuelve la quitada (para «Deshacer»). */
    fun removeAt(i: Int): Item? {
        val q = queue.value
        if (i !in q.indices || i == index) return null
        val it = q[i]
        queue.value = q.toMutableList().apply { removeAt(i) }
        if (i < index) index--
        saveSession()
        return it
    }

    /** Vuelve a poner una canción quitada en su sitio. */
    fun restoreAt(i: Int, item: Item) {
        val q = queue.value.toMutableList()
        val at = i.coerceIn(0, q.size)
        q.add(at, item); queue.value = q
        if (at <= index) index++
        saveSession()
    }

    /** Mueve la canción [from] a la posición [to] (la que suena sigue sonando). */
    fun move(from: Int, to: Int) {
        val q = queue.value.toMutableList()
        if (from !in q.indices || to !in q.indices || from == to) return
        val cur = q.getOrNull(index)
        val it = q.removeAt(from); q.add(to, it)
        queue.value = q
        index = when {
            from == index -> to
            cur != null -> q.indexOf(cur).takeIf { i -> i >= 0 } ?: index
            else -> index
        }
        saveSession()
    }

    /** Pone la canción [i] justo después de la que suena. */
    fun moveNext(i: Int) { if (i > index) move(i, index + 1) else if (i < index) move(i, index) }

    /** Quita todo lo que viene después de la que suena. */
    fun clearUpcoming() {
        val q = queue.value
        if (index + 1 >= q.size) return
        queue.value = q.subList(0, index + 1).toList()
        saveSession()
    }

    /** Pone una canción justo después de la que suena. */
    fun playNext(item: Item) {
        if (queue.value.isEmpty()) { playQueue(listOf(item), 0); return }
        val q = queue.value.toMutableList()
        q.add((index + 1).coerceAtMost(q.size), item); queue.value = q
    }

    /** Lo que se quedó a la espera al pasar de música a vídeo (o al revés), para volver con un clic. */
    data class Parked(val queue: List<Item>, val index: Int, val time: Long, val video: Boolean) { val current get() = queue.getOrNull(index) }
    val parked = MutableStateFlow<Parked?>(null)
    @Volatile private var startAt = 0L

    /** Cambia entre la sesión actual y la guardada (vídeo ⇄ música), cada una donde se quedó. */
    fun swapSession() {
        val p = parked.value ?: return
        val cur = state.value.current
        savePosition()
        parked.value = cur?.let { Parked(queue.value, index, state.value.time, it.video) }
        queue.value = p.queue
        startAt = if (p.current?.live == true) 0 else p.time
        load(p.index)
    }

    /** Cierra lo que suena y vuelve lo guardado. */
    fun closeCurrent() {
        val p = parked.value ?: run { stop(); return }
        savePosition()
        parked.value = null
        queue.value = p.queue
        startAt = if (p.current?.live == true) 0 else p.time
        load(p.index)
    }

    fun playQueue(items: List<Item>, start: Int, keepArtist: Boolean = false) {
        if (items.isEmpty()) return
        if (!keepArtist) { artistName = null; artistPool = emptyList() }
        if (!ready.isCompleted) { state.value = state.value.copy(buffering = true, title = items[start].title, current = items[start]); scope.launch { awaitReady(); kotlinx.coroutines.withContext(Dispatchers.Main) { playQueue(items, start, keepArtist = true) } }; initAsync(); return }
        // Música sonando y abres un vídeo (o al revés): lo de antes se guarda para volver luego.
        state.value.current?.let { cur -> if (cur.video != items[start.coerceIn(0, items.lastIndex)].video) parked.value = Parked(queue.value, index, state.value.time, cur.video) }
        val list = if (state.value.shuffle) items.toMutableList().also { val first = it.removeAt(start); it.shuffle(); it.add(0, first) } else items
        queue.value = list
        load(if (state.value.shuffle) 0 else start)
    }

    /** Enlace abierto con vídeo y audio separados: si VLC no puede, se reintenta pidiendo uno solo con todo. */
    private var combinedTried = false
    private var combined = false

    /** Volver a intentarlo tras un error. */
    fun retry() { combinedTried = false; combined = false; load(index) }

    private fun load(i: Int, keepCombined: Boolean = false) {
        if (!keepCombined) { combined = false; combinedTried = false }
        val p = player ?: run { state.value = state.value.copy(error = t("No se encontró VLC: ", "VLC not found: ") + (initError ?: "")); return }
        val item = queue.value.getOrNull(i) ?: return
        index = i
        savePosition()
        hasFrame.value = false; frontIndex = -1
        // Un canal en directo con emisión directa (m3u8, mp3…) se abre tal cual; si es de YouTube/Twitch, pasa por yt-dlp.
        val resolve = item.remote && Resolver.needsResolve(item.location) && !(item.live && !Resolver.isWebVideo(item.location))
        state.value = state.value.copy(current = item, title = item.title, artist = item.artist, time = 0, length = 0, error = null, art = item.art, videoW = 0, videoH = 0, resolving = resolve)
        segments = emptyList(); skippedSegments.clear()
        if (resolve) {
            val forcedStart = startAt; startAt = 0
            scope.launch {
                val pre = if (combined) null else prefetched.remove(item.key)?.takeIf { System.currentTimeMillis() - it.second < 20 * 60_000 }?.first
                runCatching { pre ?: Resolver.resolve(item.location, combined) }.onSuccess { s ->
                    if (state.value.current != item) return@onSuccess
                    // Si ya sabíamos el título y el artista (YouTube Music, búsqueda…), se quedan esos.
                    val known = item.title != item.location
                    state.value = if (item.live) state.value.copy(resolving = false) else state.value.copy(resolving = false, title = if (known) item.title else s.title, artist = item.artist ?: s.uploader)
                    val ytId = if (!item.live && item.video && Resolver.isYoutube(item.location)) Regex("""(?:v=|youtu\.be/|shorts/|live/)([\w-]{11})""").find(item.location)?.groupValues?.get(1) else null
                    ytId?.let { YouTubeHistory.add(Resolver.YtVideo(it, s.title, s.uploader.orEmpty(), 0, false)) }
                    // SponsorBlock (vídeos y canciones de YouTube; los directos no tienen tramos).
                    val sbId = if (!item.live && Resolver.isYoutube(item.location)) Regex("""(?:v=|youtu\.be/|shorts/)([\w-]{11})""").find(item.location)?.groupValues?.get(1) else null
                    val cfg = Settings.values.value
                    if (sbId != null && cfg.sponsorBlock) scope.launch {
                        val segs = SponsorBlock.segments(sbId, cfg.sbCategories)
                        if (state.value.current == item) segments = segs
                    }
                    // YouTube: sigue donde lo dejaste.
                    val ytResume = if (forcedStart > 0 && !item.live) forcedStart else if (ytId != null && Settings.values.value.resume) Settings.position(item.key) else 0L
                    if (ytResume > 0) notices.tryEmit(t("Continuando donde lo dejaste", "Resuming where you left off"))
                    val opts = buildList {
                        add(":network-caching=${if (item.video) 2000 else 1000}")
                        if (ytResume > 0) add(":start-time=${ytResume / 1000.0}")
                        saverMaxHeight()?.let { h -> add(":adaptive-maxheight=$h"); add(":adaptive-maxwidth=${h * 16 / 9}") }
                        s.headers["User-Agent"]?.let { add(":http-user-agent=$it") }
                        s.headers["Referer"]?.let { add(":http-referrer=$it") }
                        s.audio?.let { add(":input-slave=$it") }
                    }
                    p.submit { p.media().play(s.video, *opts.toTypedArray()); p.controls().setRate(state.value.rate) }
                    // Ritmo de la canción para la barra (solo música; el audio se vuelve a pedir aparte).
                    if (!item.live && !item.video) analysisSource = Triple(item.key, s.audio ?: s.video, opts.filter { it.startsWith(":http-") })
                }.onFailure { e ->
                    if (state.value.current != item) return@onFailure
                    if (item.live) { p.submit { if (!tryNextSignal()) state.value = state.value.copy(resolving = false, error = (e.message ?: "").take(200).ifBlank { t("Este canal no emite ahora mismo", "This channel isn't broadcasting right now") }) }; return@onFailure }
                    if (skipUnplayable(item)) return@onFailure
                    state.value = state.value.copy(resolving = false, error = t("No se pudo abrir el enlace", "Couldn't open the link") + "\n" + (e.message ?: "").take(200))
                }
            }
            return
        }
        val forced = startAt; startAt = 0
        val resume = if (forced > 0) forced else if (item.video && Settings.values.value.resume) Settings.position(item.key) else 0L
        val opts = buildList {
            if (resume > 0) add(":start-time=${resume / 1000.0}")
            if (item.remote) add(":network-caching=2000")
            // Canales de la lista mundial que piden cabeceras para abrirse.
            if (item.live) LiveTv.headersFor(item.location).let { h -> h["User-Agent"]?.let { add(":http-user-agent=$it") }; h["Referer"]?.let { add(":http-referrer=$it") } }
            // Ahorro de datos: los directos y emisiones adaptables no pasan de la calidad elegida.
            if (item.remote) saverMaxHeight()?.let { h -> add(":adaptive-maxheight=$h"); add(":adaptive-maxwidth=${h * 16 / 9}") }
        }
        p.submit { p.media().play(item.location, *opts.toTypedArray()); p.controls().setRate(state.value.rate) }
        if (!item.live && !item.video) analysisSource = Triple(item.key, item.location, emptyList())
        if (resume > 0) notices.tryEmit(t("Continuando donde lo dejaste", "Resuming where you left off"))
    }

    /** Posición estimada ahora mismo (0..1), contando el tiempo pasado desde el último aviso de VLC. */
    fun smoothProgress(): Float {
        val s = state.value
        if (s.length <= 0) return 0f
        var t = s.time
        if (s.playing && timeStamp > 0) t += (((System.nanoTime() - timeStamp) / 1_000_000) * s.rate).toLong().coerceIn(0, 1500)
        return (t.toFloat() / s.length).coerceIn(0f, 1f)
    }

    fun toggle() {
        if (restored && state.value.current != null) { restored = false; startAt = state.value.time; if (!ready.isCompleted) { scope.launch { awaitReady(); load(index) } } else load(index); return }
        val p = player ?: return; if (state.value.current == null) return; p.submit { if (p.status().isPlaying) p.controls().pause() else p.controls().play() } }
    fun pause() { val p = player ?: return; p.submit { if (p.status().isPlaying) p.controls().pause() } }
    /** Salta a un porcentaje del vídeo (teclas 0 a 9). */
    fun seekPercent(pc: Int) { val l = state.value.length; if (l > 0) seekTo(l * pc / 100) }
    fun seekTo(ms: Long) { val p = player ?: return; state.value = state.value.copy(time = ms); p.submit { p.controls().setTime(ms.coerceAtLeast(0)) } }
    fun seekBy(ms: Long) = seekTo((state.value.time + ms).coerceIn(0, state.value.length.coerceAtLeast(0)))
    // En directo, después del último canal viene el primero (como en la tele).
    fun next() {
        if (jamRoute?.invoke("next") == true) return
        restored = false
        val cur = queue.value.getOrNull(index)
        if (index < queue.value.lastIndex) load(index + 1)
        else if (state.value.repeat == 1 || cur?.live == true) load(0)
        else if (cur != null && YtMusic.idOf(cur) != null) radioAfter(cur)
    }
    fun previous() {
        if (jamRoute?.invoke("prev") == true) return
        restored = false
        // En directo, "anterior" es el canal anterior.
        if (queue.value.getOrNull(index)?.live == true) { if (index > 0) load(index - 1) else load(queue.value.lastIndex); return }
        if (state.value.time > 4000 || index == 0) seekTo(0) else load(index - 1)
    }
    fun jumpTo(i: Int) = load(i)
    @Volatile private var volumeFixAt = 0L
    /** Pone en VLC el volumen y el silencio que se ven en la barra (si VLC se ha quedado con otros). */
    private fun reapplyVolume() {
        val p = player ?: return
        volumeFixAt = System.currentTimeMillis()
        p.submit { runCatching { p.audio().setVolume(state.value.volume); p.audio().isMute = state.value.muted } }
    }

    private var volumeSave: kotlinx.coroutines.Job? = null
    fun setVolume(v: Int) {
        val vol = v.coerceIn(0, 150); state.value = state.value.copy(volume = vol, muted = false); player?.audio()?.setVolume(vol)
        // Se guarda al soltar (medio segundo después), no en cada movimiento: escribir en el registro a cada paso daba tirones.
        volumeSave?.cancel(); volumeSave = scope.launch { kotlinx.coroutines.delay(500); Settings.update { it.copy(volume = vol.coerceAtMost(100)) } }
    }
    fun toggleMute() { val m = !state.value.muted; state.value = state.value.copy(muted = m); player?.audio()?.isMute = m }
    fun setRate(r: Float) { state.value = state.value.copy(rate = r); player?.let { p -> p.submit { p.controls().setRate(r) } } }
    fun toggleShuffle() { state.value = state.value.copy(shuffle = !state.value.shuffle) }
    fun cycleRepeat() { state.value = state.value.copy(repeat = (state.value.repeat + 1) % 3) }
    fun stop() { parked.value = null; savePosition(); player?.let { p -> p.submit { p.controls().stop() } }; state.value = State(volume = state.value.volume); hasFrame.value = false; frontIndex = -1; queue.value = emptyList() }

    fun audioTracks(): List<Track> = player?.audio()?.trackDescriptions()?.map { Track(it.id(), it.description()) }.orEmpty()
    fun subtitleTracks(): List<Track> = player?.subpictures()?.trackDescriptions()?.map { Track(it.id(), it.description()) }.orEmpty()
    fun audioTrack(): Int = player?.audio()?.track() ?: -1
    fun subtitleTrack(): Int = player?.subpictures()?.track() ?: -1
    fun setAudioTrack(id: Int) { player?.audio()?.setTrack(id) }
    fun setSubtitleTrack(id: Int) { player?.subpictures()?.setTrack(id) }
    fun addSubtitle(file: File) { player?.subpictures()?.setSubTitleFile(file) }

    // ---- Ecualizador (los preajustes de VLC) ----
    private val eqNames = mapOf(
        "Flat" to "Plano", "Classical" to "Clásica", "Club" to "Club", "Dance" to "Dance", "Full bass" to "Graves potentes",
        "Full bass and treble" to "Graves y agudos", "Full treble" to "Agudos potentes", "Headphones" to "Auriculares", "Large Hall" to "Sala grande",
        "Live" to "En directo", "Party" to "Fiesta", "Pop" to "Pop", "Reggae" to "Reggae", "Rock" to "Rock", "Ska" to "Ska", "Soft" to "Suave",
        "Soft rock" to "Rock suave", "Techno" to "Techno",
    )
    /** Nombres de los preajustes, en el orden de VLC. */
    fun equalizerPresets(): List<String> = runCatching { factory?.equalizer()?.presets().orEmpty() }.getOrDefault(emptyList()).map { if (isSpanish) eqNames[it] ?: it else it }
    fun applyEqualizer(preset: Int) {
        val f = factory ?: return; val p = player ?: return
        runCatching {
            if (preset < 0) p.audio().setEqualizer(null)
            else f.equalizer().presets().getOrNull(preset)?.let { p.audio().setEqualizer(f.equalizer().newEqualizer(it)) }
        }
    }
    fun setEqualizer(preset: Int) { Settings.update { it.copy(eq = preset) }; applyEqualizer(preset) }

    // ---- Captura del fotograma actual ----
    /** Guarda el fotograma que se ve ahora en Imágenes\ZeroPlayer. Devuelve el archivo. */
    fun snapshot(): File? = runCatching {
        val bmp = front ?: return null
        val data = org.jetbrains.skia.Image.makeFromBitmap(bmp).use { it.encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG) } ?: return null
        val dir = File(KnownDirs.pictures(), "ZeroPlayer").apply { mkdirs() }
        val base = state.value.title.replace(Regex("[\\\\/:*?\"<>|]"), "").trim().take(60).ifBlank { "ZeroPlayer" }
        val stamp = formatTime(state.value.time).replace(':', '.')
        var f = File(dir, "$base $stamp.png"); var n = 2
        while (f.exists()) { f = File(dir, "$base $stamp ($n).png"); n++ }
        f.writeBytes(data.bytes)
        notices.tryEmit(t("Captura guardada en Imágenes\\ZeroPlayer", "Screenshot saved to Pictures\\ZeroPlayer"))
        f
    }.getOrNull()

    /** ¿Hay algo cargado? (para las teclas multimedia) */
    val hasMedia get() = state.value.current != null

    // ---------------------------------------------------------------- 2.26: Jam, siguiente preparada, saltar las que fallan, sesión

    /** Pone [items] empezando por [start] en el momento [at] (lo que llega de otro dispositivo o del Jam). */
    fun playAt(items: List<Item>, start: Int, at: Long) {
        if (items.isEmpty()) return
        restored = false
        startAt = at.coerceAtLeast(0)
        val wasShuffle = state.value.shuffle
        if (wasShuffle) state.value = state.value.copy(shuffle = false)
        playQueue(items, start.coerceIn(0, items.lastIndex))
    }

    /** Mete [item] en la posición [at] de la cola (Jam: las de los invitados van en orden de llegada). */
    fun insertAt(at: Int, item: Item) {
        if (queue.value.isEmpty()) { playQueue(listOf(item), 0); return }
        val q = queue.value.toMutableList()
        q.add(at.coerceIn(index + 1, q.size), item); queue.value = q
    }
    val currentIndex: Int get() = index

    /** La siguiente canción de YouTube se prepara antes de que acabe esta: al cambiar casi no hay silencio. */
    private val prefetched = java.util.concurrent.ConcurrentHashMap<String, Pair<Resolver.Stream, Long>>()
    @Volatile private var prefetchFor = ""
    private fun maybePrefetch(t: Long) {
        val s = state.value
        val cur = s.current ?: return
        if (cur.video || cur.live || externalQueue || s.length <= 0 || s.length - t > 35_000 || t < 3_000) return
        val next = queue.value.getOrNull(index + 1) ?: return
        if (!next.remote || next.live || next.video || !Resolver.needsResolve(next.location)) return
        if (prefetchFor == next.key) return
        prefetchFor = next.key
        if (prefetched.size > 6) prefetched.clear()
        scope.launch { runCatching { Resolver.resolve(next.location) }.onSuccess { prefetched[next.key] = it to System.currentTimeMillis() } }
    }

    /** Una canción de internet que no se puede abrir: se pasa a la siguiente (hasta 3 seguidas) en vez de pararse. */
    @Volatile private var skips = 0
    private fun skipUnplayable(item: Item): Boolean {
        if (item.video || item.live || !item.remote || externalQueue || skips >= 3 || index >= queue.value.lastIndex) return false
        skips++
        notices.tryEmit(t("No se pudo reproducir «{0}»: pasando a la siguiente", "Couldn't play \"{0}\": skipping to the next one").replace("{0}", item.title.take(60)))
        val p = player ?: return false
        p.submit { if (state.value.current == item) load(index + 1) }
        return true
    }

    /** La cola de música se recuerda al cerrar y vuelve (en pausa) al abrir la app. */
    private val sessionFile by lazy { java.io.File(System.getenv("APPDATA") ?: System.getProperty("user.home"), "ZeroPlayer/session.json").apply { parentFile.mkdirs() } }
    @Volatile private var restored = false
    private fun itemJson(i: Item) = org.json.JSONObject().put("l", i.location).put("t", i.title).put("a", i.artist ?: "").put("v", i.video).put("r", i.remote)
        .put("live", i.live).put("art", i.art ?: "").put("alts", org.json.JSONArray(i.alts))
    private fun itemOf(o: org.json.JSONObject): Item? {
        val l = o.optString("l").ifBlank { return null }
        if (!o.optBoolean("r") && !java.io.File(l).exists()) return null
        if (o.optBoolean("r") && !Resolver.isSafeWebUrl(l)) return null
        val alts = o.optJSONArray("alts")?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()
        return Item(l, o.optString("t"), o.optString("a").ifBlank { null }, o.optBoolean("v"), o.optBoolean("r"), live = o.optBoolean("live"), art = o.optString("art").ifBlank { null }, alts = alts)
    }
    fun saveSession() {
        val s = state.value
        val cur = s.current ?: return
        if (cur.video || cur.live || externalQueue || restored) return
        val q = queue.value
        val from = (index - 50).coerceAtLeast(0)
        val o = org.json.JSONObject().put("q", org.json.JSONArray(q.subList(from, (index + 300).coerceAtMost(q.size)).map { itemJson(it) }))
            .put("i", index - from).put("t", s.time).put("len", s.length)
        runCatching { sessionFile.writeText(o.toString()) }
    }
    fun restoreSession() {
        if (state.value.current != null) return
        runCatching {
            val o = org.json.JSONObject(sessionFile.readText())
            val a = o.getJSONArray("q")
            val raw = (0 until a.length()).map { a.getJSONObject(it) }
            val i0 = o.optInt("i")
            val items = ArrayList<Item>(); var i = 0
            raw.forEachIndexed { k, j -> itemOf(j)?.let { if (k == i0) i = items.size; items += it } }
            val cur = items.getOrNull(i) ?: return
            queue.value = items; index = i; restored = true
            state.value = state.value.copy(current = cur, title = cur.title, artist = cur.artist, art = cur.art, time = o.optLong("t"), length = o.optLong("len"), playing = false)
        }
    }

    fun release() { savePosition(); saveSession(); runCatching { player?.release(); factory?.release() } }
}
