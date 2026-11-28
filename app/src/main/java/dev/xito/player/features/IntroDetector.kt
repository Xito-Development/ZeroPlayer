package dev.xito.player.features

import android.content.Context
import android.content.SharedPreferences
import dev.xito.player.data.MediaEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Detecta solo la intro y los créditos de una serie comparando el sonido de dos episodios de la misma carpeta
 * (como hacen Netflix o el “Intro Skipper” de Jellyfin): la parte que suena igual en los dos es la intro o los créditos.
 * Usa una huella de audio (energía por bandas) y busca el tramo común más largo. Todo se hace en el teléfono.
 */
object IntroDetector {
    /** Tiempos en ms; -1 si no se ha encontrado. */
    data class Marks(val introStart: Long = -1, val introEnd: Long = -1, val creditsStart: Long = -1) {
        val hasIntro get() = introEnd > introStart && introStart >= 0
        val hasCredits get() = creditsStart > 0
    }

    private lateinit var sp: SharedPreferences
    private val lock = Mutex()
    /** Cambia cuando hay resultados nuevos, para que la pantalla los recoja. */
    val version = MutableStateFlow(0)

    fun init(context: Context) { if (!::sp.isInitialized) sp = context.getSharedPreferences("autointro", Context.MODE_PRIVATE) }

    fun marksOf(key: String): Marks? {
        if (!::sp.isInitialized) return null
        val v = sp.getString(key, null) ?: return null
        val p = v.split('/').mapNotNull { it.toLongOrNull() }
        return if (p.size == 3) Marks(p[0], p[1], p[2]) else null
    }

    private fun save(key: String, m: Marks) { sp.edit().putString(key, "${m.introStart}/${m.introEnd}/${m.creditsStart}").apply() }

    /** Analiza [e] contra [other] (otro episodio de la misma serie). Guarda el resultado de los dos. */
    suspend fun analyze(context: Context, e: MediaEntry, duration: Long, other: MediaEntry, otherDuration: Long): Marks? = withContext(Dispatchers.Default) {
        init(context)
        marksOf(e.key)?.takeIf { it.hasIntro }?.let { return@withContext it }
        if (duration < 8 * 60_000 || otherDuration < 8 * 60_000) return@withContext null
        // Esta pareja ya se comparó sin encontrar nada: no se repite el trabajo.
        val missKey = "miss:${e.key}|${other.key}"
        if (sp.contains(missKey)) return@withContext null
        lock.withLock {
            val before = marksOf(e.key)
            before?.takeIf { it.hasIntro }?.let { return@withLock it }
            val headLen = min(7 * 60_000L, (min(duration, otherDuration) * 0.35).toLong())
            val tailLen = min(7 * 60_000L, (min(duration, otherDuration) * 0.3).toLong())
            var intro: Match? = null
            var credits: Match? = null
            run {
                val a = AudioDecode.decode(context, e, 0, headLen, RATE, timeoutMs = 60_000) ?: return@run
                val b = AudioDecode.decode(context, other, 0, headLen, RATE, timeoutMs = 60_000) ?: return@run
                intro = bestMatch(fingerprint(a.samples), fingerprint(b.samples), minMs = 12_000, maxMs = 200_000)?.shift(a.startMs, b.startMs)
            }
            run {
                val a = AudioDecode.decode(context, e, duration - tailLen, tailLen, RATE, timeoutMs = 60_000) ?: return@run
                val b = AudioDecode.decode(context, other, otherDuration - tailLen, tailLen, RATE, timeoutMs = 60_000) ?: return@run
                credits = bestMatch(fingerprint(a.samples), fingerprint(b.samples), minMs = 15_000, maxMs = 6 * 60_000)?.shift(a.startMs, b.startMs)
            }
            // Una intro creíble empieza en los primeros minutos y dura entre 12 s y 3 min y medio.
            val introOk = intro?.takeIf { it.aStart < 5 * 60_000 && it.aEnd - it.aStart in 12_000..210_000 }
            // Los créditos tienen que estar al final (último 28 %), si no podría saltarse parte del capítulo.
            val creditsOk = credits?.takeIf { it.aStart >= duration * 0.72 && it.bStart >= otherDuration * 0.72 }
            val mine = Marks(introOk?.aStart ?: -1, introOk?.aEnd ?: -1, creditsOk?.aStart ?: before?.creditsStart ?: -1)
            val theirs = Marks(introOk?.bStart ?: -1, introOk?.bEnd ?: -1, creditsOk?.bStart ?: -1)
            if (introOk == null && creditsOk == null) {
                // Nada en común con este episodio (piloto, especial…): se apunta para probar con otro, sin marcar ninguno de los dos.
                sp.edit().putLong(missKey, System.currentTimeMillis()).apply()
                return@withLock null
            }
            // Si solo se encontró una parte, se guarda igual; la otra puede salir al comparar con otro episodio.
            save(e.key, mine)
            if (marksOf(other.key)?.hasIntro != true && introOk != null) save(other.key, theirs)
            version.value++
            mine
        }
    }

