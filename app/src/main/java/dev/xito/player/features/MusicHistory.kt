package dev.xito.player.features

import dev.xito.player.data.readTextAtomic
import dev.xito.player.data.writeTextAtomic
import kotlinx.coroutines.flow.update

import android.content.Context
import dev.xito.player.playback.Player
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Lo que escuchas de YouTube Music, guardado solo en el móvil, para hacer "Tu mezcla" y "Escuchado hace poco"
 * aunque no hayas entrado con tu cuenta. Una canción cuenta si suena al menos 30 segundos.
 */
object MusicHistory {
    data class Item(val track: YtMusic.Track, val plays: Int, val last: Long)

    val items = MutableStateFlow<List<Item>>(emptyList())
    /** Cada vez que ha sonado algo (para "Tu resumen" por semanas, meses…). Las últimas 8000. */
    data class Play(val id: String, val at: Long, val sec: Long)
    val plays = MutableStateFlow<List<Play>>(emptyList())
    private lateinit var file: File
    private lateinit var playsFile: File
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun init(context: Context) {
        if (::file.isInitialized) return
        file = File(context.filesDir, "ytm_history.json")
        playsFile = File(context.filesDir, "ytm_plays.json")
        scope.launch {
            plays.value = runCatching {
                val a = JSONArray(playsFile.readTextAtomic() ?: playsFile.readText())
                (0 until a.length()).map { a.getJSONArray(it) }.map { Play(it.getString(0), it.getLong(1), it.optLong(2)) }
            }.getOrDefault(emptyList())
            items.value = runCatching {
                val a = JSONArray(file.readTextAtomic() ?: file.readText())
                (0 until a.length()).map { a.getJSONObject(it) }.map { Item(YtMusic.Track.fromJson(it.getJSONObject("t")), it.optInt("p", 1), it.optLong("l")) }
            }.getOrDefault(emptyList())
            Player.state.map { it.current?.takeIf { e -> !e.isVideo || it.asAudio }?.let { e -> YtMusic.Track.of(e) } }
                .distinctUntilChanged { a, b -> a?.id == b?.id }
                .collect { t ->
                    if (t == null) return@collect
                    delay(30_000)
                    if (Player.state.value.current?.remoteId == t.id) record(t)
                }
        }
    }

    @Synchronized private fun record(t: YtMusic.Track) {
        val now = System.currentTimeMillis()
        items.update { cur ->
            val old = cur.firstOrNull { it.track.id == t.id }
            (listOf(Item(t, (old?.plays ?: 0) + 1, now)) + cur.filter { it.track.id != t.id }).take(400)
        }
        plays.update { (it + Play(t.id, now, t.durationSec)).takeLast(8000) }
        save()
    }

    fun clear() { items.value = emptyList(); plays.value = emptyList(); save() }

    // Se guarda aparte (sin parar la pantalla) y de golpe: si la app se cierra a mitad no se pierde el historial.
    private val saver = dev.xito.player.data.Debounced(1500)
    private fun save() {
        val itemsNow = items.value; val playsNow = plays.value
        saver.post {
            val a = JSONArray()
            itemsNow.forEach { a.put(JSONObject().put("t", it.track.toJson()).put("p", it.plays).put("l", it.last)) }
            file.writeTextAtomic(a.toString())
            val p = JSONArray()
            playsNow.forEach { p.put(JSONArray().put(it.id).put(it.at).put(it.sec)) }
            playsFile.writeTextAtomic(p.toString())
        }
    }

    /** "Olvidadas favoritas" (como en Echo Music): las que ponías mucho y llevas semanas sin oír. */
    fun forgotten(n: Int = 15): List<YtMusic.Track> {
        val now = System.currentTimeMillis()
        return items.value.filter { it.plays >= 3 && now - it.last > 14 * 86_400_000L && !it.track.video }.sortedByDescending { it.plays }.map { it.track }.take(n)
    }

    data class Artist(val name: String, val plays: Int, val minutes: Long, val thumb: String?, val top: YtMusic.Track)
    data class Stats(
        val minutes: Long, val plays: Int, val songs: Int, val artists: Int, val streak: Int,
        val topSongs: List<Pair<YtMusic.Track, Int>>, val topArtists: List<Artist>, val hours: IntArray,
        /** Desde cuándo hay datos (las escuchas sueltas se guardan desde la 2.14). */
        val since: Long,
    )

