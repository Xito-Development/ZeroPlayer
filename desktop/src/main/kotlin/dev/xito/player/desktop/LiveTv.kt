package dev.xito.player.desktop

import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL

/** Canales de TV y radio en directo de TDTChannels (https://github.com/LaQuay/TDTChannels). Igual que en Android. */
object LiveTv {
    data class Channel(
        val name: String, val logo: String?, val group: String, val urls: List<String>, val radio: Boolean, val geo: Boolean,
        val epg: String? = null, val world: Boolean = false, val country: String? = null, val part: Boolean = false,
        val app: String? = null, // solo emite en la app/web oficial de la cadena (Atresplayer, Mitele): se abre en el navegador
    ) {
        val appName get() = app?.let { if ("atresplayer" in it) "Atresplayer" else "Mitele" }
        val id get() = (if (world) "w:" else if (radio) "r:" else "t:") + group + "/" + name
        val subtitle get() = groupLabel(group) + (country?.let { " · $it" } ?: if (geo) " · ES" else "")
    }

    /** Canales en español de todo el mundo y deportes de cualquier país (iptv-org). */
    val world = MutableStateFlow<List<Channel>>(emptyList())
    val worldLoading = MutableStateFlow(false)
    private val worldLock = Mutex()
    private val headers = java.util.concurrent.ConcurrentHashMap<String, Map<String, String>>()
    fun headersFor(url: String): Map<String, String> = headers[url].orEmpty()

    val tv = MutableStateFlow<List<Channel>>(emptyList())
    val radio = MutableStateFlow<List<Channel>>(emptyList())
    val loading = MutableStateFlow(false)
    val failed = MutableStateFlow(false)
    private val lock = Mutex()
    private val prefs = java.util.prefs.Preferences.userRoot().node("dev/xito/zeroplayer")
    val favorites = MutableStateFlow(prefs.get("tvFavorites", "").split('\n').filter { it.isNotBlank() }.toSet())

    fun toggleFavorite(ch: Channel) {
        val now = favorites.value.toMutableSet().apply { if (!add(ch.id)) remove(ch.id) }
        favorites.value = now; prefs.put("tvFavorites", now.joinToString("\n"))
    }
    var lastGroup: String get() = prefs.get("tvGroup", ""); set(v) = prefs.put("tvGroup", v)
    /** "tv" (España) · "world" (mundo) · "radio" */
    var mode: String
        get() = prefs.get("tvMode", if (prefs.getBoolean("tvRadio", false)) "radio" else "tv")
        set(v) = prefs.put("tvMode", v)

    private val dir get() = File(System.getProperty("user.home"), ".zeroplayer/tdt").apply { mkdirs() }

    suspend fun load(force: Boolean = false) = lock.withLock {
        withContext(Dispatchers.IO) {
            val tvFile = File(dir, "tv.json"); val radioFile = File(dir, "radio.json")
            val extraFile = File(dir, "spain-extra.m3u")
            if (tv.value.isEmpty()) runCatching { if (tvFile.exists()) tv.value = withExtras(parse(tvFile.readText(), false), if (extraFile.exists()) extraFile.readText() else "") }
            if (radio.value.isEmpty()) runCatching { if (radioFile.exists()) radio.value = parse(radioFile.readText(), true) }
            val maxAge = if (Settings.values.value.dataSaver) 3 * 24 * 3600_000L else 24 * 3600_000L
            if (!force && tv.value.isNotEmpty() && System.currentTimeMillis() - tvFile.lastModified() < maxAge) return@withContext
            loading.value = true
            try {
                val t = fetch("https://www.tdtchannels.com/lists/tv.json"); val r = fetch("https://www.tdtchannels.com/lists/radio.json")
                val ex = runCatching { fetch("https://iptv-org.github.io/iptv/countries/es.m3u") }.getOrNull()?.also { extraFile.writeText(it) } ?: (if (extraFile.exists()) extraFile.readText() else "")
                parse(t, false).takeIf { it.isNotEmpty() }?.let { tvFile.writeText(t); tv.value = withExtras(it, ex) }
                parse(r, true).takeIf { it.isNotEmpty() }?.let { radioFile.writeText(r); radio.value = it }
                failed.value = false
            } catch (e: Exception) { failed.value = tv.value.isEmpty() } finally { loading.value = false }
        }
    }

