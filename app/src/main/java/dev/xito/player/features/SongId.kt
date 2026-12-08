package dev.xito.player.features

import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import dev.xito.player.data.MediaEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Reconoce la canción que suena en un vídeo: saca unos segundos del sonido del propio archivo
 * y los reconoce con Shazam (huella calculada en el móvil, sin clave). Con una clave propia de AudD (audd.io),
 * también se le pregunta a AudD si Shazam no la conoce.
 */
object SongId {
    data class Match(val title: String, val artist: String, val album: String, val art: String?, val link: String?)

    sealed interface Outcome {
        data class Found(val match: Match) : Outcome
        data object NoMatch : Outcome
        data class Failed(val reason: String, val final: Boolean = true) : Outcome
    }

    /**
     * Solo la clave de AudD que ponga el usuario. La app ya no lleva clave propia (era de prueba): sin clave se
     * reconoce solo con Shazam, que es gratis y no necesita cuenta.
     */
    fun token(user: String) = user.trim()

    private val cache = HashMap<String, Match>()

    /**
     * Prueba con lo que acaba de sonar y, si no hay suerte, con otros trozos cercanos.
     * Los trozos casi en silencio no se envían (no gastan usos de AudD) y el volumen se iguala
     * para que una canción de fondo bajita también se reconozca.
     */
    suspend fun identify(context: Context, e: MediaEntry, atMs: Long, userToken: String, retry: Boolean = true): Outcome {
        val bucket = "${e.key}#${if (e.live) System.currentTimeMillis() / 90_000 else atMs / 60_000}"
        cache[bucket]?.let { return Outcome.Found(it) }
        val key = token(userToken)
        // En directo no se puede ir atrás: se prueba ahora y, si hace falta, un poco más tarde.
        val offsets = when {
            e.live -> if (retry) listOf(0L, -1L) else listOf(0L)
            retry -> listOf(atMs - 4_000, atMs + 10_000, atMs - 18_000).map { it.coerceAtLeast(0) }.distinct()
            else -> listOf((atMs - 4_000).coerceAtLeast(0))
        }
        var last: Outcome = Outcome.NoMatch
        for (at in offsets) {
            if (at < 0) kotlinx.coroutines.delay(8_000)
            last = identifyOnce(context, e, at.coerceAtLeast(0), key)
            if (last is Outcome.Found || (last is Outcome.Failed && (last as Outcome.Failed).final)) break
        }
        val result = last
        if (result is Outcome.Found) {
            cache[bucket] = result.match
            dev.xito.player.data.Library.addDetected(result.match.title, result.match.artist)
        }
        return result
    }

    /** Volumen del micrófono mientras escucha (0–1), para la animación. */
    val micLevel = kotlinx.coroutines.flow.MutableStateFlow(0f)
    /** Qué está haciendo: 0 escuchando · 1 buscando coincidencias · 2 último intento. */
    val stage = kotlinx.coroutines.flow.MutableStateFlow(0)
    /** Cuánto lleva escuchando (0–1). */
    val progress = kotlinx.coroutines.flow.MutableStateFlow(0f)

