package dev.xito.player.desktop

import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Descargas desde GitHub sin depender de su API (limitada a 60 consultas por hora).
 * Solo HTTPS y solo servidores de GitHub, comprobando cada redirección. Si se corta, continúa donde se quedó.
 */
object GitHub {
    private const val UA = "ZeroPlayer (Windows)"

    fun trusted(url: String): Boolean {
        val u = runCatching { java.net.URI(url) }.getOrNull() ?: return false
        val host = u.host?.lowercase() ?: return false
        return u.scheme == "https" && (host == "github.com" || host == "api.github.com" || host.endsWith(".githubusercontent.com"))
    }

    fun open(url: String, range: Long = 0, accept: String? = null): HttpURLConnection {
        var current = url
        repeat(7) {
            if (!trusted(current)) throw SecurityException("untrusted")
            val c = URL(current).openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false
            c.connectTimeout = 15_000; c.readTimeout = 30_000
            c.setRequestProperty("User-Agent", UA)
            accept?.let { c.setRequestProperty("Accept", it) }
            if (range > 0) c.setRequestProperty("Range", "bytes=$range-")
            val code = c.responseCode
            if (code in 300..399) {
                val loc = c.getHeaderField("Location") ?: throw IOException("redirect")
                c.disconnect(); current = URL(URL(current), loc).toString(); return@repeat
            }
            return c
        }
        throw IOException("too many redirects")
    }

    /**
     * Última etiqueta publicada, mirando adónde redirige /releases/latest. Si el repositorio o la organización cambiaron
     * de nombre, GitHub redirige antes al nombre nuevo: se sigue (máx. 5 saltos, solo dentro de GitHub).
     */
    fun latestTag(repo: String): String? {
        var current = "https://github.com/$repo/releases/latest"
        repeat(5) {
            if (!trusted(current)) return null
            val c = URL(current).openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false; c.connectTimeout = 10_000; c.readTimeout = 15_000
            c.setRequestProperty("User-Agent", UA)
            val loc = try { c.getHeaderField("Location").orEmpty() } finally { c.disconnect() }
            if (loc.isBlank()) return null
            val tag = loc.substringAfter("/releases/tag/", "").substringBefore('?')
            if (tag.isNotBlank()) return java.net.URLDecoder.decode(tag, "UTF-8")
            current = URL(URL(current), loc).toString()
        }
        return null
    }

    fun readText(url: String): String {
        val c = open(url)
        try { if (c.responseCode != 200) throw IOException("HTTP ${c.responseCode}"); return c.inputStream.bufferedReader().use { it.readText() } } finally { c.disconnect() }
    }

    /** Descarga con hasta 5 intentos (continuando donde se quedó). Devuelve el SHA-256. */
    fun download(url: String, out: File, progress: (Long, Long) -> Unit = { _, _ -> }): String {
        out.parentFile?.mkdirs(); out.delete()
        var total = -1L
        var last: Exception? = null
        for (attempt in 0 until 5) {
            val have = if (out.exists()) out.length() else 0L
            try {
                val c = open(url, range = have)
                try {
                    val code = c.responseCode
                    if (code != 200 && code != 206) throw IOException("HTTP $code")
                    val append = code == 206 && have > 0
                    if (!append && have > 0) out.delete()
                    val len = c.contentLengthLong
                    if (len > 0) total = if (append) have + len else len
                    var done = if (append) have else 0L
                    c.inputStream.use { input ->
                        java.io.FileOutputStream(out, append).use { o ->
                            val buf = ByteArray(64 * 1024)
                            while (true) { val n = input.read(buf); if (n < 0) break; o.write(buf, 0, n); done += n; progress(done, total) }
                        }
                    }
                    if (total > 0 && out.length() < total) throw IOException("incomplete")
                    return sha256(out)
                } finally { c.disconnect() }
            } catch (e: SecurityException) { throw e
            } catch (e: java.util.concurrent.CancellationException) { throw e
            } catch (e: Exception) { last = e; Thread.sleep(1500L * (attempt + 1)) }
        }
        throw last ?: IOException("download failed")
    }

    fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { i -> val b = ByteArray(256 * 1024); while (true) { val n = i.read(b); if (n < 0) break; md.update(b, 0, n) } }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    fun sumFor(sums: String, name: String): String? = sums.lineSequence().map { it.trim() }.firstNotNullOfOrNull { l ->
        Regex("^([0-9a-fA-F]{64})\\s+\\*?(.+)$").find(l)?.takeIf { it.groupValues[2].trim() == name }?.groupValues?.get(1)?.lowercase()
    }
}
