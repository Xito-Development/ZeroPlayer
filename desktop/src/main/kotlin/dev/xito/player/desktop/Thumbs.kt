package dev.xito.player.desktop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import uk.co.caprica.vlcj.media.Media
import uk.co.caprica.vlcj.media.MediaEventAdapter
import uk.co.caprica.vlcj.media.MediaParsedStatus
import uk.co.caprica.vlcj.media.Meta
import uk.co.caprica.vlcj.media.ParseFlag
import uk.co.caprica.vlcj.player.base.MediaPlayer
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.BufferFormat
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.BufferFormatCallback
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.RenderCallback
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.format.RV32BufferFormat
import java.io.File
import java.net.URI
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Miniaturas de vídeo y carátulas de canciones, sacadas con VLC y guardadas en ~/.zeroplayer/thumbs. */
object Thumbs {
    private val dir = File(System.getProperty("user.home"), ".zeroplayer/thumbs").apply { mkdirs() }
    private val mem = ConcurrentHashMap<String, ImageBitmap>()
    private val missing = ConcurrentHashMap.newKeySet<String>()
    private val lock = Mutex() // de una en una, para no frenar la reproducción

    data class Tags(val title: String?, val artist: String?, val album: String?, val duration: Long, val art: String?)
    private val tags = ConcurrentHashMap<String, Tags>()

    private fun hash(s: String) = MessageDigest.getInstance("MD5").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
    private fun fileFor(item: Item) = File(dir, hash("v2|" + item.location + File(item.location).lastModified()) + ".jpg")

    fun cached(item: Item): ImageBitmap? = mem[item.key]

    /** Etiquetas del archivo (título, artista, álbum, duración y carátula). */
    suspend fun tagsOf(item: Item): Tags? = withContext(Dispatchers.IO) {
        tags[item.key]?.let { return@withContext it }
        if (!Engine.awaitReady()) return@withContext null
        val f = Engine.factoryOrNull ?: return@withContext null
        val media = runCatching { f.media().newMedia(item.location) }.getOrNull() ?: return@withContext null
        try {
            val done = CountDownLatch(1)
            media.events().addMediaEventListener(object : MediaEventAdapter() {
                override fun mediaParsedChanged(media: Media, newStatus: MediaParsedStatus) { done.countDown() }
            })
            media.parsing().parse(4000, ParseFlag.PARSE_LOCAL, ParseFlag.FETCH_LOCAL)
            done.await(5, TimeUnit.SECONDS)
            val m = media.meta()
            val fname = File(item.location).name
            // VLC pone el nombre del archivo como título cuando no hay etiquetas: eso no cuenta como título.
            fun clean(k: Meta) = m.get(k)?.trim()?.takeIf { it.isNotEmpty() && !it.contains('\\') && !it.contains('/') && it != fname && it != File(item.location).nameWithoutExtension }
            Tags(clean(Meta.TITLE), clean(Meta.ARTIST), clean(Meta.ALBUM), media.info().duration(), m.get(Meta.ARTWORK_URL)).also { tags[item.key] = it }
        } catch (_: Throwable) { null } finally { runCatching { media.release() } }
    }

    /** Miniatura del vídeo o carátula de la canción (o null si no tiene). */
    suspend fun load(item: Item): ImageBitmap? {
        mem[item.key]?.let { return it }
        if (item.remote || item.key in missing) return null
        val file = fileFor(item)
        if (file.exists()) return decode(file.readBytes())?.also { mem[item.key] = it }
        return lock.withLock {
            mem[item.key]?.let { return@withLock it }
            val bytes = withContext(Dispatchers.IO) { if (item.video) grabFrame(item) else artBytes(item) }
            if (bytes == null) { missing += item.key; return@withLock null }
            withContext(Dispatchers.IO) { runCatching { file.writeBytes(bytes) } }
            decode(bytes)?.also { mem[item.key] = it }
        }
    }

    private fun decode(b: ByteArray): ImageBitmap? = runCatching { Image.makeFromEncoded(b).toComposeImageBitmap() }.getOrNull()

    /** Carátula incrustada en la canción, reducida a 300 px. */
    private suspend fun artBytes(item: Item): ByteArray? {
        val url = tagsOf(item)?.art ?: return null
        return runCatching {
            val raw = if (url.startsWith("file:")) File(URI(url)).readBytes() else return null
            val img = Image.makeFromEncoded(raw)
            val s = 300f / maxOf(img.width, img.height)
            val w = (img.width * s).toInt().coerceAtLeast(1); val h = (img.height * s).toInt().coerceAtLeast(1)
            val surface = org.jetbrains.skia.Surface.makeRasterN32Premul(w, h)
            surface.canvas.drawImageRect(img, org.jetbrains.skia.Rect.makeWH(w.toFloat(), h.toFloat()))
            surface.makeImageSnapshot().encodeToData(EncodedImageFormat.JPEG, 86)?.bytes
        }.getOrNull()
    }

