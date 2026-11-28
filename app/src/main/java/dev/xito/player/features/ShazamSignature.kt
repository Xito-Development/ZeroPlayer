package dev.xito.player.features

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64
import java.util.zip.CRC32
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.sin

/**
 * Huella de audio en el formato que entiende Shazam ("DECAF"), calculada en el móvil.
 *
 * Es el método descrito por el proyecto SongRec: el sonido (16 kHz, mono) se corta en ventanas de 2048 muestras
 * cada 128, se pasa a frecuencias (FFT), y se guardan los "picos" que destacan sobre sus vecinos en tiempo y
 * frecuencia, repartidos en cuatro bandas. Escrito desde cero para ZeroPlayer.
 */
object ShazamSignature {
    const val RATE = 16_000
    private const val WINDOW = 2048
    private const val BINS = WINDOW / 2 + 1 // 1025
    private const val HOP = 128
    private const val HISTORY = 256
    private const val MAX_SECONDS = 12

    private val hann = DoubleArray(WINDOW) { 0.5 - 0.5 * cos(2.0 * PI * (it + 1) / (WINDOW + 1)) }
    private val twCos = DoubleArray(WINDOW / 2) { cos(-2.0 * PI * it / WINDOW) }
    private val twSin = DoubleArray(WINDOW / 2) { sin(-2.0 * PI * it / WINDOW) }
    private val bitRev = IntArray(WINDOW).also { r ->
        val bits = Integer.numberOfTrailingZeros(WINDOW)
        for (i in 0 until WINDOW) r[i] = Integer.reverse(i) ushr (32 - bits)
    }

    private val nearBins = intArrayOf(-10, -7, -4, -3, 1, 2, 5, 8)
    private val farFrames = intArrayOf(-53, -45, 165, 172, 179, 186, 193, 200, 214, 221, 228, 235, 242, 249)

    private class Peak(val frame: Int, val magnitude: Int, val bin: Int)

    /** Duración en milisegundos de lo que se usa de [pcm] (hasta 12 s). */
    fun usedMillis(pcm: ShortArray): Long = (minOf(pcm.size, RATE * MAX_SECONDS) / HOP * HOP) * 1000L / RATE

    /** Huella lista para enviar ("data:audio/vnd.shazam.sig;base64,…"). [pcm]: 16 kHz, mono. */
    fun of(pcm: ShortArray): String {
        val samples = minOf(pcm.size, RATE * MAX_SECONDS) / HOP * HOP
        val ring = DoubleArray(WINDOW)
        var ringPos = 0
        val spectra = Array(HISTORY) { DoubleArray(BINS) }
        var specPos = 0
        val spread = Array(HISTORY) { DoubleArray(BINS) }
        var spreadPos = 0
        var spreadCount = 0
        val bands = Array(4) { ArrayList<Peak>() }
        val re = DoubleArray(WINDOW)
        val im = DoubleArray(WINDOW)
        fun at(arr: Array<DoubleArray>, pos: Int, offset: Int) = arr[Math.floorMod(pos + offset, HISTORY)]

        var start = 0
        while (start + HOP <= samples) {
            for (k in start until start + HOP) { ring[ringPos] = pcm[k].toDouble(); ringPos = (ringPos + 1) % WINDOW }
            start += HOP

            // 1. Espectro de las últimas 2048 muestras.
            for (i in 0 until WINDOW) { val j = bitRev[i]; re[j] = ring[(ringPos + i) % WINDOW] * hann[i]; im[j] = 0.0 }
            fft(re, im)
            val spec = spectra[specPos]
            for (i in 0 until BINS) spec[i] = max((re[i] * re[i] + im[i] * im[i]) / (1 shl 17), 1e-10)
            specPos = (specPos + 1) % HISTORY

            // 2. "Esparcir" los máximos: a los lados en frecuencia y hacia atrás en el tiempo.
            val s = spec.copyOf()
            for (i in 0 until BINS - 2) s[i] = max(s[i], max(s[i + 1], s[i + 2]))
            for (i in 0 until BINS) {
                var m = s[i]
                for (back in intArrayOf(1, 3, 6)) {
                    val old = at(spread, spreadPos, -back)
                    if (old[i] > m) m = old[i]
                    old[i] = m
                }
            }
            s.copyInto(spread[spreadPos])
            spreadPos = (spreadPos + 1) % HISTORY
            spreadCount++

            // 3. Buscar picos con 46 ventanas de retraso (hace falta ver lo que viene después).
            if (spreadCount < 47) continue
            val past = at(spectra, specPos, -46)
            val pastSpread = at(spread, spreadPos, -49)
            for (bin in 10 until 1015) {
                val v = past[bin]
                if (v < 1.0 / 64 || v < pastSpread[bin - 1]) continue
                var near = 0.0
                for (o in nearBins) near = max(near, pastSpread[bin + o])
                if (v <= near) continue
                var far = near
                for (o in farFrames) far = max(far, at(spread, spreadPos, o)[bin - 1])
                if (v <= far) continue
                fun level(x: Double) = ln(max(1.0 / 64, x)) * 1477.3 + 6144
                val mag = level(v)
                val before = level(past[bin - 1])
                val after = level(past[bin + 1])
                val curve = mag * 2 - before - after
                val shift = (after - before) * 32 / curve
                val fineBin = bin * 64 + shift
                val hz = fineBin * (RATE / 2.0 / 1024 / 64)
                val band = when (hz.toInt()) {
                    in 250..519 -> 0
                    in 520..1449 -> 1
                    in 1450..3499 -> 2
                    in 3500..5500 -> 3
                    else -> continue
                }
                bands[band] += Peak(spreadCount - 46, mag.toInt(), fineBin.toInt())
            }
        }
        return encode(bands, samples)
    }

