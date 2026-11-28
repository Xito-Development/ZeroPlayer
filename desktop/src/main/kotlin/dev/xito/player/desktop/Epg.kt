package dev.xito.player.desktop

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream

/**
 * Guía de programación de los canales de España (la de TDTChannels): qué se emite ahora y después.
 * Se descarga comprimida (unos 600 kB) una vez al día y se guarda solo lo de las próximas horas.
 */
object Epg {
    data class Show(val start: Long, val stop: Long, val title: String)

    private const val URL_EPG = "https://www.tdtchannels.com/epg/TV.xml.gz"
    private val lock = Mutex()
    @Volatile private var shows: Map<String, List<Show>> = emptyMap()
    /** Sube cuando hay guía nueva (la pantalla vuelve a pintar "Ahora: …"). */
    val version = MutableStateFlow(0)

    fun now(id: String?, at: Long = System.currentTimeMillis()): Show? = id?.let { shows[it] }?.firstOrNull { it.start <= at && at < it.stop }
    fun upcoming(id: String?, count: Int = 12, at: Long = System.currentTimeMillis()): List<Show> =
        id?.let { shows[it] }?.filter { it.stop > at }?.take(count).orEmpty()

    /**
     * Carga la guía guardada y, si tiene más de [maxAgeMs], la renueva.
     * [dir]: carpeta de la app donde guardarla.
     */
    suspend fun load(dir: File, maxAgeMs: Long = 20 * 3600_000L) = lock.withLock {
        withContext(Dispatchers.IO) {
            val cache = File(dir, "epg.tsv")
            if (shows.isEmpty() && cache.exists()) runCatching { publish(readCache(cache)) }
            val fresh = cache.exists() && System.currentTimeMillis() - cache.lastModified() < maxAgeMs
            // Si la guardada ya no llega a las próximas horas, se renueva aunque sea "reciente".
            val coversNow = shows.values.any { l -> l.any { it.stop > System.currentTimeMillis() + 3 * 3600_000L } }
            if (fresh && coversNow) return@withContext
            runCatching {
                val parsed = download()
                if (parsed.isNotEmpty()) {
                    dir.mkdirs()
                    cache.writeText(buildString { parsed.forEach { (ch, l) -> l.forEach { s -> append(ch).append('\t').append(s.start).append('\t').append(s.stop).append('\t').append(s.title).append('\n') } } })
                    publish(parsed)
                }
            }
        }
    }

    private fun publish(m: Map<String, List<Show>>) { shows = m; version.value++ }

    private fun readCache(f: File): Map<String, List<Show>> {
        val out = HashMap<String, MutableList<Show>>()
        f.forEachLine { line ->
            val p = line.split('\t')
            if (p.size >= 4) out.getOrPut(p[0]) { ArrayList() } += Show(p[1].toLongOrNull() ?: return@forEachLine, p[2].toLongOrNull() ?: return@forEachLine, p[3])
        }
        return out.mapValues { (_, l) -> l.sortedBy { it.start } }
    }

    private fun download(): Map<String, List<Show>> {
        val c = URL(URL_EPG).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000; c.readTimeout = 40_000
        c.setRequestProperty("User-Agent", "ZeroPlayer")
        try {
            if (c.responseCode != 200) throw java.io.IOException("HTTP ${c.responseCode}")
            return GZIPInputStream(c.inputStream).bufferedReader().use { parse(it.lineSequence()) }
        } finally { c.disconnect() }
    }

    private val progRe = Regex("""<programme\s+channel="([^"]+)"\s+start="(\d{14})\s*([+-]\d{4})?"\s+stop="(\d{14})\s*([+-]\d{4})?"""")
    private val titleRe = Regex("""<title[^>]*>(.*?)</title>""")

    /** Lee el XMLTV línea a línea (sin cargarlo entero) y se queda con lo que acaba después de ahora y empieza en las próximas 36 h. */
    fun parse(lines: Sequence<String>): Map<String, List<Show>> {
        val now = System.currentTimeMillis()
        val out = HashMap<String, MutableList<Show>>()
        var ch: String? = null; var start = 0L; var stop = 0L
        for (line in lines) {
            progRe.find(line)?.let { m ->
                ch = m.groupValues[1]
                start = time(m.groupValues[2], m.groupValues[3]); stop = time(m.groupValues[4], m.groupValues[5])
            }
            val c = ch ?: continue
            titleRe.find(line)?.let { t ->
                if (stop > now - 3600_000L && start < now + 36 * 3600_000L && stop > start) out.getOrPut(c) { ArrayList() } += Show(start, stop, unescape(t.groupValues[1]).trim())
                ch = null
            }
        }
        return out.mapValues { (_, l) -> l.sortedBy { it.start } }
    }

    private fun time(s: String, zone: String): Long {
        val cal = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC"))
        cal.clear()
        cal.set(s.substring(0, 4).toInt(), s.substring(4, 6).toInt() - 1, s.substring(6, 8).toInt(), s.substring(8, 10).toInt(), s.substring(10, 12).toInt(), s.substring(12, 14).toInt())
        var ms = cal.timeInMillis
        if (zone.length == 5) {
            val sign = if (zone[0] == '-') -1 else 1
            ms -= sign * (zone.substring(1, 3).toInt() * 3600_000L + zone.substring(3, 5).toInt() * 60_000L)
        }
        return ms
    }

    private fun unescape(s: String) = s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&#39;", "'").replace("&amp;", "&")

    /** "21:30" en la hora del ordenador. */
    fun hhmm(ms: Long): String = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date(ms))
}
