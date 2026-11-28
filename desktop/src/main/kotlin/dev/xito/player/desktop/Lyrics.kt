package dev.xito.player.desktop

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Letras en Windows: primero un archivo .lrc junto a la canción y, si no, LRCLIB (letras sincronizadas, gratis y
 * abiertas). Se guardan en la carpeta de la app para no volver a pedirlas.
 */
object Lyrics {
    data class Line(val time: Long, val text: String)
    data class Result(val synced: Boolean, val lines: List<Line>, val source: String)

    private val memory = HashMap<String, Result?>()
    private val dir by lazy { File(System.getenv("APPDATA") ?: System.getProperty("user.home"), "ZeroPlayer/lyrics").apply { mkdirs() } }

    suspend fun load(item: Item, title: String, artist: String?, durationMs: Long): Result? {
        if ((item.video && !item.remote) || item.live) return null
        memory[item.key]?.let { return it }
        val r = withContext(Dispatchers.IO) { local(item) ?: cached(item) ?: fetch(item, title, artist, durationMs) }
        memory[item.key] = r
        return r
    }

    private fun local(item: Item): Result? {
        if (item.remote) return null
        val lrc = File(item.location.substringBeforeLast('.') + ".lrc")
        return if (lrc.canRead()) runCatching { parse(lrc.readText(), null, t("Archivo .lrc", ".lrc file")) }.getOrNull() else null
    }

    private fun cacheFile(item: Item) = dir.resolve(java.security.MessageDigest.getInstance("MD5").digest(item.key.toByteArray()).joinToString("") { "%02x".format(it) } + ".json")

    private fun cached(item: Item): Result? = runCatching {
        val f = cacheFile(item); if (!f.exists()) return null
        val o = JSONObject(f.readText()); parse(o.optString("synced"), o.optString("plain"), "LRCLIB")
    }.getOrNull()

    private fun clean(title: String) = title
        .replace(Regex("""\s*[(\[][^)\]]*(official|video|audio|lyric|letra|remaster|hd|4k|visualizer)[^)\]]*[)\]]""", RegexOption.IGNORE_CASE), "")
        .replace(Regex("""\s+(feat\.?|ft\.?)\s+.*$""", RegexOption.IGNORE_CASE), "").trim()

    private fun get(url: String): String? = runCatching {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000; c.readTimeout = 10000
        c.setRequestProperty("User-Agent", "ZeroPlayer (Windows music player)")
        if (c.responseCode == 200) c.inputStream.bufferedReader().use { it.readText() } else null
    }.getOrNull()

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private fun fetch(item: Item, rawTitle: String, rawArtist: String?, durationMs: Long): Result? {
        var title = clean(rawTitle)
        var artist = rawArtist.orEmpty()
        if (artist.isBlank() && title.contains(" - ")) { artist = title.substringBefore(" - ").trim(); title = title.substringAfter(" - ").trim() }
        artist = artist.replace(Regex("""\s*-\s*Topic$|VEVO$""", RegexOption.IGNORE_CASE), "").split(',', '&').first().trim()
        if (title.isBlank()) return null
        val api = "https://lrclib.net/api"
        var json: JSONObject? = null
        if (artist.isNotBlank()) {
            val q = "track_name=${enc(title)}&artist_name=${enc(artist)}" + (if (durationMs > 0) "&duration=${durationMs / 1000}" else "")
            json = get("$api/get?$q")?.let { runCatching { JSONObject(it) }.getOrNull() }
        }
        if (json == null) {
            val q = if (artist.isNotBlank()) "track_name=${enc(title)}&artist_name=${enc(artist)}" else "q=${enc(title)}"
            json = get("$api/search?$q")?.let { body ->
                runCatching {
                    val arr = JSONArray(body)
                    (0 until arr.length()).map { arr.getJSONObject(it) }
                        .sortedWith(compareBy({ it.optString("syncedLyrics").isBlank() || it.isNull("syncedLyrics") }, { kotlin.math.abs(it.optDouble("duration", 0.0) * 1000 - durationMs) })).firstOrNull()
                }.getOrNull()
            }
        }
        val o = json ?: return null
        val synced = if (o.isNull("syncedLyrics")) "" else o.optString("syncedLyrics")
        val plain = if (o.isNull("plainLyrics")) "" else o.optString("plainLyrics")
        if (synced.isBlank() && plain.isBlank()) return null
        runCatching { cacheFile(item).writeText(JSONObject().put("synced", synced).put("plain", plain).toString()) }
        return parse(synced, plain, "LRCLIB")
    }

    private val stamp = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?]""")
    private val wordStamp = Regex("""<\d{1,3}:\d{2}(?:[.:]\d{1,3})?>""")

    private fun ms(mm: String, ss: String, frac: String): Long =
        mm.toLong() * 60_000 + ss.toLong() * 1000 + when (frac.length) { 0 -> 0; 1 -> frac.toInt() * 100; 2 -> frac.toInt() * 10; else -> frac.take(3).toInt() }

    fun parse(synced: String?, plain: String?, source: String): Result? {
        if (!synced.isNullOrBlank()) {
            val lines = ArrayList<Line>()
            synced.lineSequence().forEach { raw ->
                val stamps = stamp.findAll(raw).toList()
                if (stamps.isEmpty()) return@forEach
                val text = wordStamp.replace(raw.substring(stamps.last().range.last + 1), "").removePrefix("v1:").removePrefix("v2:").trim()
                stamps.forEach { m -> val (a, b, c) = m.destructured; lines += Line(ms(a, b, c), text) }
            }
            if (lines.isNotEmpty()) return Result(true, lines.sortedBy { it.time }, source)
        }
        val text = plain?.takeIf { it.isNotBlank() } ?: synced?.replace(stamp, "")?.replace(wordStamp, "")
        val lines = text?.lines()?.map { Line(-1, it.trim()) }?.dropWhile { it.text.isEmpty() } ?: return null
        return if (lines.isEmpty()) null else Result(false, lines, source)
    }
}