    /** FFT compleja en el sitio (los datos ya vienen en orden de bits invertidos). */
    private fun fft(re: DoubleArray, im: DoubleArray) {
        var size = 2
        while (size <= WINDOW) {
            val half = size / 2
            val step = WINDOW / size
            var i = 0
            while (i < WINDOW) {
                for (k in 0 until half) {
                    val wr = twCos[k * step]; val wi = twSin[k * step]
                    val a = i + k; val b = a + half
                    val tr = re[b] * wr - im[b] * wi
                    val ti = re[b] * wi + im[b] * wr
                    re[b] = re[a] - tr; im[b] = im[a] - ti
                    re[a] += tr; im[a] += ti
                }
                i += size
            }
            size *= 2
        }
    }

    private fun ByteArrayOutputStream.u8(v: Int) = write(v and 0xFF)
    private fun ByteArrayOutputStream.u16(v: Int) { u8(v); u8(v ushr 8) }
    private fun ByteArrayOutputStream.u32(v: Int) { u16(v); u16(v ushr 16) }

    private fun encode(bands: Array<ArrayList<Peak>>, samples: Int): String {
        val body = ByteArrayOutputStream()
        bands.forEachIndexed { band, peaks ->
            if (peaks.isEmpty()) return@forEachIndexed
            val b = ByteArrayOutputStream()
            var last = 0
            for (p in peaks) {
                if (p.frame - last >= 255) { b.u8(0xFF); b.u32(p.frame); last = p.frame }
                b.u8(p.frame - last); b.u16(p.magnitude); b.u16(p.bin)
                last = p.frame
            }
            val bytes = b.toByteArray()
            body.u32(0x60030040 + band); body.u32(bytes.size); body.write(bytes)
            repeat((4 - bytes.size % 4) % 4) { body.u8(0) }
        }
        val content = body.toByteArray()
        val head = ByteBuffer.allocate(48 + 8).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(0xCAFE2580.toInt()).putInt(0) // marca y hueco para el CRC
            .putInt(content.size + 8).putInt(0x94119C00.toInt())
            .putInt(0).putInt(0).putInt(0)
            .putInt(3 shl 27) // 16 kHz
            .putInt(0).putInt(0)
            .putInt((samples + RATE * 0.24).toInt())
            .putInt((15 shl 19) + 0x40000)
            .putInt(0x40000000).putInt(content.size + 8)
            .array()
        val all = head + content
        val crc = CRC32().apply { update(all, 8, all.size - 8) }.value.toInt()
        ByteBuffer.wrap(all).order(ByteOrder.LITTLE_ENDIAN).putInt(4, crc)
        return "data:audio/vnd.shazam.sig;base64," + Base64.getEncoder().encodeToString(all)
    }
}