    // ---------------------------------------------------------------- Huella de audio

    private const val RATE = 8000
    private const val FRAME = 1024          // 128 ms
    private const val HOP = 512             // 64 ms por huella
    private const val BANDS = 33
    private const val MS_PER = HOP * 1000L / RATE

    private val window = FloatArray(FRAME) { (0.5 - 0.5 * cos(2 * PI * it / (FRAME - 1))).toFloat() }
    private val bandEdges: IntArray by lazy {
        // Bandas logarítmicas de 300 a 3000 Hz, donde está casi toda la información útil.
        val lo = ln(300.0); val hi = ln(3000.0)
        IntArray(BANDS + 1) { i -> (kotlin.math.exp(lo + (hi - lo) * i / BANDS) * FRAME / RATE).toInt().coerceIn(1, FRAME / 2 - 1) }
    }

    /** Un número de 32 bits cada 64 ms: cómo cambia la energía entre bandas vecinas respecto al instante anterior. */
    fun fingerprint(x: ShortArray): IntArray {
        val n = (x.size - FRAME) / HOP
        if (n <= 2) return IntArray(0)
        val re = FloatArray(FRAME); val im = FloatArray(FRAME)
        var prev = FloatArray(BANDS)
        val out = IntArray(n - 1)
        for (f in 0 until n) {
            val off = f * HOP
            for (i in 0 until FRAME) { re[i] = x[off + i] * window[i]; im[i] = 0f }
            fft(re, im)
            val e = FloatArray(BANDS)
            for (b in 0 until BANDS) {
                var sum = 0f
                for (k in bandEdges[b] until max(bandEdges[b] + 1, bandEdges[b + 1])) sum += re[k] * re[k] + im[k] * im[k]
                e[b] = sum
            }
            if (f > 0) {
                var word = 0
                for (b in 0 until BANDS - 1) {
                    val d = (e[b] - e[b + 1]) - (prev[b] - prev[b + 1])
                    if (d > 0) word = word or (1 shl b)
                }
                out[f - 1] = word
            }
            prev = e
        }
        return out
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
                    val ur = re[i + k]; val ui = im[i + k]
                    val vr = re[i + k + len / 2] * cr - im[i + k + len / 2] * ci
                    val vi = re[i + k + len / 2] * ci + im[i + k + len / 2] * cr
                    re[i + k] = ur + vr; im[i + k] = ui + vi
                    re[i + k + len / 2] = ur - vr; im[i + k + len / 2] = ui - vi
                    val nr = cr * wr - ci * wi; ci = cr * wi + ci * wr; cr = nr
                }
                i += len
            }
            len = len shl 1
        }
    }

    // ---------------------------------------------------------------- Comparación

    private data class Match(val aStart: Long, val aEnd: Long, val bStart: Long, val bEnd: Long) {
        fun shift(a: Long, b: Long) = Match(aStart + a, aEnd + a, bStart + b, bEnd + b)
    }

    /** Tramo común más largo entre las dos huellas (entre [minMs] y [maxMs]). */
    private fun bestMatch(a: IntArray, b: IntArray, minMs: Long, maxMs: Long): Match? {
        if (a.size < 50 || b.size < 50) return null
        // 1) Votación de desfases con coincidencias exactas (índice invertido).
        val index = HashMap<Int, MutableList<Int>>(b.size)
        b.forEachIndexed { j, w -> if (w != 0) index.getOrPut(w) { ArrayList(2) }.add(j) }
        val votes = IntArray(a.size + b.size)
        a.forEachIndexed { i, w ->
            val js = index[w] ?: return@forEachIndexed
            if (js.size > 12) return@forEachIndexed // palabras demasiado comunes (silencio, ruido)
            for (j in js) votes[j - i + a.size]++
        }
        // Se suman los votos de desfases vecinos (±2) para aguantar pequeñas diferencias.
        val smooth = IntArray(votes.size) { k -> (max(0, k - 2)..min(votes.lastIndex, k + 2)).sumOf { votes[it] } }
        val candidates = smooth.indices.sortedByDescending { smooth[it] }.take(6).filter { smooth[it] >= 12 }
        var best: Match? = null
        var bestLen = 0
        val minF = (minMs / MS_PER).toInt(); val maxF = (maxMs / MS_PER).toInt()
        for (k in candidates) {
            val d = k - a.size // j = i + d
            // 2) Para ese desfase, tramo continuo con pocas diferencias de bits (se permiten huecos cortos).
            var runStart = -1; var lastGood = -1; var gap = 0
            val from = max(0, -d); val to = min(a.size, b.size - d)
            for (i in from until to) {
                val ham = Integer.bitCount(a[i] xor b[i + d])
                if (ham <= 10) {
                    if (runStart < 0) runStart = i
                    lastGood = i; gap = 0
                } else if (runStart >= 0) {
                    gap++
                    if (gap > 12) {
                        val len = lastGood - runStart
                        if (len in minF..maxF && len > bestLen) { bestLen = len; best = Match(runStart * MS_PER, lastGood * MS_PER, (runStart + d) * MS_PER, (lastGood + d) * MS_PER) }
                        runStart = -1; gap = 0
                    }
                }
            }
            if (runStart >= 0) {
                val len = lastGood - runStart
                if (len in minF..maxF && len > bestLen) { bestLen = len; best = Match(runStart * MS_PER, lastGood * MS_PER, (runStart + d) * MS_PER, (lastGood + d) * MS_PER) }
            }
        }
        return best
    }
}

