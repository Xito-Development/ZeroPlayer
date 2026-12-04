package dev.xito.player.desktop

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/**
 * YouTube Music en Windows: inicio, explorar (novedades, listas de éxitos, géneros), búsqueda, álbumes, listas,
 * artistas y radio. Habla con la misma API que la web de YouTube Music (igual que en Android).
 */
object YtMusic {
    data class Track(val id: String, val title: String, val artists: String, val album: String = "", val durationSec: Long = 0, val thumb: String? = null, val video: Boolean = false, val artistIds: List<String> = emptyList()) {
        val url get() = "https://music.youtube.com/watch?v=$id"
        fun item() = Item(url, title, artists.ifBlank { null }, video = false, remote = true, art = thumb ?: "https://i.ytimg.com/vi/$id/hqdefault.jpg")
    }

    enum class Kind { ALBUM, PLAYLIST, ARTIST, OTHER }
    data class Collection(val browseId: String, val title: String, val subtitle: String, val thumb: String?, val kind: Kind)
    data class Nav(val title: String, val browseId: String, val params: String? = null, val color: Long? = null)
    data class Shelf(val title: String, val tracks: List<Track>, val collections: List<Collection>, val buttons: List<Nav> = emptyList(), val more: Nav? = null)
    data class Results(val tracks: List<Track>, val collections: List<Collection>, val filters: List<Pair<String, String>>)
    data class Page(val title: String, val subtitle: String, val thumb: String?, val tracks: List<Track>)

    /** ¿Es una canción de YouTube Music? (para la radio al acabar la cola). */
    fun idOf(item: Item?): String? = item?.location?.takeIf { it.startsWith("https://music.youtube.com/watch?v=") }?.substringAfter("v=")?.take(11)

    private const val BASE = "https://music.youtube.com/youtubei/v1/"
    private const val ORIGIN = "https://music.youtube.com"
    private const val CLIENT_VERSION = "1.20251110.01.00"
    private const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    @Volatile private var visitorData: String? = null

    private fun post(endpoint: String, body: JSONObject): JSONObject {
        val lang = Locale.getDefault().language.ifBlank { "es" }
        val country = Locale.getDefault().country.ifBlank { "ES" }
        val client = JSONObject().put("clientName", "WEB_REMIX").put("clientVersion", CLIENT_VERSION).put("hl", lang).put("gl", country)
        visitorData?.let { client.put("visitorData", it) }
        body.put("context", JSONObject().put("client", client))
        val c = URL("$BASE$endpoint?prettyPrint=false").openConnection() as HttpURLConnection
        c.requestMethod = "POST"; c.doOutput = true; c.connectTimeout = 10_000; c.readTimeout = 20_000
        c.setRequestProperty("Content-Type", "application/json")
        c.setRequestProperty("User-Agent", UA)
        c.setRequestProperty("Origin", ORIGIN)
        c.setRequestProperty("Referer", "$ORIGIN/")
        c.setRequestProperty("X-YouTube-Client-Name", "67")
        c.setRequestProperty("X-YouTube-Client-Version", CLIENT_VERSION)
        visitorData?.let { c.setRequestProperty("X-Goog-Visitor-Id", it) }
        c.outputStream.use { it.write(body.toString().toByteArray()) }
        val code = c.responseCode
        val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
        if (code !in 200..299) throw IllegalStateException(t("YouTube Music no responde", "YouTube Music isn't responding") + " (HTTP $code)")
        val o = JSONObject(text)
        o.optJSONObject("responseContext")?.optString("visitorData")?.takeIf { it.isNotBlank() }?.let { visitorData = it }
        return o
    }

    // ------------------------------------------------------------------ Lectura de respuestas

    private fun walk(o: Any?, key: String, out: MutableList<JSONObject>) {
        when (o) {
            is JSONObject -> {
                val it = o.keys()
                while (it.hasNext()) {
                    val k = it.next()
                    val v = o.opt(k)
                    if (k == key && v is JSONObject) out += v
                    walk(v, key, out)
                }
            }
            is JSONArray -> for (i in 0 until o.length()) walk(o.opt(i), key, out)
        }
    }

    private fun find(o: Any?, key: String): List<JSONObject> = ArrayList<JSONObject>().also { walk(o, key, it) }

    private fun runs(o: JSONObject?): JSONArray? = o?.optJSONArray("runs")
    private fun text(o: JSONObject?): String {
        val r = runs(o) ?: return o?.optString("simpleText").orEmpty()
        return buildString { for (i in 0 until r.length()) append(r.optJSONObject(i)?.optString("text").orEmpty()) }
    }