    /**
     * "¿Qué suena?" (como Shazam): escucha con el micrófono y, mientras sigue escuchando, va preguntando a Shazam
     * a los 4, 7, 10 y 13 s con lo que lleva oído. En cuanto la reconoce, para (suele tardar 4–7 s). Si no, prueba
     * al final con todo lo grabado (y con AudD si hay clave). Necesita el permiso del micrófono.
     */
    @android.annotation.SuppressLint("MissingPermission")
    suspend fun listen(userToken: String, seconds: Int = 16): Outcome = kotlinx.coroutines.coroutineScope {
        val key = token(userToken)
        val rate = ShazamSignature.RATE
        micLevel.value = 0f; stage.value = 0; progress.value = 0f
        val min = android.media.AudioRecord.getMinBufferSize(rate, android.media.AudioFormat.CHANNEL_IN_MONO, android.media.AudioFormat.ENCODING_PCM_16BIT)
        val rec = runCatching {
            // VOICE_RECOGNITION quita los filtros de llamada (anti-ruido, eco) que estropean la música; si no hay, el micro normal.
            listOf(android.media.MediaRecorder.AudioSource.VOICE_RECOGNITION, android.media.MediaRecorder.AudioSource.MIC).firstNotNullOfOrNull { s ->
                runCatching {
                    android.media.AudioRecord(s, rate, android.media.AudioFormat.CHANNEL_IN_MONO, android.media.AudioFormat.ENCODING_PCM_16BIT, maxOf(min, rate))
                }.getOrNull()?.takeIf { it.state == android.media.AudioRecord.STATE_INITIALIZED || run { it.release(); false } }
            }
        }.getOrNull()
        if (rec == null) return@coroutineScope Outcome.Failed(dev.xito.player.data.I18n.L("No se puede usar el micrófono"))
        val samples = ShortArray(rate * seconds)
        val found = java.util.concurrent.atomic.AtomicReference<Outcome.Found?>(null)
        val anyAnswer = java.util.concurrent.atomic.AtomicBoolean(false)
        val checks = mutableListOf(4_000, 7_000, 10_000, 13_000).map { rate.toLong() * it / 1000 }.toMutableList()
        val tries = mutableListOf<kotlinx.coroutines.Job>()
        var read = 0
        val outer = this
        withContext(Dispatchers.IO) {
            try {
                rec.startRecording()
                val chunk = rate / 20 // 50 ms: la animación sigue bien la música
                while (read < samples.size && found.get() == null && kotlinx.coroutines.currentCoroutineContext()[kotlinx.coroutines.Job]?.isActive != false) {
                    val n = rec.read(samples, read, minOf(chunk, samples.size - read))
                    if (n <= 0) break
                    var sum = 0.0
                    for (k in read until read + n) { val v = samples[k].toDouble(); sum += v * v }
                    val rms = kotlin.math.sqrt(sum / n)
                    val lv = (kotlin.math.ln(1 + rms) / kotlin.math.ln(6000.0)).toFloat().coerceIn(0f, 1f)
                    micLevel.value = micLevel.value * 0.45f + lv * 0.55f
                    read += n
                    progress.value = read.toFloat() / samples.size
                    if (checks.isNotEmpty() && read >= checks[0]) {
                        checks.removeAt(0)
                        val clip = samples.copyOfRange(maxOf(0, read - rate * 12), read)
                        stage.value = 1
                        tries += outer.launch(Dispatchers.IO) {
                            val loud = louden(clip, strict = false) ?: return@launch
                            when (val r = shazam(loud)) { is Outcome.Found -> found.compareAndSet(null, r); Outcome.NoMatch -> anyAnswer.set(true); else -> {} }
                        }
                    }
                }
            } finally { runCatching { rec.stop() }; rec.release(); micLevel.value = 0f }
        }
        found.get()?.let { tries.forEach { it.cancel() }; dev.xito.player.data.Library.addDetected(it.match.title, it.match.artist); progress.value = 1f; return@coroutineScope it }
        // Se espera a las preguntas que siguen en marcha (como mucho unos segundos).
        stage.value = 2
        kotlinx.coroutines.withTimeoutOrNull(8_000) { tries.forEach { it.join() } }
        found.get()?.let { dev.xito.player.data.Library.addDetected(it.match.title, it.match.artist); progress.value = 1f; return@coroutineScope it }
        val last = samples.copyOfRange(maxOf(0, read - rate * 12), read)
        val loud = louden(last, strict = false) ?: return@coroutineScope Outcome.NoMatch
        val r = recognize(loud, rate, key)
        if (r is Outcome.Found) dev.xito.player.data.Library.addDetected(r.match.title, r.match.artist)
        progress.value = 1f
        if (r is Outcome.Failed && anyAnswer.get()) Outcome.NoMatch else r
    }

