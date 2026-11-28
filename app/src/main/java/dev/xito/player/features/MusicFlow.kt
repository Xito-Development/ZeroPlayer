package dev.xito.player.features

import dev.xito.player.data.Prefs
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray

/** Artistas que no quieres que te salgan (en el inicio, radios, mezclas y Music Flow). */
object ArtistBlock {
    val artists = MutableStateFlow<List<String>>(emptyList())
    private var loaded = false

    private fun ensure() {
        if (loaded) return
        loaded = true
        artists.value = runCatching { JSONArray(Prefs.getString("blockedArtists") ?: "[]").let { a -> (0 until a.length()).map { a.getString(it) } } }.getOrDefault(emptyList())
    }

    /** El artista principal ("A, B & C" → "a"). */
    fun main(artists: String) = artists.split(',', '&', '·').first().replace(Regex("""\s+(feat\.?|ft\.?)\s+.*$""", RegexOption.IGNORE_CASE), "").trim()

    fun isBlocked(trackArtists: String): Boolean {
        ensure()
        if (artists.value.isEmpty()) return false
        val names = trackArtists.split(',', '&', '·').map { it.trim().lowercase() }
        return artists.value.any { it.lowercase() in names }
    }

    fun block(name: String) { ensure(); if (name.isBlank() || artists.value.any { it.equals(name, true) }) return; artists.value = artists.value + name.trim(); save() }
    fun unblock(name: String) { ensure(); artists.value = artists.value.filterNot { it.equals(name, true) }; save() }
    fun list(): List<String> { ensure(); return artists.value }
    private fun save() = Prefs.putString("blockedArtists", JSONArray(artists.value).toString())
}

/**
 * Music Flow (como en Echo Music): canciones una detrás de otra, deslizando hacia arriba como en TikTok.
 * Sale de lo que escuchas (o del inicio de YouTube Music si aún no hay historial): radios mezcladas,
 * sin canciones que ya has oído mucho, sin repetir artista seguido, y aprende de "Me gusta" y "Menos como esto".
 */
object MusicFlow {
    val items = MutableStateFlow<List<YtMusic.Track>>(emptyList())
    val loading = MutableStateFlow(false)
    private val less = HashSet<String>()
    private val liked = ArrayDeque<YtMusic.Track>()
    private val usedSeeds = HashSet<String>()
    private val lock = Mutex()

    private fun key(t: YtMusic.Track) = ArtistBlock.main(t.artists).lowercase()

    fun reset() { items.value = emptyList(); less.clear(); liked.clear(); usedSeeds.clear() }

    /** Semillas para las próximas canciones: lo último que te ha gustado aquí, tus favoritas y lo que acaba de salir. */
    private suspend fun seeds(): List<YtMusic.Track> {
        val out = ArrayList<YtMusic.Track>()
        liked.firstOrNull { it.id !in usedSeeds }?.let { out += it }
        val history = MusicHistory.recent(40).filter { it.id !in usedSeeds && key(it) !in less }
        out += history.shuffled().take(2)
        items.value.takeLast(4).filter { it.id !in usedSeeds && key(it) !in less }.randomOrNull()?.let { out += it }
        if (out.isEmpty()) {
            // Sin historial: lo que propone el inicio de YouTube Music.
            out += runCatching { YtMusic.home() }.getOrDefault(emptyList()).flatMap { it.tracks }.filter { !it.video && it.id !in usedSeeds }.shuffled().take(3)
        }
        return out.distinctBy { it.id }.take(3)
    }

    /** Añade más canciones al final. */
    suspend fun more() = lock.withLock {
        if (loading.value) return@withLock
        loading.value = true
        try {
            val seeds = seeds()
            seeds.forEach { usedSeeds += it.id }
            val radios = coroutineScope { seeds.map { s -> async { runCatching { YtMusic.radio(s.id) }.getOrDefault(emptyList()).drop(1) } }.awaitAll() }
            val have = items.value.map { it.id }.toHashSet()
            val heard = MusicHistory.items.value.filter { it.plays >= 3 }.map { it.track.id }.toHashSet()
            val pool = ArrayList<YtMusic.Track>()
            var i = 0
            while (radios.any { i < it.size }) { radios.forEach { r -> r.getOrNull(i)?.let { pool += it } }; i++ }
            val fresh = pool.distinctBy { it.id }.filter { !it.video && it.id !in have && it.id !in heard && key(it) !in less && YtMusic.visible(it) }
            // Que no salga el mismo artista en las 3 siguientes.
            val ordered = ArrayList<YtMusic.Track>()
            val rest = fresh.toMutableList()
            val recent = ArrayDeque(items.value.takeLast(3).map { key(it) })
            while (rest.isNotEmpty() && ordered.size < 20) {
                val pick = rest.firstOrNull { key(it) !in recent } ?: rest.first()
                rest.remove(pick); ordered += pick
                recent.addLast(key(pick)); if (recent.size > 3) recent.removeFirst()
            }
            items.value = items.value + ordered
        } finally { loading.value = false }
    }

    /** "Me gusta": sus parecidas salen antes. */
    fun like(t: YtMusic.Track) { liked.addFirst(t); usedSeeds -= t.id }

    /** "Menos como esto": fuera ese artista de lo que queda por salir. */
    fun lessLike(t: YtMusic.Track, from: Int) {
        val k = key(t)
        less += k
        items.value = items.value.filterIndexed { i, x -> i <= from || key(x) != k }
    }

    /** ¿Empezar cada canción por el estribillo? (aprox. un tercio de la canción). */
    var chorus: Boolean
        get() = Prefs.getString("flowChorus") != "0"
        set(v) = Prefs.putString("flowChorus", if (v) "1" else "0")
}
