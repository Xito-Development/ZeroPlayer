package dev.xito.player.features

import dev.xito.player.data.readTextAtomic
import dev.xito.player.data.writeTextAtomic

import android.content.Context
import android.net.Uri
import dev.xito.player.data.I18n
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

/**
 * Listas de canciones de internet guardadas en el móvil: las clonadas de Spotify, YouTube Music o YouTube
 * y las que creas tú con canciones de YouTube Music.
 */
object MusicLists {
    /** [url]: de dónde se clonó (para "Sincronizar" y traer los cambios de la lista original). */
    data class MList(val id: String, val name: String, val source: String, val thumb: String?, val tracks: List<YtMusic.Track>, val created: Long = System.currentTimeMillis(), val url: String? = null, val synced: Long = 0)

    data class Progress(val name: String, val done: Int, val total: Int)

    val lists = MutableStateFlow<List<MList>>(emptyList())
    val importing = MutableStateFlow<Progress?>(null)

    private var file: File? = null

    fun init(context: Context) {
        if (file != null) return
        file = File(context.filesDir, "music_lists.json")
        lists.value = runCatching {
            val arr = JSONArray(file!!.readTextAtomic() ?: file!!.readText())
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                val t = o.getJSONArray("tracks")
                MList(o.getString("id"), o.getString("name"), o.optString("source"), if (o.isNull("thumb")) null else o.optString("thumb"),
                    (0 until t.length()).map { YtMusic.Track.fromJson(t.getJSONObject(it)) }, o.optLong("created"),
                    o.optString("url").takeIf { it.isNotBlank() }, o.optLong("synced"))
            }
        }.getOrDefault(emptyList())
    }

    private fun persist() {
        val f = file ?: return
        val arr = JSONArray()
        lists.value.forEach { l ->
            arr.put(JSONObject().put("id", l.id).put("name", l.name).put("source", l.source).put("thumb", l.thumb ?: JSONObject.NULL)
                .put("created", l.created).put("url", l.url ?: "").put("synced", l.synced).put("tracks", JSONArray().also { a -> l.tracks.forEach { a.put(it.toJson()) } }))
        }
        runCatching { f.writeTextAtomic(arr.toString()) }.onFailure { Diag.e("listas", "no se pudieron guardar", it) }
    }

    fun add(name: String, source: String, thumb: String?, tracks: List<YtMusic.Track>, url: String? = null): MList {
        val l = MList(UUID.randomUUID().toString(), name.ifBlank { I18n.L("Lista nueva") }, source, thumb ?: tracks.firstOrNull()?.thumb, tracks, url = url, synced = if (url != null) System.currentTimeMillis() else 0)
        lists.value = listOf(l) + lists.value
        persist()
        return l
    }

    fun delete(id: String) { lists.value = lists.value.filter { it.id != id }; persist() }

    fun rename(id: String, name: String) { lists.value = lists.value.map { if (it.id == id) it.copy(name = name) else it }; persist() }

    fun addTrack(id: String, t: YtMusic.Track) {
        lists.value = lists.value.map { if (it.id == id && it.tracks.none { x -> x.id == t.id }) it.copy(tracks = it.tracks + t, thumb = it.thumb ?: t.thumb) else it }
        persist()
    }

    fun removeTrack(id: String, trackId: String) { lists.value = lists.value.map { if (it.id == id) it.copy(tracks = it.tracks.filter { t -> t.id != trackId }) else it }; persist() }

    // ------------------------------------------------------------ Clonar desde enlaces

    /** ¿Es un enlace que se puede clonar? (lista o álbum de Spotify, YouTube Music o YouTube). */
    fun canImport(url: String): Boolean = spotifyRef(url) != null || youtubeListId(url) != null

    private fun spotifyRef(url: String): Pair<String, String>? {
        Regex("spotify:(playlist|album|track):([A-Za-z0-9]+)").find(url)?.let { return it.groupValues[1] to it.groupValues[2] }
        Regex("open\\.spotify\\.com/(?:intl-[a-z]+/)?(?:embed/)?(playlist|album|track)/([A-Za-z0-9]+)").find(url)?.let { return it.groupValues[1] to it.groupValues[2] }
        return null
    }

    private fun youtubeListId(url: String): String? {
        val u = runCatching { Uri.parse(url) }.getOrNull() ?: return null
        val host = u.host.orEmpty()
        if (!host.contains("youtube.com") && !host.contains("youtu.be")) return null
        u.getQueryParameter("list")?.takeIf { it.isNotBlank() && !it.startsWith("RD") }?.let { return it }
        // Álbum de YouTube Music: music.youtube.com/browse/MPREb_…
        Regex("/browse/(MPRE[\\w-]+|VL[\\w-]+)").find(u.path.orEmpty())?.let { return it.groupValues[1] }
        return null
    }

    /** Enlace de YouTube Music para volver a leer una lista o álbum (VL…, MPRE…). */
    fun ytmUrl(browseId: String): String? = browseId.takeIf { it.startsWith("VL") || it.startsWith("MPRE") }?.let { "https://music.youtube.com/browse/$it" }

    /**
     * Sincronizar (como el "Fast Sync" de Echo Music): vuelve a leer la lista original y trae las canciones nuevas,
     * quita las que ya no están y conserva el nombre que le hayas puesto.
     */
    suspend fun sync(id: String): Int {
        val l = lists.value.firstOrNull { it.id == id } ?: return 0
        val url = l.url ?: return 0
        val fresh = import(url, into = l)
        return fresh.tracks.count { t -> l.tracks.none { it.id == t.id } }
    }

    /** Sincroniza todas las listas clonadas. Devuelve cuántas canciones nuevas hay en total. */
    suspend fun syncAll(): Int {
        var added = 0
        lists.value.filter { it.url != null }.forEach { l -> added += runCatching { sync(l.id) }.getOrDefault(0) }
        return added
    }

    /** Clona una lista o álbum. Las canciones de Spotify se buscan una a una en YouTube Music. Con [into], la pone al día. */
    suspend fun import(url: String, into: MList? = null): MList = withContext(Dispatchers.IO) {
        fun save(name: String, source: String, thumb: String?, tracks: List<YtMusic.Track>): MList {
            if (into == null) return add(name, source, thumb, tracks, url)
            // Las que ya estaban (ya buscadas) se mantienen igual; las nuevas van en el orden de la original.
            val updated = into.copy(tracks = tracks, thumb = into.thumb ?: thumb, synced = System.currentTimeMillis(), url = url)
            lists.value = lists.value.map { if (it.id == into.id) updated else it }
            persist()
            return updated
        }
        try {
            youtubeListId(url)?.let { id ->
                importing.value = Progress(if (into != null) into.name else I18n.L("Leyendo la lista…"), 0, 0)
                val page = YtMusic.page(if (id.startsWith("MPRE") || id.startsWith("VL")) id else "VL$id")
                if (page.tracks.isEmpty()) throw IllegalStateException(I18n.L("La lista está vacía o es privada"))
                return@withContext save(page.title, "ytmusic", page.thumb, page.tracks)
            }
            val (type, id) = spotifyRef(url) ?: throw IllegalStateException(I18n.L("Ese enlace no es una lista de Spotify, YouTube Music o YouTube"))
            importing.value = Progress(I18n.L("Leyendo la lista de Spotify…"), 0, 0)
            val sp = spotify(type, id)
            if (sp.tracks.isEmpty()) throw IllegalStateException(I18n.L("La lista está vacía o es privada"))
            val done = AtomicInteger(0)
            importing.value = Progress(sp.name, 0, sp.tracks.size)
            val gate = Semaphore(4)
            // Al sincronizar, las que ya estaban no se vuelven a buscar (por eso es rápido).
            fun key(title: String, artists: String) = title.trim().lowercase() + "|" + artists.split(',', '&', '·').first().trim().lowercase()
            val known = into?.let { l -> l.tracks.associateBy { key(it.title, it.artists) } }.orEmpty()
            val matched = coroutineScope {
                sp.tracks.map { (title, artists, dur) ->
                    async {
                        gate.withPermit {
                            val m = known[key(title, artists)] ?: runCatching { YtMusic.match(title, artists, dur) }.getOrNull()
                            importing.value = Progress(sp.name, done.incrementAndGet(), sp.tracks.size)
                            m
                        }
                    }
                }.awaitAll()
            }.filterNotNull().distinctBy { it.id }
            if (matched.isEmpty()) throw IllegalStateException(I18n.L("No se encontraron las canciones en YouTube Music"))
            save(sp.name, "spotify", sp.cover, matched)
        } finally {
            importing.value = null
        }
    }

    private data class SpotifyList(val name: String, val cover: String?, val tracks: List<Triple<String, String, Long>>)

    /** Lee una lista pública de Spotify desde su página para insertar (no hace falta cuenta). */
    private fun spotify(type: String, id: String): SpotifyList {
        val c = URL("https://open.spotify.com/embed/$type/$id").openConnection() as HttpURLConnection
        c.connectTimeout = 10_000; c.readTimeout = 20_000
        c.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Safari/537.36")
        c.setRequestProperty("Accept-Language", "es-ES,es;q=0.9,en;q=0.8")
        if (c.responseCode !in 200..299) throw IllegalStateException(I18n.L("Spotify no deja ver esa lista (¿es privada?)"))
        val html = c.inputStream.bufferedReader().use { it.readText() }
        val json = Regex("<script id=\"__NEXT_DATA__\" type=\"application/json\">(.*?)</script>", RegexOption.DOT_MATCHES_ALL).find(html)?.groupValues?.get(1)
            ?: throw IllegalStateException(I18n.L("No se pudo leer la lista de Spotify"))
        val entity = JSONObject(json).getJSONObject("props").getJSONObject("pageProps").getJSONObject("state").getJSONObject("data").getJSONObject("entity")
        val name = entity.optString("name").ifBlank { entity.optString("title") }
        val cover = entity.optJSONObject("coverArt")?.optJSONArray("sources")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) }.maxByOrNull { it.optInt("width") }?.optString("url") }
        val tracks = ArrayList<Triple<String, String, Long>>()
        val list = entity.optJSONArray("trackList")
        if (list != null) for (i in 0 until list.length()) {
            val t = list.optJSONObject(i) ?: continue
            tracks += Triple(t.optString("title"), t.optString("subtitle").replace(' ', ' '), t.optLong("duration") / 1000)
        } else if (type == "track") {
            tracks += Triple(name, entity.optString("subtitle").replace(' ', ' ').ifBlank { entity.optJSONArray("artists")?.optJSONObject(0)?.optString("name").orEmpty() }, entity.optLong("duration") / 1000)
        }
        return SpotifyList(name, cover, tracks.filter { it.first.isNotBlank() })
    }
}