    private const val CLIP_MS = 12_000L

    /** Saca el sonido: del archivo, del enlace directo o, si es una emisión por trozos (HLS), descargando los últimos trozos. */
    private fun grab(context: Context, e: MediaEntry, atMs: Long): AudioDecode.Pcm? {
        val stream = dev.xito.player.playback.Player.currentStream
        val streamUrl = stream?.let { it.audioUrl ?: it.videoUrl }
        val url = if (e.isNetwork || e.live) streamUrl ?: e.uri.toString() else null
        if (url != null && Hls.looksLike(url)) {
            val headers = stream?.headers.orEmpty() + dev.xito.player.data.LiveTv.headersFor(e.uri.toString())
            val file = Hls.grab(url, headers, atMs, (CLIP_MS / 1000).toInt() + 2, context.cacheDir) ?: return null
            try { return AudioDecode.decode(context, e, 0, CLIP_MS, 16000, url = file.path) } finally { file.delete() }
        }
        return AudioDecode.decode(context, e, atMs, CLIP_MS, 16000, url = url)
    }

    private suspend fun identifyOnce(context: Context, e: MediaEntry, atMs: Long, token: String): Outcome = withContext(Dispatchers.IO) {
        val pcm = grab(context, e, atMs) ?: return@withContext Outcome.Failed("No se puede leer el sonido de este archivo")
        val samples = louden(pcm.samples) ?: return@withContext Outcome.NoMatch
        recognize(samples, pcm.rate, token)
    }

    /** Shazam (gratis, sin clave; si no responde, se reintenta una vez). AudD solo con la clave propia del usuario. */
    private suspend fun recognize(samples: ShortArray, rate: Int, token: String): Outcome {
        var shazam = if (rate == ShazamSignature.RATE) shazam(samples) else Outcome.Failed("", final = false)
        if (shazam is Outcome.Failed && rate == ShazamSignature.RATE) { kotlinx.coroutines.delay(1_500); shazam = shazam(samples) }
        if (shazam is Outcome.Found) return shazam
        if (token.isBlank()) return if (shazam is Outcome.Failed) Outcome.Failed("El servicio de reconocimiento no responde", final = false) else Outcome.NoMatch
        val wav = wav(ByteArray(samples.size * 2).also { b -> samples.forEachIndexed { i, v -> b[2 * i] = (v.toInt() and 0xFF).toByte(); b[2 * i + 1] = ((v.toInt() shr 8) and 0xFF).toByte() } }, rate)
        // Un fallo de red o del servidor se reintenta una vez; un "no la conozco" no.
        var r = send(wav, token)
        if (r is Outcome.Failed && !r.final) { kotlinx.coroutines.delay(1_500); r = send(wav, token) }
        // Si AudD falla (sin usos gratis, sin conexión…) pero Shazam respondió, vale su "no la conozco".
        return if (r is Outcome.Failed && shazam is Outcome.NoMatch) Outcome.NoMatch else r
    }

