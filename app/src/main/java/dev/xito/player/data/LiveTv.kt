package dev.xito.player.data

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Canales de TV y radio en directo de España (generalistas, autonómicos, locales…) e internacionales,
 * con la lista abierta de TDTChannels (https://github.com/LaQuay/TDTChannels).
 * Se descarga una vez al día y se guarda para que se abra al momento y funcione aunque la web no responda.
 */
object LiveTv {
    data class Channel(
        val name: String,
        val logo: String?,
        val group: String,        // "Generalistas", "Castilla-La Mancha", "Internacional · …"
        val urls: List<String>,   // señales, de mejor a peor
        val radio: Boolean,
        val geo: Boolean,         // solo se ve desde España (o desde su país)
        val epg: String? = null,  // identificador en la guía de programación
        val world: Boolean = false, // de la lista mundial (iptv-org)
        val country: String? = null, // "MX", "AR"… (lista mundial)
        val part: Boolean = false,   // no emite las 24 horas
        val app: String? = null,     // solo se puede ver en la app oficial de la cadena (se abre su web/app)
    ) {
        /** "Atresplayer" o "Mitele" para los canales que solo emiten en su app. */
        val appName: String? get() = app?.let { if ("atresplayer" in it) "Atresplayer" else if ("mitele" in it) "Mitele" else I18n.L("su web") }
        val id: String get() = (if (world) "w:" else if (radio) "r:" else "t:") + group + "/" + name
        /** Lo que se enseña debajo del nombre: la categoría y el país, o "ES" si solo se ve en España. */
        val subtitle: String get() = I18n.L(group) + (country?.let { " · $it" } ?: if (geo) " · ES" else "")
    }

    val tv = MutableStateFlow<List<Channel>>(emptyList())
    /** Canales en español de todo el mundo y deportes de cualquier país (lista abierta de iptv-org). */
    val world = MutableStateFlow<List<Channel>>(emptyList())
    val worldLoading = MutableStateFlow(false)
    /** Cabeceras que pide cada emisión de la lista mundial (algunas no se abren sin ellas). */
    private val headers = java.util.concurrent.ConcurrentHashMap<String, Map<String, String>>()
    fun headersFor(url: String): Map<String, String> = headers[url].orEmpty()
    /** Cabeceras que pide un canal, recibidas de otro dispositivo (el móvil que envía a ZeroPlayer TV). */
    fun rememberHeaders(url: String, h: Map<String, String>) { if (h.isNotEmpty()) headers[url] = h }
    val radio = MutableStateFlow<List<Channel>>(emptyList())
    val loading = MutableStateFlow(false)
    val failed = MutableStateFlow(false)
    private val lock = Mutex()

    private const val TV_URL = "https://www.tdtchannels.com/lists/tv.json"
    private const val RADIO_URL = "https://www.tdtchannels.com/lists/radio.json"

    suspend fun load(context: Context, force: Boolean = false) = lock.withLock {
        withContext(Dispatchers.IO) {
            val dir = File(context.filesDir, "tdt").apply { mkdirs() }
            val tvFile = File(dir, "tv.json"); val radioFile = File(dir, "radio.json")
            // Primero lo guardado, para enseñar algo al momento.
            val extraFile = File(dir, "spain-extra.m3u")
            if (tv.value.isEmpty()) runCatching { if (tvFile.exists()) tv.value = withExtras(parse(tvFile.readText(), radio = false), if (extraFile.exists()) extraFile.readText() else "") }
            if (radio.value.isEmpty()) runCatching { if (radioFile.exists()) radio.value = parse(radioFile.readText(), radio = true) }
            // Con el ahorro de datos activo, las listas guardadas se renuevan cada 3 días en vez de cada día.
            val maxAge = if (dev.xito.player.features.DataSaver.limitBackground()) 3 * 24 * 3600_000L else 24 * 3600_000L
            val old = System.currentTimeMillis() - tvFile.lastModified() > maxAge
            if (!force && !old && tv.value.isNotEmpty()) return@withContext
            loading.value = true
            try {
                val t = fetch(TV_URL); val r = fetch(RADIO_URL)
                // Más canales de España (gratuitos tipo Pluto TV o Rakuten TV, locales y temáticos) de la lista abierta de iptv-org.
                val ex = runCatching { fetch(SPAIN_EXTRA) }.getOrNull()?.also { extraFile.writeText(it) } ?: (if (extraFile.exists()) extraFile.readText() else "")
                val pt = withExtras(parse(t, radio = false), ex); val pr = parse(r, radio = true)
                if (pt.isNotEmpty()) { tvFile.writeText(t); tv.value = pt }
                if (pr.isNotEmpty()) { radioFile.writeText(r); radio.value = pr }
                failed.value = false
            } catch (e: Exception) {
                failed.value = tv.value.isEmpty()
            } finally { loading.value = false }
        }
    }

    private fun fetch(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000; c.readTimeout = 30_000
        c.setRequestProperty("User-Agent", "ZeroPlayer")
        try {
            if (c.responseCode != 200) throw java.io.IOException("HTTP ${c.responseCode}")
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally { c.disconnect() }
    }

    /** Pasa la dirección de la lista a una que se pueda reproducir (o null si es una web que no se puede abrir). */
    private fun playable(format: String, url: String): String? {
        if (!url.startsWith("http")) return null
        if (url.contains("[") && url.contains("]")) return null // plantillas de anuncios
        val u = Uri.parse(url)
        val host = u.host?.lowercase().orEmpty()
        return when (format) {
            "m3u8", "mp3", "aac", "youtube" -> url
            "stream" -> when {
                "twitch.tv" in host -> u.getQueryParameter("channel")?.let { "https://www.twitch.tv/$it" }
                "dailymotion.com" in host -> u.getQueryParameter("video")?.let { "https://www.dailymotion.com/video/$it" }
                host == "player.kick.com" -> u.lastPathSegment?.let { "https://kick.com/$it" }
                u.path.orEmpty().endsWith(".m3u8") || u.path.orEmpty().endsWith(".mp3") || u.path.orEmpty().endsWith(".aac") -> url
                else -> null
            }
            else -> null
        }
    }

    private fun parse(text: String, radio: Boolean): List<Channel> {
        val root = JSONObject(text)
        val out = ArrayList<Channel>()
        val countries = root.getJSONArray("countries")
        for (c in 0 until countries.length()) {
            val country = countries.getJSONObject(c)
            val intl = country.optString("name") != "Spain"
            val ambits = country.getJSONArray("ambits")
            for (a in 0 until ambits.length()) {
                val ambit = ambits.getJSONObject(a)
                val group = if (intl) "Internacional · " + ambit.optString("name") else ambit.optString("name")
                val channels = ambit.getJSONArray("channels")
                for (i in 0 until channels.length()) {
                    val ch = channels.getJSONObject(i)
                    val opts = ch.optJSONArray("options") ?: continue
                    val urls = (0 until opts.length()).mapNotNull { k -> opts.getJSONObject(k).let { playable(it.optString("format"), it.optString("url")) } }.distinct()
                    val extra = ch.optJSONArray("extra_info")?.let { e -> (0 until e.length()).map { e.optString(it) } }.orEmpty()
                    // Mediaset (Telecinco, Cuatro…) solo emite en su app: el canal abre Mitele.
                    val mitele = if (urls.isEmpty() && !intl && !radio) MITELE[ch.optString("name").trim().lowercase()] else null
                    if (urls.isEmpty() && mitele == null) continue
                    out += Channel(
                        name = ch.optString("name").trim(),
                        logo = ch.optString("logo").takeIf { it.startsWith("https://") },
                        group = group, urls = urls, radio = radio, geo = "GEO" in extra,
                        epg = ch.optString("epg_id").takeIf { it.isNotBlank() && it != "null" },
                        app = mitele?.let { "https://www.mitele.es/directo/$it" },
                    )
                }
            }
        }
        return out.distinctBy { it.id }
    }

    private const val SPAIN_EXTRA = "https://iptv-org.github.io/iptv/countries/es.m3u"
    private val MITELE = mapOf("telecinco" to "telecinco", "cuatro" to "cuatro", "fdf" to "fdf", "energy" to "energy", "divinity" to "divinity", "boing" to "boing", "be mad" to "bemad")
    /** Atresmedia no está en la lista de TDTChannels (solo emite en Atresplayer): se añaden como accesos a su web/app. */
    private val ATRESMEDIA = listOf(
        Triple("Antena 3", "antena3", "https://upload.wikimedia.org/wikipedia/commons/thumb/8/89/Logo_Antena_3_2025_%28Naranja%29.svg/960px-Logo_Antena_3_2025_%28Naranja%29.svg.png"),
        Triple("laSexta", "lasexta", "https://i.imgur.com/aKV5voq.png"),
        Triple("Neox", "neox", "https://upload.wikimedia.org/wikipedia/commons/thumb/3/3c/Neox_2023_logo.svg/500px-Neox_2023_logo.svg.png"),
        Triple("Nova", "nova", "https://i.imgur.com/Vx1F4o5.png"),
        Triple("Mega", "mega", "https://i.imgur.com/Udrt2eK.png"),
        Triple("Atreseries", "atreseries", "https://upload.wikimedia.org/wikipedia/commons/thumb/1/16/Atreseries_2020_logo.svg/960px-Atreseries_2020_logo.svg.png"),
    )
    const val FREE_GROUP = "Canales gratis"
    const val MORE_GROUP = "Más canales de España"

    /** Solo servidores normales: fuera copias subidas a GitHub/CDN de terceros y direcciones IP sueltas (suelen ser canales de pago reemitidos). */
    fun officialHost(url: String): Boolean {
        val host = runCatching { java.net.URI(url).host?.lowercase() }.getOrNull() ?: return false
        if (Regex("""^\d{1,3}(\.\d{1,3}){3}$""").matches(host)) return false
        return listOf("github.io", "githubusercontent.com", "jsdelivr.net", "pages.dev", "netlify.app", "vercel.app", "workers.dev").none { host == it || host.endsWith(".$it") }
    }

    private fun norm(n: String) = cleanName(n).lowercase().replace(Regex("""\s*\((spain|españa)\)"""), "").replace(Regex("""\s+hd$"""), "").replace(Regex("[^a-z0-9ñ]"), "")

    /** Añade a la lista de España: Atresmedia (abre Atresplayer) y los canales que no estén ya (gratuitos, locales, temáticos). */
    private fun withExtras(base: List<Channel>, m3u: String): List<Channel> {
        if (base.isEmpty()) return base
        val out = base.toMutableList()
        val gen = base.firstOrNull { it.group == "Generalistas" }?.group ?: "Generalistas"
        val at = (out.indexOfFirst { it.name == "La 2" }.takeIf { it >= 0 } ?: out.indexOfFirst { it.group == gen }.coerceAtLeast(0)) + 1
        ATRESMEDIA.reversed().forEach { (name, slug, logo) ->
            if (out.none { norm(it.name) == norm(name) }) out.add(at.coerceAtMost(out.size), Channel(name, logo, gen, emptyList(), radio = false, geo = true, app = "https://www.atresplayer.com/directos/$slug/"))
        }
        if (m3u.isNotBlank()) {
            val known = out.map { norm(it.name) }.toHashSet()
            val fastHosts = listOf("jmp2.uk", "pluto.tv", "rakuten.tv", "amagi.tv", "samsung", "wurl.", "plex.tv", "sintonia")
            val byKey = LinkedHashMap<String, MutableList<M3uItem>>()
            for (it in parseM3u(m3u)) {
                if (it.cats.any { c -> c.equals("XXX", true) || c.equals("Adult", true) } || !officialHost(it.url)) continue
                val k = norm(it.name)
                if (k.isBlank() || k in known) continue
                byKey.getOrPut(k) { ArrayList() } += it
            }
            val extra = byKey.values.map { items ->
                val f = items.first()
                items.forEach { if (it.headers.isNotEmpty()) headers[it.url] = it.headers }
                val free = fastHosts.any { h -> h in f.url } || f.name.startsWith("Pluto TV")
                Channel(cleanName(f.name), f.logo, if (free) FREE_GROUP else MORE_GROUP, items.map { it.url }.distinct(), radio = false,
                    geo = f.name.contains("Geo-blocked"), part = f.name.contains("Not 24/7"))
            }.sortedBy { it.name.lowercase() }
            out += extra.filter { it.group == FREE_GROUP } + extra.filter { it.group == MORE_GROUP }
        }
        return out.distinctBy { it.id }
    }

    /** Lo convierte en algo que el reproductor entiende. [signal]: qué señal usar si hay varias. */
    fun entryFor(ch: Channel, signal: Int = 0): MediaEntry {
        val url = ch.urls[signal.coerceIn(0, ch.urls.lastIndex)]
        val others = ch.urls.filterIndexed { i, _ -> i != signal.coerceIn(0, ch.urls.lastIndex) }
        // Debajo del nombre del canal, lo que se emite ahora (si hay guía).
        val subtitle = Epg.now(ch.epg)?.title ?: ch.subtitle
        return MediaEntry.external(Uri.parse(url), ch.name, isVideo = !ch.radio).copy(artist = subtitle, thumb = ch.logo, live = true, alts = others, epg = ch.epg)
    }

    // ---- Lista mundial (iptv-org): canales en español de todos los países y deportes de todo el mundo ----

    private const val WORLD_SPA = "https://iptv-org.github.io/iptv/languages/spa.m3u"
    private const val WORLD_SPORTS = "https://iptv-org.github.io/iptv/categories/sports.m3u"
    private val worldLock = Mutex()

    /** Categorías de iptv-org con su nombre en español (en el orden en que se enseñan). Las que no estén van a "Otros". */
    val WORLD_GROUPS = linkedMapOf(
        "Sports" to "Deportes", "News" to "Noticias", "General" to "Generalistas", "Movies" to "Cine", "Series" to "Series",
        "Entertainment" to "Entretenimiento", "Music" to "Música", "Kids" to "Infantil", "Animation" to "Animación",
        "Documentary" to "Documentales", "Culture" to "Cultura", "Education" to "Educación", "Science" to "Ciencia",
        "Outdoor" to "Naturaleza", "Travel" to "Viajes", "Lifestyle" to "Estilo de vida", "Cooking" to "Cocina",
        "Comedy" to "Humor", "Classic" to "Clásicos", "Family" to "Familia", "Auto" to "Motor", "Business" to "Economía",
        "Weather" to "El tiempo", "Legislative" to "Parlamentos", "Public" to "Públicos", "Religious" to "Religión",
    )
    const val WORLD_SPORTS_ALL = "Deportes · otros idiomas"

    suspend fun loadWorld(context: Context, force: Boolean = false) = worldLock.withLock {
        withContext(Dispatchers.IO) {
            val dir = File(context.filesDir, "tdt").apply { mkdirs() }
            val spaFile = File(dir, "world-spa.m3u"); val sportsFile = File(dir, "world-sports.m3u")
            if (world.value.isEmpty()) runCatching { if (spaFile.exists()) world.value = parseWorld(spaFile.readText(), if (sportsFile.exists()) sportsFile.readText() else "") }
            val maxAge = if (dev.xito.player.features.DataSaver.limitBackground()) 3 * 24 * 3600_000L else 24 * 3600_000L
            if (!force && world.value.isNotEmpty() && System.currentTimeMillis() - spaFile.lastModified() < maxAge) return@withContext
            worldLoading.value = true
            try {
                val spa = fetch(WORLD_SPA); val sports = runCatching { fetch(WORLD_SPORTS) }.getOrDefault("")
                val parsed = parseWorld(spa, sports)
                if (parsed.isNotEmpty()) { spaFile.writeText(spa); if (sports.isNotBlank()) sportsFile.writeText(sports); world.value = parsed }
            } catch (_: Exception) {
            } finally { worldLoading.value = false }
        }
    }

    private class M3uItem(val name: String, val logo: String?, val cats: List<String>, val tvgId: String, val url: String, val headers: Map<String, String>)

    private fun parseM3u(text: String): List<M3uItem> {
        val out = ArrayList<M3uItem>()
        var info: String? = null
        val extra = HashMap<String, String>()
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            when {
                line.startsWith("#EXTINF") -> { info = line; extra.clear() }
                line.startsWith("#EXTVLCOPT:") -> line.removePrefix("#EXTVLCOPT:").split('=', limit = 2).takeIf { it.size == 2 }?.let { (k, v) ->
                    when (k.trim()) { "http-referrer" -> extra["Referer"] = v.trim(); "http-user-agent" -> extra["User-Agent"] = v.trim() }
                }
                line.startsWith("http") && info != null -> {
                    val i = info!!
                    fun attr(n: String) = Regex("""$n="([^"]*)"""").find(i)?.groupValues?.get(1).orEmpty()
                    attr("http-user-agent").takeIf { it.isNotBlank() }?.let { extra["User-Agent"] = it }
                    attr("http-referrer").takeIf { it.isNotBlank() }?.let { extra["Referer"] = it }
                    out += M3uItem(i.substringAfterLast("\",", i.substringAfterLast(',')).trim(), attr("tvg-logo").takeIf { it.startsWith("http") }, attr("group-title").split(';').map { it.trim() }.filter { it.isNotEmpty() },
                        attr("tvg-id"), line, HashMap(extra))
                    info = null
                }
            }
        }
        return out
    }

    private fun parseWorld(spa: String, sports: String): List<Channel> {
        val all = parseM3u(spa).map { it to false } + parseM3u(sports).map { it to true }
        // El mismo canal puede venir varias veces (otra calidad, otra señal): se juntan como señales alternativas.
        val byKey = LinkedHashMap<String, MutableList<M3uItem>>()
        val inSpa = HashSet<String>()
        for ((it, fromSports) in all) {
            if (it.cats.any { c -> c.equals("XXX", true) || c.equals("Adult", true) }) continue
            if (it.url.contains("[") || it.url.contains("{") || !officialHost(it.url)) continue
            val key = it.tvgId.substringBefore('@').ifBlank { cleanName(it.name).lowercase() }
            if (!fromSports) inSpa += key
            else if (key in inSpa) { byKey[key]?.add(it); continue }
            byKey.getOrPut(key) { ArrayList() } += it
        }
        val out = ArrayList<Channel>()
        for ((key, items) in byKey) {
            val first = items.first()
            val urls = items.map { it.url }.distinct()
            items.forEach { if (it.headers.isNotEmpty()) headers[it.url] = it.headers }
            val cat = first.cats.firstOrNull { it in WORLD_GROUPS }
            val group = when {
                key !in inSpa -> WORLD_SPORTS_ALL
                cat != null -> WORLD_GROUPS.getValue(cat)
                else -> "Otros"
            }
            val country = first.tvgId.substringBefore('@').substringAfterLast('.', "").uppercase().takeIf { it.length == 2 }
            out += Channel(
                name = cleanName(first.name), logo = first.logo, group = group, urls = urls, radio = false,
                geo = first.name.contains("Geo-blocked"), world = true, country = country, part = first.name.contains("Not 24/7"),
            )
        }
        val order = WORLD_GROUPS.values.toList() + WORLD_SPORTS_ALL + "Otros"
        return out.distinctBy { it.id }.sortedWith(compareBy({ order.indexOf(it.group) }, { it.name.lowercase() }))
    }

    /** "Canal (1080p) [Not 24/7]" → "Canal". */
    private fun cleanName(n: String) = n.replace(Regex("""\s*\[[^\]]*\]"""), "").replace(Regex("""\s*\((\d{3,4}[pi]|\d+K)\)"""), "").trim()

    // ---- Favoritos y última categoría (se guardan en el teléfono) ----
    val favorites = MutableStateFlow<Set<String>>(emptySet())
    fun loadFavorites() { favorites.value = Prefs.getString("tvFavorites")?.split('\n')?.filter { it.isNotBlank() }?.toSet().orEmpty() }
    fun toggleFavorite(ch: Channel) {
        val now = favorites.value.toMutableSet().apply { if (!add(ch.id)) remove(ch.id) }
        favorites.value = now
        Prefs.putString("tvFavorites", now.joinToString("\n"))
    }
}