    /**
     * Un fotograma del vídeo a 360 px de ancho, con un reproductor oculto y sin sonido. Si sale negro o liso,
     * prueba otros momentos (uno al azar, siempre el mismo para ese vídeo) y se queda con el que tenga imagen.
     */
    private suspend fun grabFrame(item: Item): ByteArray? {
        if (!Engine.awaitReady()) return null
        val duration = tagsOf(item)?.duration ?: 0L
        if (duration <= 20_000) return grabAt(item, 2.0)?.first
        val rnd = kotlin.random.Random(item.key.hashCode())
        val spots = listOf(0.2, 0.12 + rnd.nextDouble() * 0.4, 0.35, 0.55)
        var best: Pair<ByteArray, Float>? = null
        for (p in spots) {
            val g = grabAt(item, duration * p / 1000) ?: continue
            if (best == null || g.second > best.second) best = g
            if (g.second >= 0.3f) break
        }
        return best?.first
    }

    /** Cómo se ve un fotograma BGRA: 0 si es negro o liso. */
    private fun score(bytes: ByteArray, w: Int, h: Int): Float {
        val n = 16; var sum = 0f; var sum2 = 0f
        for (y in 0 until n) for (x in 0 until n) {
            val i = (((y * (h - 1)) / (n - 1)) * w + (x * (w - 1)) / (n - 1)) * 4
            if (i + 2 >= bytes.size) continue
            val l = (0.114f * (bytes[i].toInt() and 0xFF) + 0.587f * (bytes[i + 1].toInt() and 0xFF) + 0.299f * (bytes[i + 2].toInt() and 0xFF)) / 255f
            sum += l; sum2 += l * l
        }
        val mean = sum / (n * n); val std = kotlin.math.sqrt((sum2 / (n * n) - mean * mean).coerceAtLeast(0f))
        return if (mean < 0.07f || std < 0.035f) 0f else mean.coerceAtMost(0.55f) + std * 1.5f
    }

    private fun grabAt(item: Item, startSec: Double): Pair<ByteArray, Float>? {
        val f = Engine.factoryOrNull ?: return null
        var outW = 0; var outH = 0
        var result: Pair<ByteArray, Float>? = null
        val got = CountDownLatch(1)
        val p = f.mediaPlayers().newEmbeddedMediaPlayer()
        try {
            var frames = 0
            p.videoSurface().set(f.videoSurfaces().newVideoSurface(object : BufferFormatCallback {
                override fun getBufferFormat(sourceWidth: Int, sourceHeight: Int): BufferFormat {
                    outW = 360; outH = ((360.0 * sourceHeight / sourceWidth).toInt() / 2 * 2).coerceAtLeast(2)
                    return RV32BufferFormat(outW, outH)
                }
                override fun allocatedBuffers(buffers: Array<out ByteBuffer>) {}
            }, object : RenderCallback {
                override fun display(mediaPlayer: MediaPlayer, nativeBuffers: Array<out ByteBuffer>, bufferFormat: BufferFormat) {
                    if (got.count == 0L || ++frames < 3) return // los primeros pueden salir grises
                    val b = nativeBuffers[0]; val bytes = ByteArray(outW * outH * 4)
                    b.rewind(); b.get(bytes, 0, minOf(bytes.size, b.remaining()))
                    result = runCatching {
                        val jpg = Image.makeRaster(ImageInfo(outW, outH, ColorType.BGRA_8888, ColorAlphaType.OPAQUE), bytes, outW * 4).encodeToData(EncodedImageFormat.JPEG, 82)?.bytes
                        jpg?.let { it to score(bytes, outW, outH) }
                    }.getOrNull()
                    got.countDown()
                }
            }, true))
            p.media().play(item.location, ":no-audio", ":start-time=$startSec", ":input-fast-seek", ":avcodec-hw=none")
            got.await(6, TimeUnit.SECONDS)
        } catch (_: Throwable) {
        } finally {
            runCatching { p.controls().stop(); p.release() }
        }
        return result
    }
}

/** Carga perezosa de la miniatura o carátula de un elemento (aparece con un fundido). */
@Composable
fun rememberThumb(item: Item): ImageBitmap? {
    var img by remember(item.key) { mutableStateOf(Thumbs.cached(item)) }
    LaunchedEffect(item.key) { if (img == null) img = Thumbs.load(item) }
    return img
}