    /** Resumen desde [from] (milisegundos; 0 = desde siempre). */
    fun stats(from: Long = 0): Stats {
        val byId = items.value.associateBy { it.track.id }
        val log = plays.value.filter { it.at >= from }
        // Desde siempre: el contador de cada canción (incluye lo de antes de guardar cada escucha).
        val counts: Map<String, Int> = if (from <= 0) items.value.associate { it.track.id to it.plays } else log.groupingBy { it.id }.eachCount()
        val tracks = counts.keys.mapNotNull { byId[it]?.track }
        val minutes = tracks.sumOf { (it.durationSec.takeIf { d -> d > 0 } ?: 200L) * (counts[it.id] ?: 0) } / 60
        val topSongs = tracks.map { it to (counts[it.id] ?: 0) }.sortedByDescending { it.second }.take(50)
        val artistOf = { t: YtMusic.Track -> t.artists.split(',', '&', '·').first().replace(Regex("""\s*-\s*Topic$""", RegexOption.IGNORE_CASE), "").trim() }
        val topArtists = tracks.groupBy { QueueBrain.mainArtist(it.artists) }.filterKeys { it.isNotBlank() }.map { (_, list) ->
            val best = list.maxBy { counts[it.id] ?: 0 }
            Artist(artistOf(best), list.sumOf { counts[it.id] ?: 0 }, list.sumOf { (it.durationSec.takeIf { d -> d > 0 } ?: 200L) * (counts[it.id] ?: 0) } / 60, best.thumb ?: best.entry().thumb, best)
        }.sortedByDescending { it.plays }.take(30)
        val hours = IntArray(24)
        val cal = java.util.Calendar.getInstance()
        log.forEach { cal.timeInMillis = it.at; hours[cal.get(java.util.Calendar.HOUR_OF_DAY)]++ }
        // Racha: días seguidos (hasta hoy o ayer) con algo escuchado.
        val day = { ms: Long -> cal.timeInMillis = ms; cal.get(java.util.Calendar.YEAR) * 400 + cal.get(java.util.Calendar.DAY_OF_YEAR) }
        val days = plays.value.map { day(it.at) }.toSet()
        var streak = 0
        val c2 = java.util.Calendar.getInstance()
        if (day(c2.timeInMillis) !in days) c2.add(java.util.Calendar.DAY_OF_YEAR, -1)
        while (day(c2.timeInMillis) in days) { streak++; c2.add(java.util.Calendar.DAY_OF_YEAR, -1) }
        return Stats(minutes, counts.values.sum(), tracks.size, tracks.map { QueueBrain.mainArtist(it.artists) }.filter { it.isNotBlank() }.distinct().size, streak, topSongs, topArtists, hours, plays.value.firstOrNull()?.at ?: System.currentTimeMillis())
    }

    fun recent(n: Int = 20): List<YtMusic.Track> = items.value.sortedByDescending { it.last }.map { it.track }.take(n)

    /** Las que más pones últimamente (las veces cuentan menos cuanto más antiguas). */
    private fun favorites(n: Int): List<YtMusic.Track> {
        val now = System.currentTimeMillis()
        return items.value.sortedByDescending { it.plays / (1.0 + (now - it.last) / 86_400_000.0 / 7) }.map { it.track }.take(n)
    }

    /**
     * "Tu mezcla": radios de tus favoritas recientes mezcladas, sin repetir y con pocas canciones ya muy oídas.
     * Al estilo del "Echo Brain" de Echo Music, pero calculado en el móvil.
     */
    suspend fun mix(size: Int = 40): List<YtMusic.Track> = coroutineScope {
        val seeds = (favorites(4) + recent(6).shuffled().take(2)).distinctBy { it.id }
        if (seeds.isEmpty()) return@coroutineScope emptyList()
        val radios = seeds.map { s -> async { runCatching { YtMusic.radio(s.id) }.getOrDefault(emptyList()).filter { !it.video } } }.awaitAll()
        val heard = items.value.filter { it.plays >= 3 }.map { it.track.id }.toSet()
        val seen = HashSet<String>()
        val out = ArrayList<YtMusic.Track>()
        // Una de cada radio por turnos, para que se mezclen los estilos.
        var i = 1
        while (out.size < size && radios.any { i < it.size }) {
            radios.forEach { r -> r.getOrNull(i)?.let { t -> if (t.id !in heard && seen.add(t.id)) out += t } }
            i++
        }
        // Algunas de tus favoritas por medio.
        favorites(8).shuffled().take(5).forEach { f -> if (seen.add(f.id)) out.add((Math.random() * out.size).toInt().coerceAtMost(out.size), f) }
        out.take(size)
    }
}
