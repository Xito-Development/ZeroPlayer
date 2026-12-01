package dev.xito.player.desktop

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import uk.co.caprica.vlcj.player.base.MediaPlayer
import uk.co.caprica.vlcj.player.base.MediaPlayerEventAdapter
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * El ritmo sacado de la propia canción (como en el móvil): VLC convierte el audio a 8 kHz mono (muy por encima del
 * tiempo real: una canción en menos de un segundo si es un archivo) y se guarda cada 20 ms el espectro, la fuerza de
 * los graves y los golpes. La barra de progreso (Latido, Barras) lo lee según la posición.
 * Las canciones de internet solo se analizan sin el ahorro de datos (hay que bajar el audio otra vez).
 */
object BeatMap {
    const val HOP_MS = 20
    const val BANDS = 16
    private const val RATE = 8000
    private const val HOP = RATE * HOP_MS / 1000
    private const val N = 512

    class Map(val key: String, val frames: Int, val bands: FloatArray, val bass: FloatArray, val kicks: LongArray) {
        fun band(frame: Int, b: Int) = bands[frame.coerceIn(0, frames - 1) * BANDS + b]
        fun kicksBefore(posMs: Long, out: LongArray): Int {
            var i = java.util.Arrays.binarySearch(kicks, posMs).let { if (it < 0) -it - 2 else it }
            var n = 0
            while (i >= 0 && n < out.size) { out[n++] = kicks[i--] }
            return n
        }
    }

    val current = MutableStateFlow<Map?>(null)
    private val cache = LinkedHashMap<String, Map>()
    private val failed = HashSet<String>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private var jobKey: String? = null

    /** [mrl]: lo que suena (archivo o enlace ya resuelto); [opts]: opciones de VLC (cabeceras). */
    @Synchronized
    fun request(key: String, mrl: String, opts: List<String>, remote: Boolean) {
        cache[key]?.let { current.value = it; return }
        if (current.value?.key != key) current.value = null
        if (jobKey == key && job?.isActive == true) return
        if (key in failed || (remote && Settings.values.value.dataSaver)) return
        job?.cancel(); jobKey = key
        job = scope.launch {
            val m = runCatching { analyze(key, mrl, opts) }.getOrNull()
            synchronized(this@BeatMap) {
                if (System.getProperty("zp.debug") != null) System.err.println("BeatMap $key → ${m?.kicks?.size ?: "falló"} golpes")
                if (m == null) { failed += key; return@launch }
                cache[key] = m
                while (cache.size > 4) cache.remove(cache.keys.first())
                if (jobKey == key) current.value = m
            }
        }
    }

    private fun analyze(key: String, mrl: String, opts: List<String>): Map? {
        val f = Engine.factoryOrNull ?: return null
        val out = File.createTempFile("zp-beat", ".wav")
        val mp = f.mediaPlayers().newMediaPlayer()
        try {
            val done = CountDownLatch(1)
            mp.events().addMediaPlayerEventListener(object : MediaPlayerEventAdapter() {
                override fun finished(m: MediaPlayer) { done.countDown() }
                override fun error(m: MediaPlayer) { done.countDown() }
                override fun stopped(m: MediaPlayer) { done.countDown() }
            })
            val dst = out.absolutePath.replace("\\", "/")
            mp.audio().setVolume(0)
            mp.media().play(mrl, *(opts + listOf(
                ":sout=#transcode{vcodec=none,acodec=s16l,channels=1,samplerate=$RATE}:std{access=file,mux=wav,dst='$dst'}",
                ":no-sout-video", ":no-video", ":start-time=0",
            )).toTypedArray())
            if (!done.await(180, TimeUnit.SECONDS)) return null
        } finally {
            runCatching { mp.controls().stop() }; runCatching { mp.release() }
        }
        return try { fromWav(key, out.readBytes()) } finally { out.delete() }
    }

    private fun fromWav(key: String, b: ByteArray): Map? {
        // Busca el trozo «data» del WAV.
        var p = 12
        var start = -1; var len = 0
        while (p + 8 <= b.size) {
            val id = String(b, p, 4, Charsets.US_ASCII)
            val sz = (b[p + 4].toInt() and 0xFF) or ((b[p + 5].toInt() and 0xFF) shl 8) or ((b[p + 6].toInt() and 0xFF) shl 16) or ((b[p + 7].toInt() and 0xFF) shl 24)
            if (id == "data") { start = p + 8; len = if (sz <= 0 || start + sz > b.size) b.size - start else sz; break }
            p += 8 + sz.coerceAtLeast(0)
        }
        if (start < 0) return null
        val n = len / 2
        val x = FloatArray(n) { i -> ((b[start + 2 * i].toInt() and 0xFF) or (b[start + 2 * i + 1].toInt() shl 8)).toShort() / 32768f }
        val frames = (n - N) / HOP
        if (frames < 50) return null
        val win = FloatArray(N) { (0.5 - 0.5 * cos(2 * PI * it / (N - 1))).toFloat() }
        val edges = IntArray(BANDS + 1) { bb -> ((40.0 * Math.pow(100.0, bb / BANDS.toDouble())) * N / RATE).toInt().coerceIn(1, N / 2) }
        for (bb in 1..BANDS) if (edges[bb] <= edges[bb - 1]) edges[bb] = edges[bb - 1] + 1
        val bands = FloatArray(frames * BANDS); val bass = FloatArray(frames)
        val re = FloatArray(N); val im = FloatArray(N)
        for (fr in 0 until frames) {
            val o = fr * HOP
            for (k in 0 until N) { re[k] = x[o + k] * win[k]; im[k] = 0f }
            fft(re, im)
            var bs = 0f
            for (bb in 0 until BANDS) {
                var mx = 0f
                for (k in edges[bb] until edges[bb + 1]) { val m = re[k] * re[k] + im[k] * im[k]; if (m > mx) mx = m }
                bands[fr * BANDS + bb] = 10f * log10(mx + 1e-9f)
                if (bb < 4) bs += sqrt(mx)
            }
            bass[fr] = bs
        }
        var maxDb = -200f
        for (v in bands) if (v > maxDb) maxDb = v
        for (i in bands.indices) bands[i] = ((bands[i] - (maxDb - 45f)) / 45f).coerceIn(0f, 1f)
        var bmax = 1e-6f
        for (v in bass) if (v > bmax) bmax = v
        for (i in bass.indices) bass[i] /= bmax
        val kicks = ArrayList<Long>()
        var avg = bass[0]; var last = -10_000L
        for (i in 1 until frames) {
            val t = i.toLong() * HOP_MS
            if (bass[i] > avg * 1.15f + 0.03f && bass[i] - bass[i - 1] > 0.04f && t - last >= 200) { kicks += t; last = t }
            avg += (bass[i] - avg) * 0.035f
        }
        return Map(key, frames, bands, bass, kicks.toLongArray())
    }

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
                    val a = i + k; val b2 = a + len / 2
                    val ar = re[b2] * cr - im[b2] * ci; val ai = re[b2] * ci + im[b2] * cr
                    re[b2] = re[a] - ar; im[b2] = im[a] - ai; re[a] += ar; im[a] += ai
                    val nr = cr * wr - ci * wi; ci = cr * wi + ci * wr; cr = nr
                }
                i += len
            }
            len = len shl 1
        }
    }
}