    private fun pageType(run: JSONObject?): String? = run?.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")
        ?.optJSONObject("browseEndpointContextSupportedConfigs")?.optJSONObject("browseEndpointContextMusicConfig")?.optString("pageType")

    private fun bestThumb(o: JSONObject?): String? {
        if (o == null) return null
        val urls = ArrayList<Pair<Int, String>>()
        fun scan(x: Any?) {
            when (x) {
                is JSONObject -> {
                    x.optJSONArray("thumbnails")?.let { a -> for (i in 0 until a.length()) a.optJSONObject(i)?.let { t -> urls += t.optInt("width") to t.optString("url") } }
                    val it = x.keys()
                    while (it.hasNext()) { val k = it.next(); if (k != "thumbnails") scan(x.opt(k)) }
                }
                is JSONArray -> for (i in 0 until x.length()) scan(x.opt(i))
            }
        }
        scan(o)
        val url = urls.maxByOrNull { it.first }?.second?.takeIf { it.isNotBlank() } ?: return null
        return upscale(if (url.startsWith("//")) "https:$url" else url)
    }

    /** Carátula grande: en las de Google se pide 544 px en lugar de 60–120. */
    private fun upscale(url: String): String =
        if (url.contains("googleusercontent.com") || url.contains("ggpht.com")) url.replace(Regex("=w\\d+-h\\d+[^&]*$"), "=w544-h544-l90-rj").replace(Regex("=s\\d+[^&]*$"), "=s544")
        else url

    // Palabras que YouTube Music pone delante («Canción • Artista • …») en los idiomas de la app.
    private val labels = setOf(
        "canción", "song", "vídeo", "video", "álbum", "album", "sencillo", "single", "ep", "lista", "playlist", "artista", "artist",
        "episodio", "episode", "pódcast", "podcast", "perfil", "profile", "música", "music", "titre", "chanson", "vidéo", "artiste",
        "liste de lecture", "épisode", "profil", "titel", "lied", "künstler", "künstlerin", "folge", "brano", "canzone", "profilo",
        "faixa", "emisora", "station", "audiolibro", "audiobook", "livre audio", "hörbuch", "audiolivro",
    )
    // Lo que une a varios artistas en un mismo trozo («A, B y C», «A & B», «A x B»…).
    private val joiners = setOf(",", "&", "y", "and", "e", "et", "und", "x", "con", "with", "feat.", "ft.", "·")

    /** «Artista - Topic» (canales automáticos de YouTube) → «Artista». */
    private fun cleanName(s: String) = s.trim().removeSuffix(" - Topic").removeSuffix(" – Topic").trim()

    private val statWords = listOf(
        "visualiza", "view", "reproduc", "play", "vue", "aufruf", "wiedergab", "visualizza", "riproduz", "visualiza", "suscript",
        "subscri", "abonn", "abonnent", "iscritt", "inscrit", "oyente", "listener", "usuario", "user", "utilisateur", "nutzer", "utent", "ouvinte", "auditeur", "hörer", "ascoltator",
    )

    /** ¿Es un trozo de estadísticas («1,2 M de visualizaciones», «3 K plays», «2024»…)? */
    private fun isStat(t: String): Boolean {
        val s = t.trim().lowercase()
        if (Regex("^(19|20)\\d{2}$").matches(s)) return true
        return s.firstOrNull()?.isDigit() == true && statWords.any { s.contains(it) }
    }

    private fun parseDuration(s: String): Long? {
        if (!Regex("^\\d{1,2}(:\\d{2}){1,2}$").matches(s.trim())) return null
        return s.trim().split(':').fold(0L) { acc, p -> acc * 60 + (p.toLongOrNull() ?: 0) }
    }

    private fun videoType(o: JSONObject): String? = find(o, "watchEndpointMusicConfig").firstOrNull()?.optString("musicVideoType")