    private fun fetch(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000; c.readTimeout = 30_000; c.setRequestProperty("User-Agent", "ZeroPlayer")
        try { if (c.responseCode != 200) error("HTTP ${c.responseCode}"); return c.inputStream.bufferedReader().use { it.readText() } } finally { c.disconnect() }
    }

    private fun query(u: URI, key: String) = u.rawQuery?.split('&')?.firstOrNull { it.startsWith("$key=") }?.substringAfter('=')?.let { java.net.URLDecoder.decode(it, "UTF-8") }

    private fun playable(format: String, url: String): String? {
        if (!url.startsWith("http") || (url.contains('[') && url.contains(']'))) return null
        val u = runCatching { URI(url) }.getOrNull() ?: return null
        val host = u.host?.lowercase().orEmpty(); val path = u.path.orEmpty()
        return when (format) {
            "m3u8", "mp3", "aac", "youtube" -> url
            "stream" -> when {
                "twitch.tv" in host -> query(u, "channel")?.let { "https://www.twitch.tv/$it" }
                "dailymotion.com" in host -> query(u, "video")?.let { "https://www.dailymotion.com/video/$it" }
                host == "player.kick.com" -> path.trim('/').takeIf { it.isNotBlank() }?.let { "https://kick.com/$it" }
                path.endsWith(".m3u8") || path.endsWith(".mp3") || path.endsWith(".aac") -> url
                else -> null
            }
            else -> null
        }
    }

    private fun parse(text: String, radio: Boolean): List<Channel> {
        val out = ArrayList<Channel>()
        val countries = JSONObject(text).getJSONArray("countries")
        for (c in 0 until countries.length()) {
            val country = countries.getJSONObject(c)
            val intl = country.optString("name") != "Spain"
            val ambits = country.getJSONArray("ambits")
            for (a in 0 until ambits.length()) {
                val ambit = ambits.getJSONObject(a)
                val group = (if (intl) "Internacional · " else "") + ambit.optString("name")
                val chs = ambit.getJSONArray("channels")
                for (i in 0 until chs.length()) {
                    val ch = chs.getJSONObject(i)
                    val opts = ch.optJSONArray("options") ?: continue
                    val urls = (0 until opts.length()).mapNotNull { k -> opts.getJSONObject(k).let { playable(it.optString("format"), it.optString("url")) } }.distinct()
                    // Mediaset (Telecinco, Cuatro…) solo emite en su app: el canal abre Mitele.
                    val mitele = if (urls.isEmpty() && !intl && !radio) MITELE[ch.optString("name").trim().lowercase()] else null
                    if (urls.isEmpty() && mitele == null) continue
                    val extra = ch.optJSONArray("extra_info")?.let { e -> (0 until e.length()).map { e.optString(it) } }.orEmpty()
                    out += Channel(ch.optString("name").trim(), ch.optString("logo").takeIf { it.startsWith("https://") }, group, urls, radio, "GEO" in extra,
                        epg = ch.optString("epg_id").takeIf { it.isNotBlank() && it != "null" }, app = mitele?.let { "https://www.mitele.es/directo/$it" })
                }
            }
        }
        return out.distinctBy { it.id }
    }

