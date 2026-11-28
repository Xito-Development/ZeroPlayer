package dev.xito.player.features

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import dev.xito.player.data.MediaEntry
import java.nio.ByteOrder

/** Decodifica un tramo de audio de un archivo o enlace a muestras mono de 16 bits a [targetRate] Hz. */
object AudioDecode {
    /** [startMs]: momento real del primer sample (el salto del decodificador no siempre es exacto). */
    class Pcm(val samples: ShortArray, val rate: Int, val startMs: Long = 0)

    fun decode(context: Context, e: MediaEntry, startMs: Long, lengthMs: Long, targetRate: Int = 16000, url: String? = null, timeoutMs: Long = 10_000): Pcm? {
        val ex = MediaExtractor()
        try {
            when {
                url != null -> ex.setDataSource(url)
                e.path != null && java.io.File(e.path).canRead() -> ex.setDataSource(e.path)
                e.uri.scheme == "content" || e.uri.scheme == "file" -> ex.setDataSource(context, e.uri, null)
                else -> ex.setDataSource(e.uri.toString())
            }
            val track = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true } ?: return null
            ex.selectTrack(track)
            val fmt = ex.getTrackFormat(track)
            ex.seekTo(startMs.coerceAtLeast(0) * 1000, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val codec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME)!!)
            codec.configure(fmt, null, null, 0)
            codec.start()
            var rate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            val out = ArrayList<Short>((targetRate * lengthMs / 1000).toInt() + 1024)
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var firstUs = -1L
            var acc = 0.0      // remuestreo simple por promedio
            var accN = 0
            var phase = 0.0
            val deadline = System.currentTimeMillis() + timeoutMs
            try {
                loop@ while (System.currentTimeMillis() < deadline) {
                    if (!inputDone) {
                        val i = codec.dequeueInputBuffer(10_000)
                        if (i >= 0) {
                            val n = ex.readSampleData(codec.getInputBuffer(i)!!, 0)
                            if (n < 0) { codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inputDone = true }
                            else { codec.queueInputBuffer(i, 0, n, ex.sampleTime, 0); ex.advance() }
                        }
                    }
                    val o = codec.dequeueOutputBuffer(info, 10_000)
                    if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        rate = codec.outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        channels = codec.outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    } else if (o >= 0) {
                        if (firstUs < 0) firstUs = info.presentationTimeUs
                        val shorts = codec.getOutputBuffer(o)!!.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                        val frames = info.size / 2 / channels
                        val step = rate.toDouble() / targetRate
                        for (f in 0 until frames) {
                            var sum = 0
                            for (ch in 0 until channels) sum += shorts.get(f * channels + ch)
                            acc += sum / channels; accN++
                            phase += 1.0
                            if (phase >= step) { phase -= step; out += (acc / accN).toInt().toShort(); acc = 0.0; accN = 0 }
                        }
                        codec.releaseOutputBuffer(o, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break@loop
                        if (info.presentationTimeUs - firstUs >= lengthMs * 1000) break@loop
                    }
                }
            } finally {
                runCatching { codec.stop() }; codec.release()
            }
            return if (out.size < targetRate / 2) null else Pcm(out.toShortArray(), targetRate, (firstUs / 1000).coerceAtLeast(0))
        } catch (t: Throwable) {
            return null
        } finally {
            ex.release()
        }
    }
}

/** Busca silencio al principio y al final de las canciones para poder saltarlo. */
object Silence {
    data class Bounds(val startMs: Long, val endMs: Long)
    private val cache = HashMap<String, Bounds>()

    /** Nivel (0..32767) por debajo del cual se considera silencio: unos −50 dB. */
    private const val THRESHOLD = 100

    fun analyze(context: Context, e: MediaEntry, duration: Long): Bounds? {
        cache[e.key]?.let { return it }
        if (duration < 60_000) return null
        val window = 25_000L
        val head = AudioDecode.decode(context, e, 0, window, 8000)
        val tail = AudioDecode.decode(context, e, duration - window, window, 8000)
        val block = 400 // 50 ms a 8 kHz
        fun loud(p: AudioDecode.Pcm, from: Int): Boolean {
            var peak = 0
            for (i in from until minOf(from + block, p.samples.size)) peak = maxOf(peak, kotlin.math.abs(p.samples[i].toInt()))
            return peak > THRESHOLD
        }
        var start = 0L
        head?.let { p ->
            var i = 0
            while (i < p.samples.size && !loud(p, i)) i += block
            start = i * 1000L / p.rate
        }
        var end = duration
        tail?.let { p ->
            var i = p.samples.size - block
            while (i > 0 && !loud(p, i)) i -= block
            val silentTail = (p.samples.size - i - block).coerceAtLeast(0) * 1000L / p.rate
            end = duration - silentTail
        }
        // Solo cuenta si el silencio dura más de 1,5 s.
        val b = Bounds(if (start > 1500) start - 200 else 0, if (duration - end > 1500) end + 300 else duration)
        cache[e.key] = b
        return b
    }
}