    /**
     * Artistas, álbum y duración a partir de los trozos de texto de una fila. YouTube Music los separa con « • »:
     * «Canción • A, B y C • Álbum • 3:12». Del trozo de los artistas se cogen todos los nombres, también los que no
     * llevan enlace (antes se perdían: «longleggss y redbull» salía solo como «longleggss»).
     */
    private fun splitMeta(allRuns: List<JSONObject>): Triple<String, String, Long> {
        val segs = ArrayList<MutableList<JSONObject>>().apply { add(ArrayList()) }
        for (r in allRuns) {
            val t = r.optString("text")
            if (t.trim() == "•" || t.trim() == "·" && pageType(r) == null && t.length <= 3) add(segs, ArrayList()) else segs.last() += r
        }
        var album = ""
        var dur = 0L
        var artistSeg: List<JSONObject>? = null
        for (seg in segs) {
            if (seg.isEmpty()) continue
            val joined = seg.joinToString("") { it.optString("text") }.trim()
            val types = seg.mapNotNull { pageType(it) }
            when {
                "MUSIC_PAGE_TYPE_ALBUM" in types -> album = seg.first { pageType(it) == "MUSIC_PAGE_TYPE_ALBUM" }.optString("text").trim()
                parseDuration(joined) != null -> dur = parseDuration(joined)!!
                types.any { it == "MUSIC_PAGE_TYPE_ARTIST" || it == "MUSIC_PAGE_TYPE_USER_CHANNEL" } -> if (artistSeg == null || artistSeg.none { pageType(it) != null }) artistSeg = seg
                artistSeg == null && joined.lowercase() !in labels && !isStat(joined) -> artistSeg = seg
            }
        }
        val names = ArrayList<String>()
        val seg = artistSeg
        if (seg != null && seg.none { pageType(it) != null }) names += cleanName(seg.joinToString("") { it.optString("text") })
        else seg?.forEach { r ->
            val t = r.optString("text")
            val ty = pageType(r)
            if (ty == "MUSIC_PAGE_TYPE_ALBUM") return@forEach
            if (ty != null) { names += cleanName(t); return@forEach }
            // Un trozo sin enlace puede ser «, » o « y » (separador) o un nombre (o varios: «A, B»).
            t.split(Regex("\\s*,\\s*|\\s+&\\s+|\\s+(?:y|and|e|et|und|x|con|with|feat\\.|ft\\.)\\s+"))
                .map { it.trim() }.filter { it.isNotBlank() && it.lowercase() !in joiners }.forEach { names += cleanName(it) }
        }
        return Triple(names.filter { it.isNotBlank() }.distinct().joinToString(", "), album, dur)
    }

    private fun <T> add(l: MutableList<T>, v: T) { l += v }

