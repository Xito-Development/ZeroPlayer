package dev.xito.player.desktop

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem

/**
 * «¿Qué suena?» en Windows: escucha unos segundos con el micrófono, calcula la huella en el propio PC
 * (la misma que en Android) y pregunta a Shazam qué canción es. No se envía el audio, solo la huella.
 */
object SongId {
    data class Match(val title: String, val artist: String, val album: String, val art: String?, val link: String?)

    sealed interface Outcome {
        data class Found(val match: Match) : Outcome
        data object NoMatch : Outcome
        /** [mic]: el micrófono no da sonido (lo más normal: Windows no deja usarlo a las apps de escritorio). */
        data class Failed(val reason: String, val mic: Boolean = false) : Outcome
    }

    /** Graba [seconds] segundos del micrófono a 16 kHz, mono. */
    private fun record(seconds: Int): ShortArray? {
        val fmt = AudioFormat(ShazamSignature.RATE.toFloat(), 16, 1, true, false)
        val line = runCatching { AudioSystem.getTargetDataLine(fmt) }.getOrNull() ?: return null
        return try {
            line.open(fmt); line.start()
            val total = ShazamSignature.RATE * seconds * 2
            val buf = ByteArray(total); var read = 0
            while (read < total) { val n = line.read(buf, read, minOf(4096, total - read)); if (n <= 0) break; read += n }
            ShortArray(read / 2) { i -> ((buf[2 * i + 1].toInt() shl 8) or (buf[2 * i].toInt() and 0xFF)).toShort() }
        } catch (_: Exception) { null } finally { runCatching { line.stop(); line.close() } }
    }

    suspend fun listen(seconds: Int = 10): Outcome = withContext(Dispatchers.IO) {
        val pcm = record(seconds) ?: return@withContext Outcome.Failed(t("No se encontró ningún micrófono. Comprueba que está conectado y que Windows deja usarlo a las apps.", "No microphone found. Check it's connected and that Windows lets apps use it."), mic = true)
        val peak = pcm.maxOfOrNull { kotlin.math.abs(it.toInt()) } ?: 0
        // Silencio total (todo ceros): Windows está bloqueando el micrófono para las apps de escritorio.
        if (peak == 0) return@withContext Outcome.Failed(t("Windows no deja a ZeroPlayer usar el micrófono. Actívalo en Privacidad › Micrófono («Permitir que las aplicaciones de escritorio accedan al micrófono»).", "Windows isn't letting ZeroPlayer use the microphone. Turn it on in Privacy › Microphone (“Let desktop apps access your microphone”)."), mic = true)
        if (peak < 300) return@withContext Outcome.Failed(t("No se oye nada. Acerca el micrófono a la música", "Can't hear anything. Move the microphone closer to the music"), mic = true)
        shazam(pcm)
    }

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
        c.setRequestProperty("User-Agent", "Dalvik/2.1.0 (Linux; U; Android 14)")
        c.setRequestProperty("Content-Language", lang.toLanguageTag().replace('-', '_'))
        c.outputStream.use { it.write(body.toString().toByteArray()) }
        when (c.responseCode) {
            in 200..299 -> {
                val t = JSONObject(c.inputStream.bufferedReader().use { it.readText() }).optJSONObject("track")
                if (t == null || t.optString("title").isBlank()) Outcome.NoMatch
                else {
                    val images = t.optJSONObject("images")
                    val art = images?.optString("coverarthq")?.takeIf { it.isNotBlank() } ?: images?.optString("coverart")?.takeIf { it.isNotBlank() }
                    var album = ""
                    t.optJSONArray("sections")?.let { secs ->
                        for (i in 0 until secs.length()) secs.optJSONObject(i)?.optJSONArray("metadata")?.let { md ->
                            for (k in 0 until md.length()) md.optJSONObject(k)?.let { m -> if (album.isBlank() && m.optString("title").lowercase() in setOf("album", "álbum")) album = m.optString("text") }
                        }
                    }
                    Outcome.Found(Match(t.optString("title"), t.optString("subtitle"), album, art, t.optString("url").takeIf { it.isNotBlank() }))
                }
            }
            404 -> Outcome.NoMatch
            else -> Outcome.Failed(t("El servicio de reconocimiento no responde", "The recognition service isn't responding"))
        }
    } catch (_: Throwable) {
        Outcome.Failed(t("Sin conexión con el servicio de reconocimiento", "Couldn't reach the recognition service"))
    }
}
