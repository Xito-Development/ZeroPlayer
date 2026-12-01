package dev.xito.player.features

import dev.xito.player.data.writeTextAtomic

import android.content.Context
import com.google.android.gms.tasks.Task
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import dev.xito.player.data.MediaEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Letras de canciones: primero un archivo .lrc junto a la canción; después, por internet, las que traen el tiempo
 * de cada palabra (Apple Music vía BetterLyrics y LyricsPlus), LRCLIB y, por último, YouTube Music.
 * Las letras se descargan en el teléfono del usuario; la app no incluye ninguna.
 */
object Lyrics {
    /** Una palabra con su momento (solo en letras con tiempos por palabra). */
    data class Word(val time: Long, val text: String, val end: Long = -1)
    /** [agent] 1 = segundo cantante (va a la derecha). [bg]: coros de esa línea, más pequeños debajo. */
    data class Line(val time: Long, val text: String, val words: List<Word>? = null, val agent: Int = 0, val bg: String? = null, val bgWords: List<Word>? = null)
    data class Result(val synced: Boolean, val lines: List<Line>, val source: String)

    private val memory = HashMap<String, Result?>()
    /** Consultas que pueden quedarse sin esperar (si otra fuente contesta antes, no se espera a esta). */
    private val io = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)

    suspend fun load(context: Context, e: MediaEntry, durationMs: Long, online: Boolean): Result? {
        memory[e.key]?.let { return it }
        val r = withContext(Dispatchers.IO) {
            local(e) ?: cached(context, e) ?: if (online) fetch(context, e, durationMs) else null
        }
        if (r != null || online) memory[e.key] = r
        return r
    }

    private fun local(e: MediaEntry): Result? {
        val path = e.path ?: return null
        val lrc = File(path.substringBeforeLast('.') + ".lrc")
        if (!lrc.canRead()) return null
        return runCatching { parse(lrc.readText(), null, "Archivo .lrc") }.getOrNull()
    }

    private fun cacheFile(context: Context, e: MediaEntry): File {
        val hash = MessageDigest.getInstance("MD5").digest(e.key.toByteArray()).joinToString("") { "%02x".format(it) }
        return File(context.filesDir, "lyrics").apply { mkdirs() }.resolve("$hash.json")
    }

    private fun cached(context: Context, e: MediaEntry): Result? {
        val f = cacheFile(context, e)
        if (!f.exists()) return null
        return runCatching { val o = JSONObject(f.readText()); parse(o.optString("synced"), o.optString("plain"), o.optString("source").ifBlank { "LRCLIB" }) }.getOrNull()
    }

    /** Quita del título lo que no forma parte del nombre: "(Official Video)", "[Remaster]", "feat. …". */
    private fun clean(title: String) = title
        .replace(Regex("""\s*[(\[][^)\]]*(official|video|audio|lyric|letra|remaster|hd|4k|visualizer)[^)\]]*[)\]]""", RegexOption.IGNORE_CASE), "")
        .replace(Regex("""\s+(feat\.?|ft\.?)\s+.*$""", RegexOption.IGNORE_CASE), "")
        .trim()

    private fun get(url: String): String? = runCatching {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000; c.readTimeout = 10000
        c.setRequestProperty("User-Agent", "ZeroPlayer (Android music player)")
        if (c.responseCode == 200) c.inputStream.bufferedReader().use { it.readText() } else null
    }.getOrNull()

    private fun save(context: Context, e: MediaEntry, synced: String, plain: String, source: String) {
        runCatching { cacheFile(context, e).writeTextAtomic(JSONObject().put("synced", synced).put("plain", plain).put("source", source).toString()) }
    }

    /** Título y artista para buscar ("Artista - Canción" en archivos sin etiquetas). */
    private fun query(e: MediaEntry): Pair<String, String> {
        var title = clean(e.title)
        var artist = e.artist
        if (artist.isBlank() && title.contains(" - ")) { artist = title.substringBefore(" - ").trim(); title = title.substringAfter(" - ").trim() }
        // "Artista - Topic", "VEVO"… en los vídeos de YouTube.
        artist = artist.replace(Regex("""\s*-\s*Topic$|VEVO$""", RegexOption.IGNORE_CASE), "").split(',', '&').first().trim()
        return title to artist
    }

    /** Se pregunta a la vez a todas las fuentes y se queda la mejor: palabra a palabra > LRCLIB > YouTube Music. */
    private suspend fun fetch(context: Context, e: MediaEntry, durationMs: Long): Result? = coroutineScope {
        val word = io.async { runCatching { wordByWord(e, durationMs) }.getOrNull() }
        val lrc = io.async { runCatching { lrclib(e, durationMs) }.getOrNull() }
        // 1. Con el tiempo de cada palabra (como en Apple Music).
        word.await()?.let { (lines, source) ->
            save(context, e, LyricsSources.toLrc(lines), "", source)
            return@coroutineScope Result(true, lines, source)
        }
        val raw = lrc.await()
        val r = raw?.let { (synced, plain) -> parse(synced, plain, "LRCLIB") }
        if (r != null && r.synced) { save(context, e, raw.first, raw.second, "LRCLIB"); return@coroutineScope r }
        // Si LRCLIB no la tiene (o solo sin tiempos), se prueba con la letra de YouTube Music.
        val ytm = e.remoteId?.takeIf { it.length == 11 }?.let { id -> runCatching { youTubeMusic(id) }.getOrNull() }
        if (ytm != null && (r == null || ytm.first.isNotBlank())) {
            save(context, e, ytm.first, ytm.second, "YouTube Music")
            return@coroutineScope parse(ytm.first, ytm.second, "YouTube Music")
        }
        if (r != null && raw != null) save(context, e, raw.first, raw.second, "LRCLIB")
        r
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    /** Letras con el tiempo de cada palabra: Apple Music (BetterLyrics) y, si no, LyricsPlus. */
    private suspend fun wordByWord(e: MediaEntry, durationMs: Long): Pair<List<Line>, String>? = coroutineScope {
        val (title, artist) = query(e)
        if (title.isBlank() || artist.isBlank()) return@coroutineScope null
        val d = if (durationMs > 0) durationMs / 1000 else 0
        val plus = io.async { lyricsPlusFetch(title, artist, d, e.album, durationMs) }
        // Apple Music (TTML) vía BetterLyrics.
        val apple = runCatching {
            val q = "s=${enc(title)}&a=${enc(artist)}" + (if (d > 0) "&d=$d" else "") + (if (e.album.isNotBlank()) "&al=${enc(e.album)}" else "")
            get("https://lyrics-api.boidu.dev/getLyrics?$q")?.let { body ->
                JSONObject(body).optString("ttml").takeIf { it.contains("<tt") }?.let { LyricsSources.parseTtml(it) }
            }
        }.getOrNull()?.takeIf { it.size >= 4 && fits(it, durationMs) }
        if (apple != null) { plus.cancel(); return@coroutineScope apple to "Apple Music" }
        plus.await()
    }

    /** LyricsPlus (varios servidores con la misma API). */
    private fun lyricsPlusFetch(title: String, artist: String, d: Long, album: String, durationMs: Long): Pair<List<Line>, String>? {
        for (server in listOf("https://lyricsplus.prjktla.my.id", "https://lyricsplus.atomix.one")) {
            val lines = runCatching {
                val q = "title=${enc(title)}&artist=${enc(artist)}" + (if (d > 0) "&duration=$d" else "") + (if (album.isNotBlank()) "&album=${enc(album)}" else "")
                get("$server/v2/lyrics/get?$q")?.let { lyricsPlus(JSONObject(it)) }
            }.getOrNull()
            if (lines != null && lines.first.size >= 4 && fits(lines.first, durationMs)) return lines
            if (lines != null) return null // ha respondido pero no vale: no hace falta probar otro servidor
        }
        return null
    }

    /** La letra no puede seguir mucho después de que acabe la canción (sería de otra versión). */
    private fun fits(lines: List<Line>, durationMs: Long) = durationMs <= 0 || lines.last().time < durationMs + 5_000

    private fun lyricsPlus(o: JSONObject): Pair<List<Line>, String>? {
        val arr = o.optJSONArray("lyrics") ?: return null
        val source = o.optJSONObject("metadata")?.optString("source")?.takeIf { it.isNotBlank() }?.let { "LyricsPlus · $it" } ?: "LyricsPlus"
        val singers = LinkedHashMap<String, Int>()
        val lines = (0 until arr.length()).mapNotNull { i ->
            val l = arr.optJSONObject(i) ?: return@mapNotNull null
            val time = l.optLong("time", -1).takeIf { it >= 0 } ?: return@mapNotNull null
            val singer = l.optJSONObject("element")?.optString("singer").orEmpty()
            val agent = if (singer.isEmpty() || singer == "v1000") 0 else singers.getOrPut(singer) { if (singers.isEmpty()) 0 else 1 }
            val syl = l.optJSONArray("syllabus")
            val main = ArrayList<Word>(); val bg = ArrayList<Word>()
            if (syl != null) for (k in 0 until syl.length()) syl.optJSONObject(k)?.let { w ->
                val t = w.optLong("time"); val word = Word(t, w.optString("text"), t + w.optLong("duration"))
                if (w.optBoolean("isBackground")) bg += word else main += word
            }
            val text = (if (main.isNotEmpty()) main.joinToString("") { it.text } else l.optString("text")).replace(Regex("\\s+"), " ").trim()
            val bgText = bg.joinToString("") { it.text }.replace(Regex("\\s+"), " ").trim()
            if (text.isEmpty() && bgText.isEmpty()) null
            else Line(time, text, main.filter { it.text.isNotBlank() || it.text.isNotEmpty() }.takeIf { it.size > 1 }, agent, bgText.takeIf { it.isNotEmpty() }, bg.takeIf { it.isNotEmpty() })
        }
        return if (lines.isEmpty()) null else lines.sortedBy { it.time } to source
    }

    /** Letra de YouTube Music (Musixmatch). Devuelve (sincronizada en LRC, sin tiempos). */
    private fun youTubeMusic(videoId: String): Pair<String, String>? {
        fun call(endpoint: String, body: JSONObject, client: JSONObject, ua: String): JSONObject {
            body.put("context", JSONObject().put("client", client))
            val c = URL("https://music.youtube.com/youtubei/v1/$endpoint?prettyPrint=false").openConnection() as HttpURLConnection
            c.requestMethod = "POST"; c.doOutput = true; c.connectTimeout = 8000; c.readTimeout = 12000
            c.setRequestProperty("Content-Type", "application/json"); c.setRequestProperty("User-Agent", ua)
            c.setRequestProperty("Origin", "https://music.youtube.com")
            c.outputStream.use { it.write(body.toString().toByteArray()) }
            return JSONObject(c.inputStream.bufferedReader().use { it.readText() })
        }
        fun find(o: Any?, key: String, out: MutableList<Any> = ArrayList()): List<Any> {
            when (o) {
                is JSONObject -> o.keys().forEach { k -> val v = o.opt(k); if (k == key && v != null) out += v; find(v, key, out) }
                is JSONArray -> for (i in 0 until o.length()) find(o.opt(i), key, out)
            }
            return out
        }
        val lang = java.util.Locale.getDefault().language.ifBlank { "es" }
        val web = JSONObject().put("clientName", "WEB_REMIX").put("clientVersion", "1.20251110.01.00").put("hl", lang)
        val webUa = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        val next = call("next", JSONObject().put("videoId", videoId).put("isAudioOnly", true), web, webUa)
        val id = find(next, "browseEndpoint").filterIsInstance<JSONObject>().map { it.optString("browseId") }.firstOrNull { it.startsWith("MPLY") } ?: return null
        // La app de Android a veces trae los tiempos de cada línea.
        runCatching {
            val android = JSONObject().put("clientName", "ANDROID_MUSIC").put("clientVersion", "7.27.52").put("androidSdkVersion", 34).put("hl", lang)
            val o = call("browse", JSONObject().put("browseId", id), android, "com.google.android.apps.youtube.music/7.27.52 (Linux; U; Android 14) gzip")
            val data = find(o, "timedLyricsData").firstOrNull() as? JSONArray
            if (data != null && data.length() > 0) {
                val lines = (0 until data.length()).mapNotNull { data.optJSONObject(it) }
                val timed = lines.all { it.optJSONObject("cueRange")?.has("startTimeMilliseconds") == true }
                val plain = lines.joinToString("\n") { it.optString("lyricLine") }
                val synced = if (!timed) "" else lines.joinToString("\n") { l ->
                    val ms = l.optJSONObject("cueRange")!!.optString("startTimeMilliseconds").toLongOrNull() ?: 0
                    "[%02d:%02d.%02d]%s".format(ms / 60_000, ms / 1000 % 60, ms % 1000 / 10, l.optString("lyricLine"))
                }
                if (plain.isNotBlank()) return synced to plain
            }
        }
        val o = call("browse", JSONObject().put("browseId", id), web, webUa)
        val d = find(o, "musicDescriptionShelfRenderer").firstOrNull() as? JSONObject ?: return null
        val runs = d.optJSONObject("description")?.optJSONArray("runs") ?: return null
        val text = buildString { for (i in 0 until runs.length()) append(runs.optJSONObject(i)?.optString("text").orEmpty()) }
        return if (text.isBlank()) null else "" to text
    }

    /** LRCLIB: (sincronizada, sin tiempos). */
    private fun lrclib(e: MediaEntry, durationMs: Long): Pair<String, String>? {
        val (title, artist) = query(e)
        if (title.isBlank()) return null
        val api = "https://lrclib.net/api"
        var json: JSONObject? = null
        if (artist.isNotBlank()) {
            val q = "track_name=${enc(title)}&artist_name=${enc(artist)}" + (if (e.album.isNotBlank()) "&album_name=${enc(e.album)}" else "") +
                (if (durationMs > 0) "&duration=${durationMs / 1000}" else "")
            json = get("$api/get?$q")?.let { runCatching { JSONObject(it) }.getOrNull() }
        }
        if (json == null) {
            val q = if (artist.isNotBlank()) "track_name=${enc(title)}&artist_name=${enc(artist)}" else "q=${enc(title)}"
            json = get("$api/search?$q")?.let { body ->
                runCatching {
                    val arr = JSONArray(body)
                    val all = (0 until arr.length()).map { arr.getJSONObject(it) }
                    // Preferencia: letra sincronizada y duración parecida.
                    all.sortedWith(compareBy({ it.optString("syncedLyrics").isBlank() }, { kotlin.math.abs(it.optDouble("duration", 0.0) * 1000 - durationMs) })).firstOrNull()
                }.getOrNull()
            }
        }
        val o = json ?: return null
        val synced = o.optString("syncedLyrics").takeIf { it != "null" }.orEmpty()
        val plain = o.optString("plainLyrics").takeIf { it != "null" }.orEmpty()
        if (synced.isBlank() && plain.isBlank()) return null
        return synced to plain
    }

    private val stamp = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?]""")
    private val wordStamp = Regex("""<(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?>""")

    private fun ms(mm: String, ss: String, frac: String): Long =
        mm.toLong() * 60_000 + ss.toLong() * 1000 + when (frac.length) { 0 -> 0; 1 -> frac.toInt() * 100; 2 -> frac.toInt() * 10; else -> frac.take(3).toInt() }

    /** LRC "mejorado": <00:12.50>palabra <00:12.90>otra… (la marca siguiente es el final de cada palabra). */
    private fun words(raw: String): Pair<String, List<Word>?> {
        val marks = wordStamp.findAll(raw).toList()
        if (marks.isEmpty()) return raw.trim() to null
        val out = ArrayList<Word>()
        marks.forEachIndexed { i, m ->
            val next = marks.getOrNull(i + 1)
            val w = raw.substring(m.range.last + 1, next?.range?.first ?: raw.length)
            if (w.isNotEmpty() && w.isNotBlank()) {
                val (a, b, c) = m.destructured
                val end = next?.destructured?.let { (x, y, z) -> ms(x, y, z) } ?: -1
                out += Word(ms(a, b, c), w, end)
            }
        }
        val text = wordStamp.replace(raw, "").replace(Regex("\\s+"), " ").trim()
        return text to out.takeIf { it.size > 1 }
    }

    fun parse(synced: String?, plain: String?, source: String): Result? {
        if (!synced.isNullOrBlank()) {
            val lines = ArrayList<Line>()
            synced.lineSequence().forEach { raw ->
                // Coros de la línea anterior.
                if (raw.startsWith("[bg]")) {
                    val (text, ws) = words(raw.removePrefix("[bg]"))
                    if (lines.isNotEmpty() && text.isNotEmpty()) lines[lines.lastIndex] = lines.last().copy(bg = text, bgWords = ws ?: words(raw.removePrefix("[bg]")).second)
                    return@forEach
                }
                val stamps = stamp.findAll(raw).toList()
                if (stamps.isEmpty()) return@forEach
                var rest = raw.substring(stamps.last().range.last + 1)
                // "v2:" = segundo cantante; "v1:" = el primero.
                val agent = when { rest.startsWith("v2:") -> 1; else -> 0 }
                if (rest.startsWith("v1:") || rest.startsWith("v2:")) rest = rest.substring(3)
                val (text, ws) = words(rest)
                stamps.forEach { m ->
                    val (mm, ss, frac) = m.destructured
                    lines += Line(ms(mm, ss, frac), text, ws, agent)
                }
            }
            if (lines.isNotEmpty()) return Result(true, lines.sortedBy { it.time }, source)
        }
        val text = plain?.takeIf { it.isNotBlank() } ?: synced?.replace(stamp, "")?.replace(wordStamp, "")?.replace("[bg]", "")
        val lines = text?.lines()?.map { Line(-1, it.trim()) }?.dropWhile { it.text.isEmpty() } ?: return null
        return if (lines.isEmpty()) null else Result(false, lines, source)
    }
}

/** Traducción de las letras en el propio teléfono (ML Kit). El modelo de cada idioma se descarga una vez (~30 MB). */
object LyricsTranslator {
    private val memory = HashMap<String, List<String>>()

    private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { c ->
        addOnSuccessListener { c.resume(it) }
        addOnFailureListener { c.resumeWithException(it) }
    }

    /** Devuelve las líneas traducidas a [target] (código de idioma), o null si ya están en ese idioma. */
    suspend fun translate(key: String, lines: List<String>, target: String): List<String>? {
        memory["$key|$target"]?.let { return it }
        val sample = lines.filter { it.isNotBlank() }.take(12).joinToString(" ")
        if (sample.isBlank()) return null
        val source = LanguageIdentification.getClient().identifyLanguage(sample).await()
        if (source == "und" || source.substringBefore('-') == target) return null
        val src = TranslateLanguage.fromLanguageTag(source) ?: return null
        val dst = TranslateLanguage.fromLanguageTag(target) ?: TranslateLanguage.ENGLISH
        val translator = Translation.getClient(TranslatorOptions.Builder().setSourceLanguage(src).setTargetLanguage(dst).build())
        try {
            translator.downloadModelIfNeeded(DownloadConditions.Builder().build()).await()
            val out = coroutineScope {
                lines.map { line -> async { if (line.isBlank()) "" else runCatching { translator.translate(line).await() }.getOrDefault("") } }.awaitAll()
            }
            memory["$key|$target"] = out
            return out
        } finally {
            translator.close()
        }
    }
}