/**
 * Partes que no son música en archivos de audio: silencios largos en medio (pistas ocultas) y charla o ruido
 * al principio o al final (típico de audios sacados de vídeos musicales). Es conservador: solo marca tramos claros.
 */
object ContentScan {
    private val cache = HashMap<String, List<SponsorBlock.Segment>>()

    fun analyze(context: Context, e: MediaEntry, duration: Long): List<SponsorBlock.Segment> {
        cache[e.key]?.let { return it }
        if (duration !in 60_000..20 * 60_000L) return emptyList()
        val pcm = AudioDecode.decode(context, e, 0, duration, 4000, timeoutMs = 30_000) ?: return emptyList()
        val rate = pcm.rate
        val win = rate            // ventanas de 1 s
        val sub = rate / 50       // trocitos de 20 ms
        val n = pcm.samples.size / win
        if (n < 30) return emptyList()
        val rms = FloatArray(n); val musicLike = BooleanArray(n)
        val parts = FloatArray(50)
        for (w in 0 until n) {
            var total = 0.0
            for (p in 0 until 50) {
                var s = 0.0
                val off = w * win + p * sub
                for (i in off until off + sub) { val v = pcm.samples[i].toDouble(); s += v * v }
                parts[p] = sqrt(s / sub).toFloat(); total += parts[p]
            }
            val mean = (total / 50).toFloat()
            rms[w] = mean
            // La voz hablada tiene muchas pausas cortas entre sílabas; la música es más continua.
            val low = parts.count { it < mean * 0.5f } / 50f
            musicLike[w] = mean > 300 && low < 0.2f
        }
        val segs = ArrayList<SponsorBlock.Segment>()
        val silent = BooleanArray(n) { rms[it] < 90 }
        // Silencios de más de 4 s en medio de la canción.
        var i = 0
        while (i < n) {
            if (silent[i]) {
                var j = i
                while (j < n && silent[j]) j++
                if (i > 3 && j < n - 3 && j - i >= 4) segs += SponsorBlock.Segment(i * 1000L + 300, j * 1000L - 300, "silence")
                i = j
            } else i++
        }
        // Charla al principio: hasta que empieza la música de forma sostenida (8 s con al menos 7 musicales).
        fun sustainedFrom(start: Int): Int {
            for (s in start until n - 8) if ((s until s + 8).count { musicLike[it] } >= 7) return s
            return -1
        }
        val musicStart = sustainedFrom(0)
        if (musicStart >= 6 && musicStart < n / 3) segs += SponsorBlock.Segment(0, musicStart * 1000L, "music_offtopic")
        // Charla al final: desde que la música deja de sonar de forma sostenida.
        var lastMusic = -1
        for (s in n - 8 downTo 0) if ((s until s + 8).count { musicLike[it] } >= 7) { lastMusic = s + 8; break }
        if (lastMusic > 0 && n - lastMusic >= 8 && lastMusic > n * 2 / 3) segs += SponsorBlock.Segment(lastMusic * 1000L, duration, "music_offtopic")
        val result = segs.sortedBy { it.start }
        cache[e.key] = result
        return result
    }

    /** Identificador de YouTube en el nombre del archivo, como lo guarda yt-dlp: "Título [dQw4w9WgXcQ].mp4". */
    fun youtubeIdOf(e: MediaEntry): String? {
        val name = e.path?.substringAfterLast('/') ?: e.title
        return Regex("""\[([A-Za-z0-9_-]{11})]""").findAll(name).lastOrNull()?.groupValues?.get(1)
    }
}