    /** Ids de los artistas con enlace de una fila (2.26: dos artistas con el mismo nombre ya no se mezclan). */
    private fun artistIdsOf(runs: List<JSONObject>): List<String> = runs.filter { pageType(it) == "MUSIC_PAGE_TYPE_ARTIST" || pageType(it) == "MUSIC_PAGE_TYPE_USER_CHANNEL" }
        .mapNotNull { it.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")?.optString("browseId")?.takeIf { id -> id.isNotBlank() } }.distinct()


    private val junk = Regex(
        "\\s*[(\\[](?:[^)\\]]*\\b(?:official|oficial|offizielles|officiel|ufficiale|video|vídeo|vidéo|videoclip|clip|audio|lyrics?|letra|paroles|testo|visuali[sz]er|mv|m/v|hd|hq|4k)\\b[^)\\]]*)[)\\]]",
        RegexOption.IGNORE_CASE,
    )

    /**
     * Vídeos musicales subidos como «Artista - Canción (Official Video)»: se separa el artista del título y se quita la
     * coletilla, sobre todo cuando el canal no es el del artista (Trap Nation, VEVO, discográficas…).
     */
    private fun cleanVideo(t: Track, channelOnly: Boolean): Track {
        var title = junk.replace(t.title, "").trim().ifBlank { t.title }
        var artists = t.artists
        val m = Regex("^(.{1,80}?)\\s+[-–—]\\s+(.+)$").find(title)
        if (m != null) {
            val (left, right) = m.destructured
            fun norm(s: String) = s.lowercase().replace(Regex("vevo$|official$|music$|records$"), "").replace(Regex("[^\\p{L}\\p{N}]+"), "")
            val a = norm(artists); val l = norm(left)
            if (channelOnly || a.isEmpty() || (l.isNotEmpty() && (a.contains(l) || l.contains(a)))) {
                artists = if (channelOnly || a.isEmpty() || l.contains(a)) left.trim() else artists
                title = right.trim()
            }
        }
        artists = artists.removeSuffix("VEVO").trim().ifBlank { t.artists }
        return if (title == t.title && artists == t.artists) t else t.copy(title = title, artists = artists)
    }

    /** Pule los datos de un vídeo musical (los de canciones «de verdad» ya vienen bien). */
    private fun polish(t: Track, runs: List<JSONObject>): Track {
        if (!t.video) return t
        val channelOnly = runs.none { pageType(it) == "MUSIC_PAGE_TYPE_ARTIST" }
        return cleanVideo(t, channelOnly)
    }

    private fun parseListItem(r: JSONObject, fallbackThumb: String? = null, fallbackAlbum: String = ""): Any? {
        val flex = r.optJSONArray("flexColumns") ?: return null
        val cols = (0 until flex.length()).mapNotNull { flex.optJSONObject(it)?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")?.optJSONObject("text") }
        if (cols.isEmpty()) return null
        val title = text(cols[0]).trim()
        val metaRuns = ArrayList<JSONObject>()
        // Cada columna (artistas, álbum, duración) es un trozo aparte: se separan como hace YouTube Music con « • ».
        val sep = { JSONObject().put("text", " • ") }
        cols.drop(1).forEach { c -> metaRuns += sep(); runs(c)?.let { a -> for (i in 0 until a.length()) a.optJSONObject(i)?.let(metaRuns::add) } }
        r.optJSONArray("fixedColumns")?.let { fx ->
            for (i in 0 until fx.length()) { metaRuns += sep(); runs(fx.optJSONObject(i)?.optJSONObject("musicResponsiveListItemFixedColumnRenderer")?.optJSONObject("text"))?.let { a -> for (j in 0 until a.length()) a.optJSONObject(j)?.let(metaRuns::add) } }
        }
        val videoId = r.optJSONObject("playlistItemData")?.optString("videoId")?.takeIf { it.isNotBlank() }
            ?: find(r.optJSONObject("overlay"), "watchEndpoint").firstOrNull()?.optString("videoId")?.takeIf { it.isNotBlank() }
            ?: runs(cols[0])?.optJSONObject(0)?.optJSONObject("navigationEndpoint")?.optJSONObject("watchEndpoint")?.optString("videoId")?.takeIf { it.isNotBlank() }
        val thumb = bestThumb(r.optJSONObject("thumbnail")) ?: fallbackThumb
        if (videoId != null) {
            val (artists, album, dur) = splitMeta(metaRuns)
            val vt = videoType(r)
            return polish(Track(videoId, title, artists, album.ifBlank { fallbackAlbum }, dur, thumb, video = vt != null && vt != "MUSIC_VIDEO_TYPE_ATV"), metaRuns).copy(artistIds = artistIdsOf(metaRuns))
        }
        val be = r.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint") ?: return null
        return collectionOf(be, title, metaRuns.joinToString("") { it.optString("text") }.split("•").map { it.trim() }.filter { it.isNotBlank() }.joinToString(" • "), thumb)
    }

    private fun collectionOf(be: JSONObject, title: String, subtitle: String, thumb: String?): Collection? {
        val id = be.optString("browseId").takeIf { it.isNotBlank() } ?: return null
        val pt = be.optJSONObject("browseEndpointContextSupportedConfigs")?.optJSONObject("browseEndpointContextMusicConfig")?.optString("pageType").orEmpty()
        val kind = when (pt) {
            "MUSIC_PAGE_TYPE_ALBUM", "MUSIC_PAGE_TYPE_AUDIOBOOK" -> Kind.ALBUM
            "MUSIC_PAGE_TYPE_PLAYLIST" -> Kind.PLAYLIST
            "MUSIC_PAGE_TYPE_ARTIST" -> Kind.ARTIST
            else -> if (id.startsWith("VL") || id.startsWith("MPRE")) Kind.PLAYLIST else Kind.OTHER
        }
        if (kind == Kind.OTHER) return null
        return Collection(id, title, subtitle, thumb, kind)
    }

    private fun parseTwoRow(r: JSONObject): Any? {
        val titleRuns = runs(r.optJSONObject("title"))
        val title = text(r.optJSONObject("title")).trim()
        val subtitleRuns = runs(r.optJSONObject("subtitle"))
        val sub = ArrayList<JSONObject>().also { l -> subtitleRuns?.let { a -> for (i in 0 until a.length()) a.optJSONObject(i)?.let(l::add) } }
        val thumb = bestThumb(r.optJSONObject("thumbnailRenderer"))
        val nav = r.optJSONObject("navigationEndpoint") ?: titleRuns?.optJSONObject(0)?.optJSONObject("navigationEndpoint")
        nav?.optJSONObject("watchEndpoint")?.optString("videoId")?.takeIf { it.isNotBlank() }?.let { id ->
            val (artists, album, dur) = splitMeta(sub)
            val vt = videoType(r)
            return polish(Track(id, title, artists, album, dur, thumb, video = vt != null && vt != "MUSIC_VIDEO_TYPE_ATV"), sub).copy(artistIds = artistIdsOf(sub))
        }
        val be = nav?.optJSONObject("browseEndpoint") ?: return null
        return collectionOf(be, title, sub.joinToString("") { it.optString("text") }, thumb)
    }

    private fun parsePanel(r: JSONObject): Track? {
        val id = r.optString("videoId").takeIf { it.isNotBlank() } ?: return null
        val by = ArrayList<JSONObject>().also { l -> runs(r.optJSONObject("longBylineText"))?.let { a -> for (i in 0 until a.length()) a.optJSONObject(i)?.let(l::add) } }
        val (artists, album, _) = splitMeta(by)
        val dur = parseDuration(text(r.optJSONObject("lengthText"))) ?: 0
        val vt = videoType(r)
        return polish(Track(id, text(r.optJSONObject("title")).trim(), artists, album, dur, bestThumb(r), video = vt != null && vt != "MUSIC_VIDEO_TYPE_ATV"), by).copy(artistIds = artistIdsOf(by))
    }

    /** Episodio de pódcast (fila de varias líneas). */
    private fun parseMultiRow(r: JSONObject): Track? {
        val id = find(r.optJSONObject("onTap"), "watchEndpoint").firstOrNull()?.optString("videoId")?.takeIf { it.isNotBlank() }
            ?: find(r, "watchEndpoint").firstOrNull()?.optString("videoId")?.takeIf { it.isNotBlank() } ?: return null
        val sub = ArrayList<JSONObject>().also { l -> runs(r.optJSONObject("subtitle"))?.let { a -> for (i in 0 until a.length()) a.optJSONObject(i)?.let(l::add) } }
        val by = sub.firstOrNull { pageType(it) != null }?.optString("text") ?: text(r.optJSONObject("subtitle")).split(" • ").lastOrNull().orEmpty()
        return Track(id, text(r.optJSONObject("title")).trim(), by.trim(), "", 0, bestThumb(r.optJSONObject("thumbnail")))
    }

    private fun items(o: JSONObject, fallbackThumb: String? = null, fallbackAlbum: String = ""): List<Any> =
        find(o, "musicResponsiveListItemRenderer").mapNotNull { parseListItem(it, fallbackThumb, fallbackAlbum) } +
            find(o, "musicTwoRowItemRenderer").mapNotNull { parseTwoRow(it) } +
            find(o, "musicMultiRowListItemRenderer").mapNotNull { parseMultiRow(it) }

    /** ¿Se enseña esta canción con los filtros de Ajustes (ocultar vídeos y Shorts)? */
    fun visible(t: Track): Boolean = !(t.video && t.durationSec in 1..60)

    private fun navOf(b: JSONObject): Nav? {
        val be = find(b.optJSONObject("clickCommand"), "browseEndpoint").firstOrNull() ?: find(b, "browseEndpoint").firstOrNull() ?: return null
        val id = be.optString("browseId").takeIf { it.isNotBlank() } ?: return null
        val color = b.optJSONObject("solid")?.optLong("leftStripeColor")?.takeIf { it != 0L }
        return Nav(text(b.optJSONObject("buttonText")).trim(), id, be.optString("params").takeIf { it.isNotBlank() }, color)
    }

    private val shelfKeys = setOf("musicCarouselShelfRenderer", "gridRenderer", "musicShelfRenderer")

    /** Estanterías de una página, en el orden en que salen. */
    private fun shelvesOf(o: Any?, out: MutableList<Shelf> = ArrayList()): List<Shelf> {
        when (o) {
            is JSONObject -> {
                val it = o.keys()
                while (it.hasNext()) {
                    val k = it.next()
                    val v = o.opt(k)
                    if (k in shelfKeys && v is JSONObject) shelfOf(k, v)?.let(out::add) else shelvesOf(v, out)
                }
            }
            is JSONArray -> for (i in 0 until o.length()) shelvesOf(o.opt(i), out)
        }
        return out
    }

    private fun shelfOf(kind: String, sh: JSONObject): Shelf? {
        val header = sh.optJSONObject("header")
        val title = when (kind) {
            "musicShelfRenderer" -> text(sh.optJSONObject("title"))
            else -> text(find(header, "title").firstOrNull())
        }.trim()
        val more = find(header, "browseEndpoint").firstOrNull()?.let { be ->
            be.optString("browseId").takeIf { it.isNotBlank() }?.let { Nav(title, it, be.optString("params").takeIf { p -> p.isNotBlank() }) }
        }
        val buttons = find(sh, "musicNavigationButtonRenderer").mapNotNull { navOf(it) }
        val parsed = items(sh)
        val tracks = parsed.filterIsInstance<Track>().filter(::visible).distinctBy { it.id }
        val cols = parsed.filterIsInstance<Collection>().distinctBy { it.browseId }
        if (tracks.isEmpty() && cols.isEmpty() && buttons.isEmpty()) return null
        return Shelf(title, tracks, cols, buttons, more)
    }

    private fun nextToken(o: JSONObject): String? =
        find(o, "continuationCommand").firstNotNullOfOrNull { it.optString("token").takeIf { t -> t.isNotBlank() } }
            ?: find(o, "nextContinuationData").firstNotNullOfOrNull { it.optString("continuation").takeIf { t -> t.isNotBlank() } }

    // ------------------------------------------------------------------ Funciones

    /** Búsqueda. [params] es el filtro (Canciones, Vídeos, Álbumes…) que devuelve la propia búsqueda. */
    suspend fun search(query: String, params: String? = null): Results = withContext(Dispatchers.IO) {
        val body = JSONObject().put("query", query)
        params?.let { body.put("params", java.net.URLDecoder.decode(it, "UTF-8")) }
        val o = post("search", body)
        val all = items(o)
        val tracks = all.filterIsInstance<Track>().distinctBy { it.id }
        // Primero las canciones de verdad, luego los vídeos.
        val sorted = (tracks.filter { !it.video } + tracks.filter { it.video }).filter(::visible)
        val filters = find(o, "chipCloudChipRenderer").mapNotNull { ch ->
            val p = ch.optJSONObject("navigationEndpoint")?.optJSONObject("searchEndpoint")?.optString("params")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            text(ch.optJSONObject("text")).takeIf { it.isNotBlank() }?.let { it to p }
        }
        Results(sorted, all.filterIsInstance<Collection>().distinctBy { it.browseId }, filters)
    }

    /** Sugerencias mientras escribes. */
    suspend fun suggestions(query: String): List<String> = withContext(Dispatchers.IO) {
        runCatching {
            val o = post("music/get_search_suggestions", JSONObject().put("input", query))
            find(o, "searchSuggestionRenderer").map { text(it.optJSONObject("suggestion")) }.filter { it.isNotBlank() }.distinct().take(8)
        }.getOrDefault(emptyList())
    }

    /** Pantalla de inicio de YouTube Music (con tu cuenta, la tuya). */
    suspend fun home(): List<Shelf> = withContext(Dispatchers.IO) {
        val o = post("browse", JSONObject().put("browseId", "FEmusic_home"))
        shelvesOf(o).filter { it.title.isNotBlank() && (it.tracks.isNotEmpty() || it.collections.isNotEmpty()) }
    }

    /** Explorar: botones (Novedades, Listas de éxitos, Estados de ánimo y géneros, Pódcasts) y estanterías. */
    suspend fun explore(): List<Shelf> = withContext(Dispatchers.IO) {
        val o = post("browse", JSONObject().put("browseId", "FEmusic_explore"))
        shelvesOf(o)
    }

    /** Cualquier página de estanterías: novedades, listas de éxitos, un género o estado de ánimo, pódcasts… */
    suspend fun feed(nav: Nav): Pair<String, List<Shelf>> = withContext(Dispatchers.IO) {
        val body = JSONObject().put("browseId", nav.browseId)
        nav.params?.let { body.put("params", it) }
        val o = post("browse", body)
        val header = find(o, "header").firstOrNull()
        val title = text(find(header, "title").firstOrNull()).ifBlank { nav.title }
        title to shelvesOf(o.optJSONObject("contents") ?: o)
    }

    /** Radio: canciones parecidas a [videoId] (lo que suena después en YouTube Music). */
    suspend fun radio(videoId: String): List<Track> = withContext(Dispatchers.IO) {
        val o = post("next", JSONObject().put("videoId", videoId).put("playlistId", "RDAMVM$videoId").put("isAudioOnly", true))
        find(o, "playlistPanelVideoRenderer").mapNotNull { parsePanel(it) }.distinctBy { it.id }.filter(::visible)
    }

    /**
     * Artista (o canal) y álbum de una canción o vídeo, para ir a su página. El artista puede ser un canal
     * de YouTube (Kind.OTHER) si no es un artista de música.
     */
    suspend fun songLinks(videoId: String): Pair<Collection?, Collection?> = withContext(Dispatchers.IO) {
        val o = post("next", JSONObject().put("videoId", videoId).put("isAudioOnly", true))
        val panel = find(o, "playlistPanelVideoRenderer").firstOrNull { it.optString("videoId") == videoId } ?: find(o, "playlistPanelVideoRenderer").firstOrNull()
        var artist: Collection? = null
        var album: Collection? = null
        runs(panel?.optJSONObject("longBylineText"))?.let { a ->
            for (i in 0 until a.length()) {
                val r = a.optJSONObject(i) ?: continue
                val be = r.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint") ?: continue
                val id = be.optString("browseId").takeIf { it.isNotBlank() } ?: continue
                when (pageType(r)) {
                    "MUSIC_PAGE_TYPE_ARTIST" -> if (artist == null) artist = Collection(id, r.optString("text"), "", null, Kind.ARTIST)
                    "MUSIC_PAGE_TYPE_USER_CHANNEL" -> if (artist == null) artist = Collection(id, r.optString("text"), "", null, Kind.OTHER)
                    "MUSIC_PAGE_TYPE_ALBUM", "MUSIC_PAGE_TYPE_AUDIOBOOK" -> if (album == null) album = Collection(id, r.optString("text"), "", null, Kind.ALBUM)
                }
            }
        }
        artist to album
    }

    /** Álbum o lista: título, carátula y canciones (sigue pidiendo páginas hasta [maxTracks]). */
    suspend fun page(browseId: String, maxTracks: Int = 1500): Page = withContext(Dispatchers.IO) {
        val id = when {
            browseId.startsWith("VL") || browseId.startsWith("MPRE") || browseId.startsWith("FE") || browseId.startsWith("UC") -> browseId
            else -> "VL$browseId"
        }
                var o = post("browse", JSONObject().put("browseId", id))
        val header = find(o, "musicResponsiveHeaderRenderer").firstOrNull() ?: find(o, "musicDetailHeaderRenderer").firstOrNull() ?: find(o, "musicImmersiveHeaderRenderer").firstOrNull()
        val title = text(header?.optJSONObject("title")).ifBlank { text(find(o, "title").firstOrNull()) }
        val subtitle = listOf(text(header?.optJSONObject("straplineTextOne")), text(header?.optJSONObject("subtitle"))).filter { it.isNotBlank() }.joinToString(" · ")
        val thumb = bestThumb(header?.optJSONObject("thumbnail"))
        val albumName = if (id.startsWith("MPRE")) title else ""
        val tracks = ArrayList<Track>()
        tracks += items(o, thumb.takeIf { id.startsWith("MPRE") }, albumName).filterIsInstance<Track>()
        var token = nextToken(o)
        var pages = 0
        while (token != null && tracks.size < maxTracks && pages < 30) {
            o = post("browse", JSONObject().put("continuation", token))
            val more = items(o, thumb.takeIf { id.startsWith("MPRE") }, albumName).filterIsInstance<Track>()
            if (more.isEmpty()) break
            tracks += more
            token = nextToken(o)
            pages++
        }
        // En los álbumes las filas no suelen traer el artista: se pone el del disco.
        val albumArtist = if (id.startsWith("MPRE")) (header?.optJSONObject("straplineTextOne")?.let { h -> splitMeta(ArrayList<JSONObject>().also { l -> runs(h)?.let { a -> for (i in 0 until a.length()) a.optJSONObject(i)?.let(l::add) } }).first }.orEmpty()
            .ifBlank { splitMeta(ArrayList<JSONObject>().also { l -> runs(header?.optJSONObject("subtitle"))?.let { a -> for (i in 0 until a.length()) a.optJSONObject(i)?.let(l::add) } }).first }) else ""
        val fixed = if (albumArtist.isBlank()) tracks else tracks.map { if (it.artists.isBlank()) it.copy(artists = albumArtist) else it }
        Page(title, subtitle, thumb, fixed.distinctBy { it.id })
    }

    /** Artista: sus canciones más escuchadas y sus discos. */
    suspend fun artist(browseId: String): Pair<Page, List<Collection>> = withContext(Dispatchers.IO) {
        val o = post("browse", JSONObject().put("browseId", browseId))
        val header = find(o, "musicImmersiveHeaderRenderer").firstOrNull() ?: find(o, "musicVisualHeaderRenderer").firstOrNull()
        val title = text(header?.optJSONObject("title"))
        val thumb = bestThumb(header?.optJSONObject("thumbnail"))
        // La lista «Canciones» completa del artista (el «Ver todo» de sus canciones más escuchadas).
        find(o, "musicShelfRenderer").firstNotNullOfOrNull { sh ->
            val fromTitle = sh.optJSONObject("title")?.optJSONArray("runs")?.optJSONObject(0)?.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")?.optString("browseId")
            val fromBottom = sh.optJSONObject("bottomEndpoint")?.optJSONObject("browseEndpoint")?.optString("browseId")
            listOf(fromTitle, fromBottom).firstOrNull { it != null && it.startsWith("VL") }
        }?.let { songsListOf[browseId] = it }
        val all = items(o)
        // Sus estanterías (álbumes, sencillos, listas, vídeos…) con su «Ver todo» para abrir la lista completa.
        artistShelvesOf[browseId] = shelvesOf(o).filter { it.collections.isNotEmpty() && it.title.isNotBlank() }
        Page(title, "", thumb, all.filterIsInstance<Track>().distinctBy { it.id }) to all.filterIsInstance<Collection>().distinctBy { it.browseId }
    }

    private val songsListOf = java.util.concurrent.ConcurrentHashMap<String, String>()
    /** Estanterías de la página de cada artista (para el «Ver todo» de álbumes y sencillos). */
    val artistShelvesOf = java.util.concurrent.ConcurrentHashMap<String, List<Shelf>>()

    /** Todas las canciones de un artista: su lista «Canciones» completa y, si es corta, las que salen al buscarlas. */
    suspend fun artistSongs(browseId: String, name: String, top: List<Track>): List<Track> = withContext(Dispatchers.IO) {
        if (songsListOf[browseId] == null) runCatching { artist(browseId) }
        val all = ArrayList(top)
        songsListOf[browseId]?.let { id -> runCatching { page(id, 400).tracks }.getOrNull()?.let { all += it } }
        if (all.size < 40) all += runCatching { artistSearch(name, id = browseId) }.getOrDefault(emptyList())
        ownedBy(all, browseId).filter(::visible).distinctBy { it.id }.distinctBy { QueueBrain.songKey(it.title, it.artists) }
    }

    /** Canciones de [name] buscándolas (filtro «Canciones»), quitando las que son de otros artistas. */
    /**
     * Quita las canciones que YouTube pone en la lista de un artista pero son de OTRO con el mismo nombre (pasa con
     * nombres cortos: «KOPA» y un «Kopa» turco). Si casi ninguna lleva el id del artista (YouTube a veces usa otro
     * canal para el mismo artista), no se quita nada.
     */
    fun ownedBy(list: List<Track>, artistId: String?): List<Track> {
        if (artistId.isNullOrBlank()) return list
        val ok = list.filter { it.artistIds.isEmpty() || artistId in it.artistIds }
        return if (ok.size >= 10 || ok.size * 10 >= list.size * 3) ok else list
    }

    suspend fun artistSearch(name: String, pages: Int = 3, id: String? = null): List<Track> = withContext(Dispatchers.IO) {
        if (name.isBlank()) return@withContext emptyList()
        val out = ArrayList<Track>()
        var o = post("search", JSONObject().put("query", name).put("params", "EgWKAQIIAWoMEA4QChADEAQQCRAF"))
        out += items(o).filterIsInstance<Track>()
        var token = nextToken(o)
        var n = 1
        while (token != null && n < pages) {
            o = runCatching { post("search", JSONObject().put("continuation", token)) }.getOrNull() ?: break
            val more = items(o).filterIsInstance<Track>()
            if (more.isEmpty()) break
            out += more; token = nextToken(o); n++
        }
        // Con el id del artista se queda solo con las suyas (no con las de otro que se llama igual).
        out.filter { !it.video && if (id != null && it.artistIds.isNotEmpty()) id in it.artistIds else QueueBrain.byArtist(it.artists, name) }.distinctBy { it.id }
    }
}
