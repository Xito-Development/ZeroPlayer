package dev.xito.player.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.Size
import coil3.ImageLoader
import coil3.asImage
import coil3.decode.DataSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.ImageFetchResult
import coil3.key.Keyer
import coil3.request.Options
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import kotlin.random.Random

/** Miniatura de un vídeo del teléfono. */
data class VideoThumb(val key: String, val uri: Uri, val path: String?)

/**
 * Miniaturas de vídeo que no salen negras: si la del sistema (o el primer fotograma) es oscura o lisa,
 * se busca un momento al azar del vídeo (siempre el mismo para ese vídeo) que tenga imagen de verdad.
 * Se guardan en la caché para que la próxima vez salgan al momento.
 */
object VideoThumbs {
    private val sem = Semaphore(2)

    private fun cacheFile(context: Context, key: String): File {
        val h = MessageDigest.getInstance("SHA-1").digest(key.toByteArray()).joinToString("") { "%02x".format(it) }
        return File(context.cacheDir, "vthumb/$h.jpg")
    }

    /** Qué tal se ve: 0 = negra o lisa. Mira el brillo medio y el contraste en una rejilla de puntos. */
    fun score(b: Bitmap): Float {
        val n = 16
        var sum = 0f; var sum2 = 0f
        for (y in 0 until n) for (x in 0 until n) {
            val c = b.getPixel((x * (b.width - 1)) / (n - 1), (y * (b.height - 1)) / (n - 1))
            val l = (0.299f * ((c shr 16) and 0xFF) + 0.587f * ((c shr 8) and 0xFF) + 0.114f * (c and 0xFF)) / 255f
            sum += l; sum2 += l * l
        }
        val mean = sum / (n * n)
        val std = kotlin.math.sqrt((sum2 / (n * n) - mean * mean).coerceAtLeast(0f))
        if (mean < 0.07f || std < 0.035f) return 0f
        return mean.coerceAtMost(0.55f) + std * 1.5f
    }

    private const val GOOD = 0.3f

    suspend fun get(context: Context, t: VideoThumb): Bitmap? = withContext(Dispatchers.IO) {
        val file = cacheFile(context, t.key)
        if (file.exists()) BitmapFactory.decodeFile(file.absolutePath)?.let { return@withContext it }
        sem.withPermit {
            if (file.exists()) BitmapFactory.decodeFile(file.absolutePath)?.let { return@withPermit it }
            var best: Bitmap? = null
            var bestScore = -1f
            fun consider(b: Bitmap?): Boolean {
                if (b == null) return false
                val sc = runCatching { score(b) }.getOrDefault(0f)
                if (sc > bestScore) { best = b; bestScore = sc }
                return sc >= GOOD
            }
            // 1) La miniatura del sistema (rápida). Si vale, listo.
            if (Build.VERSION.SDK_INT >= 29 && t.uri.scheme == "content") {
                val sys = runCatching { context.contentResolver.loadThumbnail(t.uri, Size(512, 512), null) }.getOrNull()
                if (consider(sys)) return@withPermit save(file, best!!)
            }
            // 2) Fotogramas: uno al azar (siempre el mismo para este vídeo) y, si sale oscuro, otros.
            val r = MediaMetadataRetriever()
            try {
                if (t.uri.scheme == "content" || t.path == null) r.setDataSource(context, t.uri) else r.setDataSource(t.path)
                val dur = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                if (dur > 0) {
                    val rnd = Random(t.key.hashCode())
                    val spots = listOf(0.12 + rnd.nextDouble() * 0.38, 0.33, 0.22, 0.55, 0.08, 0.7)
                    for (p in spots) {
                        val us = (dur * p * 1000).toLong()
                        val f = runCatching {
                            if (Build.VERSION.SDK_INT >= 27) r.getScaledFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 512, 288)
                            else r.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.let { b -> Bitmap.createScaledBitmap(b, 512, (512f * b.height / b.width).toInt().coerceAtLeast(1), true) }
                        }.getOrNull()
                        if (consider(f)) break
                    }
                } else consider(runCatching { r.frameAtTime }.getOrNull())
            } catch (_: Throwable) {
            } finally { runCatching { r.release() } }
            best?.let { save(file, it) }
        }
    }

    private fun save(file: File, b: Bitmap): Bitmap {
        runCatching { file.parentFile?.mkdirs(); file.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 82, it) } }
        return b
    }

    class FetcherFactory(private val context: Context) : Fetcher.Factory<VideoThumb> {
        override fun create(data: VideoThumb, options: Options, imageLoader: ImageLoader): Fetcher = Fetcher {
            val b = get(context, data) ?: return@Fetcher null
            ImageFetchResult(b.asImage(), isSampled = true, dataSource = DataSource.DISK)
        }
    }

    class KeyerImpl : Keyer<VideoThumb> {
        override fun key(data: VideoThumb, options: Options): String = "vthumb2:" + data.key
    }
}