    /**
     * Reconocer con Shazam: la huella se calcula en el móvil ([ShazamSignature]) y solo se envía eso,
     * no el sonido. No hace falta cuenta ni clave.
     */
    private fun shazam(pcm: ShortArray): Outcome = try {
        val sig = ShazamSignature.of(pcm)
        val now = System.currentTimeMillis()
        val lang = java.util.Locale.getDefault()
        val body = JSONObject()
            .put("geolocation", JSONObject().put("altitude", 300).put("latitude", 0).put("longitude", 0))
            .put("signature", JSONObject().put("samplems", ShazamSignature.usedMillis(pcm)).put("timestamp", now).put("uri", sig))
            .put("timestamp", now)
            .put("timezone", java.util.TimeZone.getDefault().id)
        val path = "${lang.language.ifBlank { "en" }}/${lang.country.ifBlank { "US" }}"
        val c = URL("https://amp.shazam.com/discovery/v5/$path/android/-/tag/${java.util.UUID.randomUUID().toString().uppercase()}/${java.util.UUID.randomUUID()}" +
            "?sync=true&webv3=true&sampling=true&connected=&shazamapiversion=v3&sharehub=true&video=v3").openConnection() as HttpURLConnection
        c.requestMethod = "POST"; c.doOutput = true; c.connectTimeout = 10_000; c.readTimeout = 20_000
        c.setRequestProperty("Content-Type", "application/json")
        c.setRequestProperty("User-Agent", "Dalvik/2.1.0 (Linux; U; Android ${android.os.Build.VERSION.RELEASE})")
        c.setRequestProperty("Content-Language", lang.toLanguageTag().replace('-', '_'))
        c.outputStream.use { it.write(body.toString().toByteArray()) }
        when (val code = c.responseCode) {
            in 200..299 -> {
                val o = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
                val t = o.optJSONObject("track")
                if (t == null || t.optString("title").isBlank()) Outcome.NoMatch
                else {
                    val images = t.optJSONObject("images")
                    val art = images?.optString("coverarthq")?.takeIf { it.isNotBlank() } ?: images?.optString("coverart")?.takeIf { it.isNotBlank() }
                    // El álbum va en la sección de la canción: [{"title":"Album","text":"…"}]
                    var album = ""
                    t.optJSONArray("sections")?.let { secs ->
                        for (i in 0 until secs.length()) secs.optJSONObject(i)?.optJSONArray("metadata")?.let { md ->
                            for (k in 0 until md.length()) md.optJSONObject(k)?.let { m -> val k2 = m.optString("title"); if (album.isBlank() && (k2.equals("Album", true) || k2.equals("Álbum", true))) album = m.optString("text") }
                        }
                    }
                    Outcome.Found(Match(t.optString("title"), t.optString("subtitle"), album, art, t.optString("url").takeIf { it.isNotBlank() }))
                }
            }
            404 -> Outcome.NoMatch
            else -> Outcome.Failed("El servicio de reconocimiento no responde", final = false)
        }
    } catch (t: Throwable) {
        Outcome.Failed("Sin conexión con el servicio de reconocimiento", final = false)
    }

    /**
     * Devuelve el trozo con el volumen igualado, o null si es casi todo silencio.
     * Así no se gasta una consulta en un momento callado del vídeo.
     */
    private fun louden(src: ShortArray, strict: Boolean = true): ShortArray? {
        if (src.isEmpty()) return null
        val win = 8000 // medio segundo a 16 kHz
        var loud = 0; var total = 0
        var peak = 1
        var i = 0
        while (i < src.size) {
            val end = minOf(src.size, i + win)
            var sum = 0.0
            for (k in i until end) { val v = src[k].toInt(); sum += v.toDouble() * v; if (kotlin.math.abs(v) > peak) peak = kotlin.math.abs(v) }
            val rms = kotlin.math.sqrt(sum / (end - i))
            if (rms > (if (strict) 180 else 90)) loud++
            total++
            i = end
        }
        if (loud * 10 < total * (if (strict) 4 else 3)) return null // menos del 40 % con sonido (30 % con el micro)
        val gain = (29_000.0 / peak).coerceIn(1.0, if (strict) 8.0 else 12.0)
        if (gain < 1.15) return src
        return ShortArray(src.size) { (src[it] * gain).toInt().coerceIn(-32768, 32767).toShort() }
    }

