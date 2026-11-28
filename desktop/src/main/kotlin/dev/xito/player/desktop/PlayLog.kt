package dev.xito.player.desktop

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Calendar

/**
 * Lo que escuchas en ZeroPlayer para Windows (solo música, no vídeos): una entrada cada vez que una canción suena
 * al menos 30 segundos. Se guarda en %APPDATA%\ZeroPlayer\plays.json y sirve para "Tu resumen".
 */
object PlayLog {
    data class Play(val key: String, val title: String, val artist: String, val sec: Long, val at: Long, val art: String?)

    private val file by lazy { File(System.getenv("APPDATA") ?: System.getProperty("user.home"), "ZeroPlayer/plays.json").apply { parentFile.mkdirs() } }
    val plays = MutableStateFlow<List<Play>>(emptyList())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var started = false

    fun start() {
        if (started) return
        started = true
        scope.launch {
            plays.value = runCatching {
                val a = JSONArray(file.readText())
                (0 until a.length()).map { a.getJSONObject(it) }.map { Play(it.getString("k"), it.optString("t"), it.optString("a"), it.optLong("s"), it.optLong("w"), it.optString("i").ifBlank { null }) }
            }.getOrDefault(emptyList())
            Engine.state.map { it.current?.takeIf { c -> !c.video && !c.live } }.distinctUntilChanged { a, b -> a?.key == b?.key }.collectLatest { item ->
                if (item == null) return@collectLatest
                // 30 segundos sonando (las pausas no cuentan).
                var heard = 0
                while (heard < 30) { delay(1000); if (Engine.state.value.playing) heard++ }
                val s = Engine.state.value
                if (s.current?.key != item.key) return@collectLatest
                add(Play(item.key, s.title.ifBlank { item.title }, s.artist ?: item.artist.orEmpty(), s.length / 1000, System.currentTimeMillis(), s.art ?: item.art))
            }
        }
    }

    private fun add(p: Play) {
        plays.value = (plays.value + p).takeLast(8000)
        val a = JSONArray()
        plays.value.forEach { a.put(JSONObject().put("k", it.key).put("t", it.title).put("a", it.artist).put("s", it.sec).put("w", it.at).put("i", it.art ?: "")) }
        runCatching { file.writeText(a.toString()) }
    }

    data class Top(val title: String, val sub: String, val plays: Int, val art: String?)
    data class Stats(val minutes: Long, val plays: Int, val songs: Int, val artists: Int, val streak: Int, val topSongs: List<Top>, val topArtists: List<Top>, val hours: IntArray)

    fun stats(from: Long): Stats {
        val log = plays.value.filter { it.at >= from }
        val bySong = log.groupBy { it.key }
        val topSongs = bySong.values.map { l -> val last = l.last(); Top(last.title, last.artist, l.size, last.art) }.sortedByDescending { it.plays }
        val byArtist = log.filter { it.artist.isNotBlank() }.groupBy { QueueBrain.mainArtist(it.artist) }
        val topArtists = byArtist.values.map { l -> Top(l.last().artist.split(',', '&').first().trim(), "", l.size, l.groupBy { it.key }.maxBy { it.value.size }.value.last().art) }.sortedByDescending { it.plays }
        val hours = IntArray(24)
        val cal = Calendar.getInstance()
        log.forEach { cal.timeInMillis = it.at; hours[cal.get(Calendar.HOUR_OF_DAY)]++ }
        val day = { ms: Long -> cal.timeInMillis = ms; cal.get(Calendar.YEAR) * 400 + cal.get(Calendar.DAY_OF_YEAR) }
        val days = plays.value.map { day(it.at) }.toSet()
        var streak = 0
        val c2 = Calendar.getInstance()
        if (day(c2.timeInMillis) !in days) c2.add(Calendar.DAY_OF_YEAR, -1)
        while (day(c2.timeInMillis) in days) { streak++; c2.add(Calendar.DAY_OF_YEAR, -1) }
        return Stats(log.sumOf { it.sec.takeIf { s -> s > 0 } ?: 200L } / 60, log.size, bySong.size, byArtist.size, streak, topSongs.take(20), topArtists.take(12), hours)
    }
}
