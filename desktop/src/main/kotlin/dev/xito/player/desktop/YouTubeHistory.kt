package dev.xito.player.desktop

import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.prefs.Preferences

/** Historial de vídeos de YouTube vistos en ZeroPlayer (los últimos 60). */
object YouTubeHistory {
    private val p = Preferences.userRoot().node("dev/xito/zeroplayer")
    val items = MutableStateFlow(load())

    private fun load(): List<Resolver.YtVideo> = runCatching {
        val arr = JSONArray(p.get("ytHistory", "[]"))
        (0 until arr.length()).map { i -> arr.getJSONObject(i).let { Resolver.YtVideo(it.getString("id"), it.optString("t"), it.optString("c"), it.optLong("d"), it.optBoolean("l")) } }
    }.getOrDefault(emptyList())

    fun add(v: Resolver.YtVideo) { items.value = (listOf(v) + items.value.filter { it.id != v.id }).take(60); save() }
    fun clear() { items.value = emptyList(); save() }

    private fun save() {
        val arr = JSONArray()
        items.value.forEach { arr.put(JSONObject().put("id", it.id).put("t", it.title).put("c", it.channel).put("d", it.durationSec).put("l", it.live)) }
        // Preferences limita cada valor a 8 KB: se recorta si hiciera falta.
        var text = arr.toString()
        while (text.length > 8000 && arr.length() > 1) { arr.remove(arr.length() - 1); text = arr.toString() }
        p.put("ytHistory", text)
    }

    fun keyOf(id: String) = "https://www.youtube.com/watch?v=$id"
}
