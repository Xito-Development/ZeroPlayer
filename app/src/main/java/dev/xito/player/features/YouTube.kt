package dev.xito.player.features

import dev.xito.player.data.Prefs
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject

/** Historial de vídeos de YouTube vistos en ZeroPlayer (los últimos 60), para "Seguir viendo" y volver a ellos. */
object YouTubeHistory {
    val items = MutableStateFlow<List<Resolver.YtVideo>>(emptyList())
    private var loaded = false

    fun load() {
        if (loaded) return
        loaded = true
        items.value = runCatching {
            val arr = JSONArray(Prefs.getString("ytHistory") ?: "[]")
            (0 until arr.length()).map { i -> arr.getJSONObject(i).let { Resolver.YtVideo(it.getString("id"), it.optString("t"), it.optString("c"), it.optLong("d"), it.optBoolean("l"), it.optString("ci")) } }
        }.getOrDefault(emptyList())
    }

    fun add(v: Resolver.YtVideo) {
        load()
        items.value = (listOf(v) + items.value.filter { it.id != v.id }).take(60)
        save()
    }

    fun remove(id: String) { load(); items.value = items.value.filter { it.id != id }; save() }
    fun clear() { items.value = emptyList(); save() }

    private fun save() {
        val arr = JSONArray()
        items.value.forEach { arr.put(JSONObject().put("id", it.id).put("t", it.title).put("c", it.channel).put("d", it.durationSec).put("l", it.live).put("ci", it.channelId)) }
        Prefs.putString("ytHistory", arr.toString())
    }

    /** Clave con la que se guarda por dónde ibas (la misma que usa el reproductor). */
    fun keyOf(id: String) = "https://www.youtube.com/watch?v=$id"
}
