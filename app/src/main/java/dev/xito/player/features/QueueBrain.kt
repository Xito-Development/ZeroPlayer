package dev.xito.player.features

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

    /**
     * ¿Canta [name] en esta canción? (es el artista principal o aparece entre los que colaboran). Sirve para que la
     * cola de un artista no se llene de otros.
     */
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
     * Escrituras (latina, árabe, cirílica, coreana…) de un texto, sin contar números ni signos. Sirve para que la
     * radio no meta canciones en otro idioma/alfabeto que no tiene nada que ver con lo que escuchas.
     */
    fun scripts(text: String): Map<Character.UnicodeScript, Int> {
        val m = HashMap<Character.UnicodeScript, Int>()
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            if (Character.isLetter(cp)) {
                val sc = runCatching { Character.UnicodeScript.of(cp) }.getOrNull()
                if (sc != null && sc != Character.UnicodeScript.COMMON && sc != Character.UnicodeScript.INHERITED) m[sc] = (m[sc] ?: 0) + 1
            }
            i += Character.charCount(cp)
        }
        return m
    }

    /** Escritura principal de un texto (la que tiene más letras), o null si no tiene letras. */
    fun mainScript(text: String): Character.UnicodeScript? = scripts(text).maxByOrNull { it.value }?.key

    /**
     * Mezcla varias listas de radio en una tanda de [limit] canciones buenas para seguir la cola.
     * [knownIds]: lo que ya está en la cola. [recentIds]: lo escuchado hace poco (se evita si hay alternativas).
     * [lastArtists]: artistas de las últimas canciones de la cola (para no repetir artista justo al empezar la tanda).
     * [seedTexts]: títulos y artistas de las semillas (para no salirse de su alfabeto). [seedArtists]: sus artistas.
     */
    fun radioBatch(
        lists: List<List<YtMusic.Track>>, knownIds: Set<String>, knownKeys: Set<String>, recentIds: Set<String>,
        lastArtists: List<String>, limit: Int = 20, maxPerArtist: Int = 3,
        seedTexts: List<String> = emptyList(), seedArtists: Set<String> = emptySet(),
    ): List<YtMusic.Track> {
        // Solo el principio de cada radio: lo del final se parece cada vez menos a la canción de partida.
        val heads = lists.map { it.take(30) }
        // Puntos: más cuanto más arriba sale y en cuantas más radios aparece (lo que comparten las semillas es lo más parecido).
        val score = HashMap<String, Double>()
        heads.forEach { l -> l.forEachIndexed { i, t -> score[t.id] = (score[t.id] ?: 0.0) + 1.0 - i / 30.0 } }
        // Alfabetos permitidos: los de las semillas (y el latino, que usan casi todos los artistas).
        val allowed = HashSet<Character.UnicodeScript>().apply {
            add(Character.UnicodeScript.LATIN)
            seedTexts.forEach { addAll(scripts(it).keys) }
        }
        // Si buena parte de la propia radio va en otro alfabeto (K-pop, J-pop…), ese también vale: es su estilo.
        val all = heads.flatten().distinctBy { it.id }
        if (all.isNotEmpty()) all.mapNotNull { mainScript(it.title + " " + it.artists) }.groupingBy { it }.eachCount()
            .forEach { (sc, n) -> if (n * 100 / all.size >= 35) allowed += sc }
        fun sameWorld(t: YtMusic.Track): Boolean {
            val sc = scripts(t.title + " " + t.artists)
            val total = sc.values.sum().takeIf { it > 0 } ?: return true
            val foreign = sc.filterKeys { it !in allowed }.values.sum()
            return foreign * 3 < total // como mucho un tercio de letras de otro alfabeto
        }
        val merged = heads.flatten().distinctBy { it.id }.sortedByDescending { score[it.id] ?: 0.0 }
        val seenIds = HashSet(knownIds); val seenKeys = HashSet(knownKeys)
        val good = merged.filter { t ->
            !t.video && (t.durationSec == 0L || t.durationSec in 60..720) && sameWorld(t) &&
                seenIds.add(t.id) && seenKeys.add(songKey(t.title, t.artists)) && !ArtistBlock.isBlocked(t.artists)
        }
        // Lo escuchado hace poco, solo si no hay bastante de lo demás.
        val fresh = good.filter { it.id !in recentIds }
        val pool = (fresh + good.filter { it.id in recentIds }).toMutableList()
        val perArtist = HashMap<String, Int>()
        val out = ArrayList<YtMusic.Track>()
        val tail = ArrayDeque(lastArtists.takeLast(2))
        // Los artistas de lo que elegiste pueden salir algo más.
        fun cap(a: String) = if (a in seedArtists) maxPerArtist + 1 else maxPerArtist
        while (out.size < limit && pool.isNotEmpty()) {
            val idx = pool.indexOfFirst { val a = mainArtist(it.artists); a !in tail && (perArtist[a] ?: 0) < cap(a) }
                .takeIf { it >= 0 } ?: pool.indexOfFirst { val a = mainArtist(it.artists); (perArtist[a] ?: 0) < cap(a) }.takeIf { it >= 0 } ?: break
            val t = pool.removeAt(idx)
            val a = mainArtist(t.artists)
            perArtist[a] = (perArtist[a] ?: 0) + 1
            out += t
            tail.addLast(a); if (tail.size > 2) tail.removeFirst()
        }
        return out
    }
}