    private val MITELE = mapOf("telecinco" to "telecinco", "cuatro" to "cuatro", "fdf" to "fdf", "energy" to "energy", "divinity" to "divinity", "boing" to "boing", "be mad" to "bemad")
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
        val host = runCatching { URI(url).host?.lowercase() }.getOrNull() ?: return false
        if (Regex("""^\d{1,3}(\.\d{1,3}){3}$""").matches(host)) return false
        return listOf("github.io", "githubusercontent.com", "jsdelivr.net", "pages.dev", "netlify.app", "vercel.app", "workers.dev").none { host == it || host.endsWith(".$it") }
    }

    private fun norm(n: String) = cleanName(n).lowercase().replace(Regex("""\s*\((spain|españa)\)"""), "").replace(Regex("""\s+hd$"""), "").replace(Regex("[^a-z0-9ñ]"), "")

    /** Añade a la lista de España: Atresmedia (abre Atresplayer) y los canales que no estén ya (gratuitos, locales, temáticos). */
    private fun withExtras(base: List<Channel>, m3u: String): List<Channel> {
        if (base.isEmpty()) return base
        val out = base.toMutableList()
        val gen = "Generalistas"
        val at = (out.indexOfFirst { it.name == "La 2" }.takeIf { it >= 0 } ?: out.indexOfFirst { it.group == gen }.coerceAtLeast(0)) + 1
        ATRESMEDIA.reversed().forEach { (name, slug, logo) ->
            if (out.none { norm(it.name) == norm(name) }) out.add(at.coerceAtMost(out.size), Channel(name, logo, gen, emptyList(), false, true, app = "https://www.atresplayer.com/directos/$slug/"))
        }
        if (m3u.isNotBlank()) {
            val known = out.map { norm(it.name) }.toHashSet()
            val fastHosts = listOf("jmp2.uk", "pluto.tv", "rakuten.tv", "amagi.tv", "samsung", "wurl.", "plex.tv")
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
                Channel(cleanName(f.name), f.logo, if (free) FREE_GROUP else MORE_GROUP, items.map { it.url }.distinct(), false,
                    f.name.contains("Geo-blocked"), part = f.name.contains("Not 24/7"))
            }.sortedBy { it.name.lowercase() }
            out += extra.filter { it.group == FREE_GROUP } + extra.filter { it.group == MORE_GROUP }
        }
        return out.distinctBy { it.id }
    }

    /** Debajo del nombre, lo que se emite ahora (si hay guía) o la categoría. */
    fun itemFor(ch: Channel) = Item(ch.urls.first(), ch.name, Epg.now(ch.epg)?.title ?: ch.subtitle, video = !ch.radio, remote = true, live = true, art = ch.logo, alts = ch.urls.drop(1), epg = ch.epg)

    // ---- Lista mundial (iptv-org) ----
    val WORLD_GROUPS = linkedMapOf(
        "Sports" to ("Deportes" to "Sports"), "News" to ("Noticias" to "News"), "General" to ("Generalistas" to "General"), "Movies" to ("Cine" to "Movies"),
        "Series" to ("Series" to "Series"), "Entertainment" to ("Entretenimiento" to "Entertainment"), "Music" to ("Música" to "Music"), "Kids" to ("Infantil" to "Kids"),
        "Animation" to ("Animación" to "Animation"), "Documentary" to ("Documentales" to "Documentaries"), "Culture" to ("Cultura" to "Culture"), "Education" to ("Educación" to "Education"),
        "Science" to ("Ciencia" to "Science"), "Outdoor" to ("Naturaleza" to "Outdoor"), "Travel" to ("Viajes" to "Travel"), "Lifestyle" to ("Estilo de vida" to "Lifestyle"),
        "Cooking" to ("Cocina" to "Cooking"), "Comedy" to ("Humor" to "Comedy"), "Classic" to ("Clásicos" to "Classics"), "Family" to ("Familia" to "Family"), "Auto" to ("Motor" to "Motor"),
        "Business" to ("Economía" to "Business"), "Weather" to ("El tiempo" to "Weather"), "Legislative" to ("Parlamentos" to "Parliaments"), "Public" to ("Públicos" to "Public"),
        "Religious" to ("Religión" to "Religion"),
    )
    const val WORLD_SPORTS_ALL = "Deportes · otros idiomas"
    private val labelsEn: Map<String, String> = WORLD_GROUPS.values.associate { it.first to it.second } + mapOf(WORLD_SPORTS_ALL to "Sports · other languages", "Otros" to "Other",
        FREE_GROUP to "Free channels", MORE_GROUP to "More Spanish channels")
    fun groupLabel(g: String) = if (isSpanish) g else labelsEn[g] ?: g

    suspend fun loadWorld(force: Boolean = false) = worldLock.withLock {
        withContext(Dispatchers.IO) {
            val spaFile = File(dir, "world-spa.m3u"); val sportsFile = File(dir, "world-sports.m3u")
            if (world.value.isEmpty()) runCatching { if (spaFile.exists()) world.value = parseWorld(spaFile.readText(), if (sportsFile.exists()) sportsFile.readText() else "") }
            val maxAge = if (Settings.values.value.dataSaver) 3 * 24 * 3600_000L else 24 * 3600_000L
            if (!force && world.value.isNotEmpty() && System.currentTimeMillis() - spaFile.lastModified() < maxAge) return@withContext
            worldLoading.value = true
            try {
                val spa = fetch("https://iptv-org.github.io/iptv/languages/spa.m3u")
                val sports = runCatching { fetch("https://iptv-org.github.io/iptv/categories/sports.m3u") }.getOrDefault("")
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
                    out += M3uItem(i.substringAfterLast("\",", i.substringAfterLast(',')).trim(), attr("tvg-logo").takeIf { it.startsWith("http") },
                        attr("group-title").split(';').map { it.trim() }.filter { it.isNotEmpty() }, attr("tvg-id"), line, HashMap(extra))
                    info = null
                }
            }
        }
        return out
    }

    private fun cleanName(n: String) = n.replace(Regex("""\s*\[[^\]]*\]"""), "").replace(Regex("""\s*\((\d{3,4}[pi]|\d+K)\)"""), "").trim()

    private fun parseWorld(spa: String, sports: String): List<Channel> {
        val all = parseM3u(spa).map { it to false } + parseM3u(sports).map { it to true }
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
            items.forEach { if (it.headers.isNotEmpty()) headers[it.url] = it.headers }
            val cat = first.cats.firstOrNull { it in WORLD_GROUPS }
            val group = when { key !in inSpa -> WORLD_SPORTS_ALL; cat != null -> WORLD_GROUPS.getValue(cat).first; else -> "Otros" }
            val country = first.tvgId.substringBefore('@').substringAfterLast('.', "").uppercase().takeIf { it.length == 2 }
            out += Channel(cleanName(first.name), first.logo, group, items.map { it.url }.distinct(), false, first.name.contains("Geo-blocked"),
                world = true, country = country, part = first.name.contains("Not 24/7"))
        }
        val order = WORLD_GROUPS.values.map { it.first } + WORLD_SPORTS_ALL + "Otros"
        return out.distinctBy { it.id }.sortedWith(compareBy({ order.indexOf(it.group) }, { it.name.lowercase() }))
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun LiveTvScreen(onPlay: (List<Item>, Int) -> Unit) {
    val tv by LiveTv.tv.collectAsState()
    val radio by LiveTv.radio.collectAsState()
    val world by LiveTv.world.collectAsState()
    val worldLoading by LiveTv.worldLoading.collectAsState()
    val epgVersion by Epg.version.collectAsState()
    val loading0 by LiveTv.loading.collectAsState()
    val failed by LiveTv.failed.collectAsState()
    val favs by LiveTv.favorites.collectAsState()
    var mode by remember { mutableStateOf(LiveTv.mode.takeIf { it in listOf("tv", "world", "radio") } ?: "tv") }
    val loading = if (mode == "world") worldLoading else loading0
    var guide by remember { mutableStateOf<LiveTv.Channel?>(null) }
    var minute by remember { mutableStateOf(0L) }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(60_000); minute++ } }
    var group by remember { mutableStateOf(LiveTv.lastGroup) }
    var query by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { LiveTv.load(); Epg.load(File(System.getProperty("user.home"), ".zeroplayer/tdt"), if (Settings.values.value.dataSaver) 48 * 3600_000L else 20 * 3600_000L) }
    LaunchedEffect(mode) { if (mode == "world") LiveTv.loadWorld() }

    val all = when (mode) { "radio" -> radio; "world" -> world; else -> tv }
    val groups = remember(all) { all.map { it.group }.distinct() }
    val current = when {
        group == "★" && all.any { it.id in favs } -> "★"
        group in groups -> group
        all.any { it.id in favs } -> "★"
        else -> groups.firstOrNull().orEmpty()
    }
    val shown = remember(all, current, query, favs) {
        val q = query.trim().lowercase()
        if (q.isNotEmpty()) all.filter { q in it.name.lowercase() || q in it.group.lowercase() }
        else if (current == "★") all.filter { it.id in favs } else all.filter { it.group == current }
    }
    // Atresmedia y Mediaset solo emiten en su web/app: se abre en el navegador. El resto se reproduce aquí (sin esos en la lista de canales).
    fun playChannel(ch: LiveTv.Channel) {
        ch.app?.let { url -> runCatching { java.awt.Desktop.getDesktop().browse(URI(url)) }; return }
        val list = shown.filter { it.app == null }
        onPlay(list.map(LiveTv::itemFor), list.indexOf(ch).coerceAtLeast(0))
    }

    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize()) {
        val modes = listOf("tv", "world", "radio")
        Header(
            when (mode) { "radio" -> t("Radio en directo", "Live radio"); "world" -> t("TV del mundo", "World TV"); else -> t("TV en directo", "Live TV") },
            (if (mode == "world") t("{0} canales en español y deportes de todo el mundo", "{0} Spanish-language and sports channels worldwide")
            else t("{0} canales · España e internacionales", "{0} channels · Spain and international")).replace("{0}", all.size.toString()), query, { query = it },
        ) {
            if (loading) SpinningCookie(28.dp)
            Segmented(listOf(t("España", "Spain"), t("Mundo", "World"), t("Radio", "Radio")), modes.indexOf(mode)) { mode = modes[it]; LiveTv.mode = mode }
            Spacer(Modifier.width(8.dp))
            PillButton(t("Actualizar", "Refresh"), Icons.Rounded.Refresh, { scope.launch {
                if (mode == "world") LiveTv.loadWorld(force = true) else LiveTv.load(force = true)
                Epg.load(File(System.getProperty("user.home"), ".zeroplayer/tdt"), 0)
            } }, primary = false)
        }
        if (query.isBlank()) {
            // Categorías en una fila que se desliza (rueda del ratón o flechas), con la elegida siempre a la vista.
            val chips = (if (all.any { it.id in favs }) listOf("★") else emptyList()) + groups
            val rowState = androidx.compose.foundation.lazy.rememberLazyListState()
            LaunchedEffect(current, chips.size) { chips.indexOf(current).takeIf { it >= 0 }?.let { i -> if (rowState.layoutInfo.visibleItemsInfo.none { it.index == i && it.offset >= 0 && it.offset + it.size <= rowState.layoutInfo.viewportEndOffset }) rowState.animateScrollToItem((i - 1).coerceAtLeast(0)) } }
            Box(Modifier.fillMaxWidth().padding(start = 32.dp, end = 32.dp, bottom = 14.dp)) {
                androidx.compose.foundation.lazy.LazyRow(Modifier.fillMaxWidth().onPointerEvent(PointerEventType.Scroll) { e ->
                    // La rueda normal del ratón también mueve la fila.
                    val d = e.changes.firstOrNull()?.scrollDelta ?: return@onPointerEvent
                    val amount = if (d.x != 0f) d.x else d.y
                    if (amount != 0f) { scope.launch { rowState.scrollBy(amount * 80f) }; e.changes.forEach { it.consume() } }
                }, rowState, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(chips.size, key = { chips[it] }) { i ->
                        val g = chips[i]
                        GroupChip(if (g == "★") "★ " + t("Favoritos", "Favorites") else LiveTv.groupLabel(g), current == g) { group = g; LiveTv.lastGroup = g }
                    }
                }
                val bg = MaterialTheme.colorScheme.background
                if (rowState.canScrollBackward) Row(Modifier.align(Alignment.CenterStart).background(Brush.horizontalGradient(listOf(bg, bg, Color.Transparent))).padding(end = 24.dp)) {
                    RoundIcon(Icons.Rounded.ChevronLeft, t("Anteriores", "Previous"), { scope.launch { rowState.animateScrollBy(-500f) } }, size = 34.dp)
                }
                if (rowState.canScrollForward) Row(Modifier.align(Alignment.CenterEnd).background(Brush.horizontalGradient(listOf(Color.Transparent, bg, bg))).padding(start = 24.dp)) {
                    RoundIcon(Icons.Rounded.ChevronRight, t("Siguientes", "Next"), { scope.launch { rowState.animateScrollBy(500f) } }, size = 34.dp)
                }
            }
        }
        if (all.isEmpty()) {
            if ((failed || mode == "world") && !loading) EmptyState(Icons.Rounded.LiveTv, t("No se pudo cargar la lista de canales", "Couldn't load the channel list"), t("Comprueba la conexión y pulsa Actualizar", "Check your connection and press Refresh"))
            else LoadingState(t("Cargando canales…", "Loading channels…"))
            return@Column
        }
        LazyVerticalGrid(GridCells.Adaptive(190.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 32.dp, end = 32.dp, bottom = 110.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            items(shown, key = { it.id }) { ch ->
                val now = remember(ch.epg, epgVersion, minute) { Epg.now(ch.epg) }
                Box(Modifier.staggerIn(shown.indexOf(ch))) { ChannelCard(ch, ch.id in favs, now, { LiveTv.toggleFavorite(ch) }, { guide = ch }) { playChannel(ch) } }
            }
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(if (mode == "world") t("Lista mundial de iptv-org (github.com/iptv-org/iptv), canales públicos de libre acceso. Algunos no emiten las 24 horas o solo se ven desde su país. ZeroPlayer no aloja ninguna emisión.",
                    "World list by iptv-org (github.com/iptv-org/iptv), free public channels. Some don't broadcast 24/7 or only work from their country. ZeroPlayer hosts no streams.")
                    else t("Lista de canales de TDTChannels (github.com/LaQuay/TDTChannels). Algunos canales solo se ven desde España. ZeroPlayer no aloja ninguna emisión.",
                    "Channel list by TDTChannels (github.com/LaQuay/TDTChannels). Some channels only work from Spain. ZeroPlayer hosts no streams."),
                    Modifier.padding(top = 10.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    guide?.let { ch -> GuideDialog(ch, { guide = null }) { guide = null; playChannel(ch) } }
    }
}

/** Programación de un canal (botón de la guía en la tarjeta). */
@Composable
private fun GuideDialog(ch: LiveTv.Channel, onDismiss: () -> Unit, onWatch: () -> Unit) {
    val shows = remember(ch.epg) { Epg.upcoming(ch.epg, 14) }
    Box(Modifier.fillMaxSize().background(Color(0x99000000)).clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null, onClick = onDismiss), contentAlignment = Alignment.Center) {
        Column(Modifier.width(460.dp).clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null) {}.padding(22.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(ch.name, style = MaterialTheme.typography.titleLarge)
                    Text(t("Programación", "Schedule"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                RoundIcon(Icons.Rounded.Close, t("Cerrar", "Close"), onDismiss, size = 36.dp)
            }
            Spacer(Modifier.height(12.dp))
            if (shows.isEmpty()) Text(t("No hay guía para este canal ahora mismo.", "No schedule for this channel right now."), style = MaterialTheme.typography.bodyMedium)
            shows.forEachIndexed { i, sh ->
                val nowOn = i == 0 && sh.start <= System.currentTimeMillis()
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(if (nowOn) MaterialTheme.colorScheme.primary.copy(alpha = 0.18f) else Color.Transparent).padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(Epg.hhmm(sh.start), Modifier.width(54.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    Text(sh.title, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (nowOn) Text(t("AHORA", "NOW"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
            }
            Spacer(Modifier.height(14.dp))
            PillButton(t("Ver ahora", "Watch now"), Icons.Rounded.LiveTv, onWatch)
        }
    }
}

@Composable
private fun GroupChip(text: String, selected: Boolean, onClick: () -> Unit) {
    val bg by animateColorAsState(if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh)
    Text(text, Modifier.clip(RoundedCornerShape(50)).background(bg).pointerHoverIcon(Hand).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 7.dp),
        style = MaterialTheme.typography.labelLarge, color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun ChannelCard(ch: LiveTv.Channel, favorite: Boolean, now: Epg.Show?, onFavorite: () -> Unit, onGuide: () -> Unit, onClick: () -> Unit) {
    val logo = rememberArt(ch.logo)
    Column(Modifier.clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surfaceContainer).pointerHoverIcon(Hand).clickable(onClick = onClick).padding(12.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(1.7f).clip(RoundedCornerShape(14.dp)).background(Color.White), contentAlignment = Alignment.Center) {
            if (logo != null) Image(logo, null, Modifier.fillMaxSize().padding(12.dp), contentScale = ContentScale.Fit)
            else Icon(if (ch.radio) Icons.Rounded.Radio else Icons.Rounded.LiveTv, null, Modifier.size(34.dp), tint = Color(0xFF9AA39D))
            ch.appName?.let { a -> Text(a.uppercase(), Modifier.align(Alignment.TopEnd).padding(8.dp).clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.tertiary).padding(horizontal = 6.dp, vertical = 1.dp),
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onTertiary) }
            if (ch.part && ch.app == null) Text(t("A RATOS", "PART-TIME"), Modifier.align(Alignment.TopEnd).padding(8.dp).clip(RoundedCornerShape(50)).background(Color(0xFF5F6368)).padding(horizontal = 6.dp, vertical = 1.dp),
                style = MaterialTheme.typography.labelSmall, color = Color.White)
            Text(t("DIRECTO", "LIVE"), Modifier.align(Alignment.TopStart).padding(8.dp).clip(RoundedCornerShape(50)).background(Color(0xFFE53935)).padding(horizontal = 6.dp, vertical = 1.dp),
                style = MaterialTheme.typography.labelSmall, color = Color.White)
        }
        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(ch.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (now != null) Text(now.title, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                else if (ch.appName != null) Text(t("Se abre en {0}", "Opens in {0}").replace("{0}", ch.appName!!), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary, maxLines = 1)
                else Text(ch.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (ch.epg != null) Icon(Icons.Rounded.CalendarMonth, t("Programación", "Schedule"),
                Modifier.size(34.dp).clip(RoundedCornerShape(50)).pointerHoverIcon(Hand).clickable(onClick = onGuide).padding(7.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Icon(if (favorite) Icons.Rounded.Star else Icons.Rounded.StarBorder, t("Favorito", "Favorite"),
                Modifier.size(34.dp).clip(RoundedCornerShape(50)).pointerHoverIcon(Hand).clickable(onClick = onFavorite).padding(6.dp),
                tint = if (favorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
