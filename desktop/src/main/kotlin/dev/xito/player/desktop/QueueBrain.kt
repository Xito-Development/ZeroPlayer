package dev.xito.player.desktop

import java.text.Normalizer

/**
 * Cómo se ordenan y se rellenan las colas:
 *  - Aleatorio que reparte los artistas (no salen dos del mismo seguidas si se puede evitar).
 *  - Radio que mezcla varias semillas, quita repetidas (también la misma canción en otra versión: "Remastered",
 *    "Official Video", "Letra"…), lo que ya está en la cola y lo que has escuchado hace poco, los vídeos, los
 *    cortes muy cortos o muy largos, y no deja que un mismo artista acapare la tanda.
 */
object QueueBrain {
    private val noise = Regex("""\s*[(\[][^)\]]*(official|video|audio|lyric|letra|remaster|remastered|visualizer|hd|4k|live|en vivo|en directo|version|versión|explicit|clean|mono|stereo)[^)\]]*[)\]]""", RegexOption.IGNORE_CASE)
    private val feat = Regex("""\s+(feat\.?|ft\.?|with|con|x)\s+.*$""", RegexOption.IGNORE_CASE)

    private fun plain(s: String) = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").replace(Regex("[^a-z0-9 ]"), " ").replace(Regex("\\s+"), " ").trim()

    /** ¿Canta [name] en esta canción? (artista principal o colaboración). Para que la cola de un artista no se llene de otros. */
    fun byArtist(artists: String, name: String): Boolean {
        val n = plain(name.replace(Regex("""\s*-\s*Topic$""", RegexOption.IGNORE_CASE), ""))
        if (n.isEmpty()) return name.isNotBlank() && artists.lowercase().contains(name.trim().lowercase())
        val parts = artists.split(',', '&', '·', '/').flatMap { it.split(Regex("""\s+(feat\.?|ft\.?|with|con|x|y|and)\s+""", RegexOption.IGNORE_CASE)) }.map { plain(it) }
        return parts.any { it == n } || (n.length >= 5 && (" " + plain(artists) + " ").contains(" $n "))
    }

    /** Primer artista, sin "- Topic" ni colaboraciones. */
    fun mainArtist(artists: String): String = plain(artists.split(',', '&', '·').first().replace(Regex("""\s*-\s*Topic$""", RegexOption.IGNORE_CASE), "").replace(feat, ""))

    /** Clave para saber si dos canciones son "la misma" aunque sean versiones distintas. */
    fun songKey(title: String, artists: String): String = plain(title.replace(noise, "").replace(feat, "").substringBefore(" - ")) + "|" + mainArtist(artists)

    /**
     * Reordena [items] al azar repartiendo los artistas: en cada paso se elige al azar entre los que no son de los
     * dos últimos artistas (si no queda otra, cualquiera).
     */
    fun <T> smartShuffle(items: List<T>, artist: (T) -> String): List<T> {
        val pool = items.shuffled().toMutableList()
        val out = ArrayList<T>(pool.size)
        val last = ArrayDeque<String>()
        while (pool.isNotEmpty()) {
            val ok = pool.indices.filter { artist(pool[it]) !in last }
            // Preferir los artistas de los que quedan más canciones, para no dejarlos todos juntos al final.
            val counts = pool.groupingBy { artist(it) }.eachCount()
            val pickFrom = ok.ifEmpty { pool.indices.toList() }
            val weighted = pickFrom.flatMap { i -> List((counts[artist(pool[i])] ?: 1).coerceAtMost(4)) { i } }
            val i = weighted.random()
            val x = pool.removeAt(i)
            out += x
            last.addLast(artist(x)); if (last.size > 2) last.removeFirst()
        }
        return out
    }

    /**
     * Mezcla varias listas de radio en una tanda de [limit] canciones buenas para seguir la cola.
     * [knownIds]: lo que ya está en la cola. [recentIds]: lo escuchado hace poco (se evita si hay alternativas).
     * [lastArtists]: artistas de las últimas canciones de la cola (para no repetir artista justo al empezar la tanda).
     */
    fun radioBatch(
        lists: List<List<YtMusic.Track>>, knownIds: Set<String>, knownKeys: Set<String>, recentIds: Set<String>,
        lastArtists: List<String>, limit: Int = 20, maxPerArtist: Int = 3,
    ): List<YtMusic.Track> {
        // Intercalar las listas (la primera manda un poco más: dos de la primera por cada una de las otras).
        val merged = ArrayList<YtMusic.Track>()
        val pos = IntArray(lists.size)
        while (lists.indices.any { pos[it] < lists[it].size }) {
            lists.forEachIndexed { li, l -> repeat(if (li == 0) 2 else 1) { l.getOrNull(pos[li])?.let { merged += it }; pos[li]++ } }
        }
        val seenIds = HashSet(knownIds); val seenKeys = HashSet(knownKeys)
        val good = merged.filter { t ->
            !t.video && (t.durationSec == 0L || t.durationSec in 60..720) &&
                seenIds.add(t.id) && seenKeys.add(songKey(t.title, t.artists))
        }
        // Lo escuchado hace poco, solo si no hay bastante de lo demás.
        val fresh = good.filter { it.id !in recentIds }
        val pool = (fresh + good.filter { it.id in recentIds }).toMutableList()
        val perArtist = HashMap<String, Int>()
        val out = ArrayList<YtMusic.Track>()
        val tail = ArrayDeque(lastArtists.takeLast(2))
        while (out.size < limit && pool.isNotEmpty()) {
            val idx = pool.indexOfFirst { val a = mainArtist(it.artists); a !in tail && (perArtist[a] ?: 0) < maxPerArtist }
                .takeIf { it >= 0 } ?: pool.indexOfFirst { (perArtist[mainArtist(it.artists)] ?: 0) < maxPerArtist }.takeIf { it >= 0 } ?: break
            val t = pool.removeAt(idx)
            val a = mainArtist(t.artists)
            perArtist[a] = (perArtist[a] ?: 0) + 1
            out += t
            tail.addLast(a); if (tail.size > 2) tail.removeFirst()
        }
        return out
    }
}