    private fun send(wav: ByteArray, token: String): Outcome = try {
        val boundary = "----zero${System.nanoTime()}"
        val c = URL("https://api.audd.io/").openConnection() as HttpURLConnection
        c.doOutput = true; c.connectTimeout = 10_000; c.readTimeout = 25_000
        c.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
        DataOutputStream(c.outputStream).use { out ->
            fun field(name: String, value: String) {
                out.writeBytes("--$boundary\r\nContent-Disposition: form-data; name=\"$name\"\r\n\r\n"); out.write(value.toByteArray()); out.writeBytes("\r\n")
            }
            if (token.isNotBlank()) field("api_token", token.trim())
            field("return", "apple_music,spotify")
            out.writeBytes("--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"clip.wav\"\r\nContent-Type: audio/wav\r\n\r\n")
            out.write(wav)
            out.writeBytes("\r\n--$boundary--\r\n")
        }
        val code = c.responseCode
        if (code >= 500) Outcome.Failed("El servicio de reconocimiento no responde", final = false)
        else {
            val body = (if (code in 200..299) c.inputStream else c.errorStream).bufferedReader().use { it.readText() }
            val o = JSONObject(body)
            if (o.optString("status") != "success") {
                val err = o.optJSONObject("error")
                val msg = err?.optString("error_message").orEmpty()
                val errCode = err?.optInt("error_code") ?: 0
                if (msg.contains("limit", true) || msg.contains("token", true) || errCode in listOf(900, 901, 902)) Outcome.Failed("Tu clave de AudD no vale o se ha agotado: revísala en Ajustes")
                else Outcome.Failed("El servicio de reconocimiento no responde", final = false)
            } else {
                val r = o.optJSONObject("result")
                if (r == null || r.optString("title").isBlank()) Outcome.NoMatch
                else {
                    val art = r.optJSONObject("spotify")?.optJSONObject("album")?.optJSONArray("images")?.optJSONObject(0)?.optString("url")
                        ?: r.optJSONObject("apple_music")?.optJSONObject("artwork")?.optString("url")?.replace("{w}", "300")?.replace("{h}", "300")
                    Outcome.Found(Match(r.optString("title"), r.optString("artist"), r.optString("album"), art, r.optString("song_link").takeIf { it.isNotBlank() }))
                }
            }
        }
    } catch (t: Throwable) {
        Outcome.Failed("Sin conexión con el servicio de reconocimiento", final = false)
    }

    private fun wav(pcm: ByteArray, rate: Int): ByteArray {
        val out = ByteArrayOutputStream(pcm.size + 44)
        fun i32(v: Int) { out.write(v and 0xFF); out.write((v shr 8) and 0xFF); out.write((v shr 16) and 0xFF); out.write((v shr 24) and 0xFF) }
        fun i16(v: Int) { out.write(v and 0xFF); out.write((v shr 8) and 0xFF) }
        out.write("RIFF".toByteArray()); i32(36 + pcm.size); out.write("WAVE".toByteArray())
        out.write("fmt ".toByteArray()); i32(16); i16(1); i16(1); i32(rate); i32(rate * 2); i16(2); i16(16)
        out.write("data".toByteArray()); i32(pcm.size); out.write(pcm)
        return out.toByteArray()
    }

    /** Abre la canción en la app de música del teléfono; si no hay ninguna que lo acepte, la busca en Google. */
    fun openInMusicApp(context: Context, m: Match) {
        val query = "${m.title} ${m.artist}".trim()
        val play = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH)
            .putExtra(MediaStore.EXTRA_MEDIA_FOCUS, MediaStore.Audio.Media.ENTRY_CONTENT_TYPE)
            .putExtra(MediaStore.EXTRA_MEDIA_TITLE, m.title)
            .putExtra(MediaStore.EXTRA_MEDIA_ARTIST, m.artist)
            .putExtra(SearchManager.QUERY, query)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val ok = runCatching { context.startActivity(play) }.isSuccess
        if (!ok) searchGoogle(context, m)
    }

    fun searchGoogle(context: Context, m: Match) {
        val q = URLEncoder.encode("${m.title} ${m.artist}", "UTF-8")
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=$q")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
}

/** Descarga unos segundos de una emisión HLS (.m3u8) a un archivo para poder escucharlos. */
internal object Hls {
    fun looksLike(url: String) = url.substringBefore('?').endsWith(".m3u8", true) || url.contains(".m3u8?", true) || url.contains("/manifest(format=m3u8", true)

