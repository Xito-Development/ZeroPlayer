package dev.xito.player.features

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import dev.xito.player.data.MediaEntry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.nio.ByteOrder
import kotlin.coroutines.coroutineContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 2.23 · El ritmo sacado de la propia canción (sin micrófono): se decodifica el audio en segundo plano, a 8 kHz, y se
 * guarda cada 20 ms el espectro, la fuerza de los graves y un trocito de la onda; los golpes (bombo) se marcan donde los
 * graves suben de golpe por encima de su media. La barra de progreso lo lee según la posición de la canción.
 *
 * Los archivos del móvil se analizan siempre; las canciones de internet solo si no está activo el ahorro de datos
 * (hay que bajar el audio otra vez, unos 3–4 MB por canción).
 */
object BeatMap {
    const val HOP_MS = 20
    const val BANDS = 16
    private const val RATE = 8000
    private const val HOP = RATE * HOP_MS / 1000      // 160 muestras
    private const val N = 512                         // ventana de la FFT
    private const val WAVE_RATE = 2000                // onda guardada (para el osciloscopio)

    class Map(val key: String, val frames: Int, val bands: FloatArray, val bass: FloatArray, val kicks: LongArray, val wave: ShortArray, val peak: Int) {
        fun band(frame: Int, b: Int) = bands[frame.coerceIn(0, frames - 1) * BANDS + b]
        /** Últimos golpes antes de [posMs] (el más reciente primero). */
        fun kicksBefore(posMs: Long, out: LongArray): Int {
            var i = java.util.Arrays.binarySearch(kicks, posMs).let { if (it < 0) -it - 2 else it }
            var n = 0
            while (i >= 0 && n < out.size) { out[n++] = kicks[i--] }
            return n
        }
    }

    val current = MutableStateFlow<Map?>(null)
    private val cache = LinkedHashMap<String, Map>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null
    private var jobKey: String? = null
    private val failed = HashSet<String>()

    /** Pide el mapa de [e] (si no está ya o analizándose). */
    @Synchronized
    fun request(context: Context, e: MediaEntry) {
        val key = e.key
        cache[key]?.let { current.value = it; return }
        if (current.value?.key != key) current.value = null
        if (jobKey == key && job?.isActive == true) return
        if (key in failed || e.live) return
        var headers: kotlin.collections.Map<String, String> = emptyMap()
        val url: String? = if (e.isNetwork) {
            if (DataSaver.active()) return
            // Hay que esperar a que la canción esté resuelta (la dirección del audio de ESTA canción, no de la anterior);
            // antes se probaba con el enlace de la página, fallaba y no se volvía a intentar nunca.
            val s = dev.xito.player.playback.Player.currentStream ?: return
            if (dev.xito.player.playback.Player.state.value.current?.key != key) return
            if (s.youtubeId != null && e.remoteId != null && s.youtubeId != e.remoteId) return
            headers = s.headers
            (s.audioUrl ?: s.videoUrl)?.takeUnless { Hls.looksLike(it) } ?: return
        } else null
        job?.cancel()
        jobKey = key
        val app = context.applicationContext
        job = scope.launch {
            val m = runCatching { analyze(app, e, url, headers) }.getOrNull()
            synchronized(this@BeatMap) {
                if (m == null) { failed += key; return@launch }
                cache[key] = m
                while (cache.size > 4) cache.remove(cache.keys.first())
                if (jobKey == key) current.value = m
            }
        }
    }