    private fun get(url: String, headers: Map<String, String>): ByteArray? = runCatching {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8_000; c.readTimeout = 12_000; c.instanceFollowRedirects = true
        c.setRequestProperty("User-Agent", headers["User-Agent"] ?: "Mozilla/5.0 (Linux; Android 14) ZeroPlayer")
        headers.forEach { (k, v) -> if (k != "User-Agent") c.setRequestProperty(k, v) }
        if (c.responseCode !in 200..299) null else c.inputStream.use { it.readBytes() }
    }.getOrNull()

    private fun resolve(base: String, ref: String) = runCatching { java.net.URI(base).resolve(ref.trim()).toString() }.getOrDefault(ref)

    /** [atMs] solo cuenta en vídeos con final; en directo se cogen los trozos más recientes. */
    fun grab(url: String, headers: Map<String, String>, atMs: Long, seconds: Int, dir: java.io.File): java.io.File? {
        var listUrl = url
        var text = get(listUrl, headers)?.decodeToString() ?: return null
        if (text.contains("#EXT-X-STREAM-INF")) {
            // Lista maestra: mejor una pista solo de audio; si no, la calidad más baja (menos datos).
            val audio = Regex("#EXT-X-MEDIA:[^\\n]*TYPE=AUDIO[^\\n]*URI=\"([^\"]+)\"").find(text)?.groupValues?.get(1)
            val lines = text.lines()
            val variants = lines.mapIndexedNotNull { i, l ->
                if (!l.startsWith("#EXT-X-STREAM-INF")) null
                else lines.drop(i + 1).firstOrNull { it.isNotBlank() && !it.startsWith("#") }?.let { (Regex("BANDWIDTH=(\\d+)").find(l)?.groupValues?.get(1)?.toLongOrNull() ?: Long.MAX_VALUE) to it.trim() }
            }
            val pick = audio ?: variants.minByOrNull { it.first }?.second ?: return null
            listUrl = resolve(listUrl, pick)
            text = get(listUrl, headers)?.decodeToString() ?: return null
        }
        // Emisiones cifradas: no se tocan.
        if (Regex("#EXT-X-KEY:(?![^\\n]*METHOD=NONE)").containsMatchIn(text)) return null
        val map = Regex("#EXT-X-MAP:[^\\n]*URI=\"([^\"]+)\"").find(text)?.groupValues?.get(1)
        val segs = ArrayList<Pair<Double, String>>()
        var dur = 0.0
        for (l in text.lines()) {
            if (l.startsWith("#EXTINF:")) dur = l.removePrefix("#EXTINF:").substringBefore(',').toDoubleOrNull() ?: 0.0
            else if (l.isNotBlank() && !l.startsWith("#")) { segs += dur.coerceAtLeast(0.5) to l.trim(); dur = 0.0 }
        }
        if (segs.isEmpty()) return null
        val chosen = ArrayList<String>()
        var total = 0.0
        if (text.contains("#EXT-X-ENDLIST")) {
            var t = 0.0
            for ((d, u) in segs) { if (t + d * 1000 > atMs || chosen.isNotEmpty()) { chosen += u; total += d; if (total >= seconds) break }; t += d * 1000 }
        } else {
            for ((d, u) in segs.asReversed()) { chosen.add(0, u); total += d; if (total >= seconds) break }
        }
        if (chosen.isEmpty()) return null
        val f = java.io.File(dir, "songid-${System.nanoTime()}.${if (map != null) "mp4" else "ts"}")
        f.outputStream().use { out ->
            if (map != null) out.write(get(resolve(listUrl, map), headers) ?: return null.also { f.delete() })
            for (u in chosen) get(resolve(listUrl, u), headers)?.let(out::write)
        }
        return f.takeIf { it.length() > 4096 } ?: null.also { f.delete() }
    }
}