    private suspend fun analyze(context: Context, e: MediaEntry, url: String?, headers: kotlin.collections.Map<String, String>): Map? {
        val ex = MediaExtractor()
        try {
            when {
                url != null -> ex.setDataSource(url, headers)
                e.path != null && java.io.File(e.path).canRead() -> ex.setDataSource(e.path)
                else -> ex.setDataSource(context, e.uri, null)
            }
            val track = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true } ?: return null
            ex.selectTrack(track)
            val fmt = ex.getTrackFormat(track)
            val durUs = runCatching { fmt.getLong(MediaFormat.KEY_DURATION) }.getOrDefault(e.duration * 1000)
            if (durUs > 20L * 60 * 1_000_000) return null // más de 20 min: no merece la pena
            val codec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME)!!)
            codec.configure(fmt, null, null, 0); codec.start()
            var rate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            val estFrames = ((durUs / 1000) / HOP_MS + 64).toInt().coerceAtLeast(64)
            var bands = FloatArray(estFrames * BANDS)
            var bass = FloatArray(estFrames)
            var wave = ShortArray(((durUs / 1_000_000) + 2).toInt() * WAVE_RATE)
            var waveN = 0
            var peak = 1
            val ring = FloatArray(N); var ringPos = 0; var sinceHop = 0
            var frames = 0
            val win = FloatArray(N) { (0.5 - 0.5 * cos(2 * PI * it / (N - 1))).toFloat() }
            val re = FloatArray(N); val im = FloatArray(N)
            // Límites de las bandas (escala logarítmica de 40 Hz a 4 kHz) en índices de la FFT.
            val edges = IntArray(BANDS + 1) { b -> ((40.0 * Math.pow(100.0, b / BANDS.toDouble())) * N / RATE).toInt().coerceIn(1, N / 2) }
            for (b in 1..BANDS) if (edges[b] <= edges[b - 1]) edges[b] = edges[b - 1] + 1
            var acc = 0.0; var accN = 0; var phase = 0.0
            var wacc = 0; var wn = 0; var wphase = 0.0
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            val deadline = System.currentTimeMillis() + 120_000
            try {
                loop@ while (System.currentTimeMillis() < deadline) {
                    if (!coroutineContext.isActive) return null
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
                        val sh = codec.getOutputBuffer(o)!!.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                        val count = info.size / 2 / channels
                        val step = rate.toDouble() / RATE
                        val wstep = rate.toDouble() / WAVE_RATE
                        for (f in 0 until count) {
                            var sum = 0
                            for (ch in 0 until channels) sum += sh.get(f * channels + ch)
                            val v = sum / channels
                            // Onda a 2 kHz (para el osciloscopio).
                            wacc += v; wn++; wphase += 1.0
                            if (wphase >= wstep) {
                                wphase -= wstep
                                val s = (wacc / wn).coerceIn(-32768, 32767)
                                if (waveN >= wave.size) wave = wave.copyOf(wave.size * 2)
                                wave[waveN++] = s.toShort(); if (kotlin.math.abs(s) > peak) peak = kotlin.math.abs(s)
                                wacc = 0; wn = 0
                            }
                            // Remuestreo a 8 kHz y análisis cada 20 ms.
                            acc += v; accN++; phase += 1.0
                            if (phase >= step) {
                                phase -= step
                                ring[ringPos] = (acc / accN / 32768.0).toFloat(); ringPos = (ringPos + 1) % N
                                acc = 0.0; accN = 0
                                if (++sinceHop >= HOP) {
                                    sinceHop = 0
                                    if (frames >= bass.size) { bass = bass.copyOf(bass.size * 2); bands = bands.copyOf(bands.size * 2) }
                                    for (k in 0 until N) { re[k] = ring[(ringPos + k) % N] * win[k]; im[k] = 0f }
                                    fft(re, im)
                                    var bs = 0f
                                    for (b in 0 until BANDS) {
                                        var mx = 0f
                                        for (k in edges[b] until edges[b + 1]) { val m = re[k] * re[k] + im[k] * im[k]; if (m > mx) mx = m }
                                        val db = 10f * log10(mx + 1e-9f)
                                        bands[frames * BANDS + b] = db
                                        if (b < 4) bs += sqrt(mx)
                                    }
                                    bass[frames] = bs
                                    frames++
                                }
                            }
                        }
                        codec.releaseOutputBuffer(o, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break@loop
                    }
                }
            } finally {
                runCatching { codec.stop() }; codec.release()
            }
            if (frames < 50) return null
            // Espectro a 0‥1: lo más fuerte de la canción arriba, 45 dB por debajo abajo del todo.
            var maxDb = -200f
            for (i in 0 until frames * BANDS) if (bands[i] > maxDb) maxDb = bands[i]
            for (i in 0 until frames * BANDS) bands[i] = ((bands[i] - (maxDb - 45f)) / 45f).coerceIn(0f, 1f)
            // Graves a 0‥1 y golpes: subida fuerte sobre la media de los últimos ~0,6 s.
            var bmax = 1e-6f
            for (i in 0 until frames) if (bass[i] > bmax) bmax = bass[i]
            for (i in 0 until frames) bass[i] /= bmax
            val kicks = ArrayList<Long>()
            var avg = bass[0]; var last = -10_000L
            for (i in 1 until frames) {
                val flux = bass[i] - bass[i - 1]
                val t = i.toLong() * HOP_MS
                if (bass[i] > avg * 1.15f + 0.03f && flux > 0.04f && t - last >= 200) {
                    // Se coge el punto más alto de la subida (el golpe), mirando 2 tramos más.
                    kicks += t; last = t
                }
                avg += (bass[i] - avg) * 0.035f
            }
            return Map(e.key, frames, bands.copyOf(frames * BANDS), bass.copyOf(frames), kicks.toLongArray(), wave.copyOf(waveN), peak)
        } finally {
            ex.release()
        }
    }

    /** FFT compleja en el sitio (tamaño potencia de 2). */
    private fun fft(re: FloatArray, im: FloatArray) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
            j = j xor bit
            if (i < j) { val tr = re[i]; re[i] = re[j]; re[j] = tr; val ti = im[i]; im[i] = im[j]; im[j] = ti }
        }
        var len = 2
        while (len <= n) {
            val ang = -2 * PI / len
            val wr = cos(ang).toFloat(); val wi = sin(ang).toFloat()
            var i = 0
            while (i < n) {
                var cr = 1f; var ci = 0f
                for (k in 0 until len / 2) {
                    val ar = re[i + k + len / 2] * cr - im[i + k + len / 2] * ci
                    val ai = re[i + k + len / 2] * ci + im[i + k + len / 2] * cr
                    re[i + k + len / 2] = re[i + k] - ar; im[i + k + len / 2] = im[i + k] - ai
                    re[i + k] += ar; im[i + k] += ai
                    val nr = cr * wr - ci * wi; ci = cr * wi + ci * wr; cr = nr
                }
                i += len
            }
            len = len shl 1
        }
    }
}
