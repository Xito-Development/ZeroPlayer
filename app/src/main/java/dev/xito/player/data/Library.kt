package dev.xito.player.data

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject

/** Favoritas, listas de reproducción, historial y la última cola de música. */
object Library {
    data class Playlist(val name: String, val keys: List<String>)

    /** Nombres reservados de las dos listas automáticas. */
    const val FAVORITES = "\u0001favoritas"
    const val HISTORY = "\u0001historial"

    val favorites = MutableStateFlow<List<String>>(emptyList())
    val playlists = MutableStateFlow<List<Playlist>>(emptyList())
    val history = MutableStateFlow<List<String>>(emptyList())
    /**
     * Carpetas inteligentes: se rellenan solas con las canciones que cumplen la regla.
     * Tipos: 0 carpeta del teléfono · 1 artista · 2 álbum · 3 texto en título/artista/álbum · 4 añadidas en los últimos N días.
     */
    data class SmartFolder(val name: String, val type: Int, val value: String)
    const val SMART = "\u0002"
    val smart = MutableStateFlow<List<SmartFolder>>(emptyList())

    /** Canciones reconocidas en vídeos: "título\u0001artista". */
    val detected = MutableStateFlow<List<String>>(emptyList())

    private var sp: SharedPreferences? = null

    /** La última cola va en su propio archivo (2.20): antes iba dentro de los ajustes y se cargaba entera al abrir. */
    private var sessionFile: java.io.File? = null
    private val sessionSaver = Debounced(1200)

    fun init(context: Context) {
        if (sp != null) return
        val p = context.getSharedPreferences("library", Context.MODE_PRIVATE)
        sp = p
        sessionFile = java.io.File(context.filesDir, "session.json")
        favorites.value = strings(p.getString("favorites", null))
        history.value = strings(p.getString("history", null))
        detected.value = strings(p.getString("detected", null))
        playlists.value = runCatching {
            val arr = JSONArray(p.getString("playlists", "[]"))
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                Playlist(o.getString("name"), strings(o.optJSONArray("keys")?.toString()))
            }
        }.getOrDefault(emptyList())
        smart.value = runCatching {
            val arr = JSONArray(p.getString("smart", "[]"))
            (0 until arr.length()).map { i -> arr.getJSONObject(i).let { o -> SmartFolder(o.getString("name"), o.getInt("type"), o.optString("value")) } }
        }.getOrDefault(emptyList())
    }

    fun addSmart(f: SmartFolder): Boolean {
        val n = f.name.trim()
        if (n.isEmpty() || smart.value.any { it.name.equals(n, true) }) return false
        smart.value = smart.value + f.copy(name = n)
        saveSmart(); return true
    }

    fun deleteSmart(name: String) { smart.value = smart.value.filter { it.name != name }; saveSmart() }

    private fun saveSmart() {
        val arr = JSONArray()
        smart.value.forEach { arr.put(JSONObject().put("name", it.name).put("type", it.type).put("value", it.value)) }
        sp?.edit()?.putString("smart", arr.toString())?.apply()
    }

    /** Las canciones que entran ahora mismo en la carpeta inteligente. */
    fun smartItems(f: SmartFolder, audios: List<MediaEntry>): List<MediaEntry> {
        val v = f.value.trim()
        val list = when (f.type) {
            0 -> audios.filter { it.folderPath == v || it.folderPath.startsWith("$v/") }
            1 -> audios.filter { it.artist.contains(v, true) }
            2 -> audios.filter { it.album.contains(v, true) }
            3 -> audios.filter { it.title.contains(v, true) || it.artist.contains(v, true) || it.album.contains(v, true) }
            else -> {
                val days = v.toIntOrNull() ?: 30
                val since = System.currentTimeMillis() / 1000 - days * 86_400L
                audios.filter { it.added >= since }.sortedByDescending { it.added }
            }
        }
        return if (f.type == 4) list else list.sortedWith(compareBy({ it.artist.lowercase() }, { it.album.lowercase() }, { it.title.lowercase() }))
    }

    fun smartOf(id: String?): SmartFolder? = if (id != null && id.startsWith(SMART)) smart.value.firstOrNull { it.name == id.removePrefix(SMART) } else null

    private fun strings(json: String?): List<String> = runCatching {
        val arr = JSONArray(json ?: "[]")
        (0 until arr.length()).map { arr.getString(it) }
    }.getOrDefault(emptyList())

    private fun save(key: String, list: List<String>) {
        sp?.edit()?.putString(key, JSONArray(list).toString())?.apply()
    }

    private fun savePlaylists() {
        val arr = JSONArray()
        playlists.value.forEach { arr.put(JSONObject().put("name", it.name).put("keys", JSONArray(it.keys))) }
        sp?.edit()?.putString("playlists", arr.toString())?.apply()
    }

    fun isFavorite(key: String) = key in favorites.value

    fun toggleFavorite(key: String) {
        favorites.value = if (key in favorites.value) favorites.value - key else listOf(key) + favorites.value
        save("favorites", favorites.value)
    }

    fun addHistory(key: String) {
        history.value = (listOf(key) + history.value.filter { it != key }).take(80)
        save("history", history.value)
    }

    fun addDetected(title: String, artist: String) {
        val k = "${title}\u0001${artist}"
        detected.value = (listOf(k) + detected.value.filter { it != k }).take(50)
        save("detected", detected.value)
    }

    fun clearHistory() {
        history.value = emptyList()
        save("history", emptyList())
    }

    /** Crea una lista; devuelve false si el nombre está vacío o ya existe. */
    fun createPlaylist(name: String, keys: List<String> = emptyList()): Boolean {
        val n = name.trim()
        if (n.isEmpty() || playlists.value.any { it.name.equals(n, true) }) return false
        playlists.value = playlists.value + Playlist(n, keys.distinct())
        savePlaylists()
        return true
    }

    fun deletePlaylist(name: String) {
        playlists.value = playlists.value.filter { it.name != name }
        savePlaylists()
    }

    fun addToPlaylist(name: String, keys: List<String>) {
        playlists.value = playlists.value.map { if (it.name == name) it.copy(keys = (it.keys + keys).distinct()) else it }
        savePlaylists()
    }

    fun removeFromPlaylist(name: String, key: String) {
        when (name) {
            FAVORITES -> { favorites.value = favorites.value - key; save("favorites", favorites.value) }
            HISTORY -> { history.value = history.value - key; save("history", history.value) }
            else -> {
                playlists.value = playlists.value.map { if (it.name == name) it.copy(keys = it.keys - key) else it }
                savePlaylists()
            }
        }
    }

    fun keysOf(name: String): List<String> = when (name) {
        FAVORITES -> favorites.value
        HISTORY -> history.value
        else -> playlists.value.firstOrNull { it.name == name }?.keys.orEmpty()
    }

    fun titleOf(name: String): String = when (name) {
        FAVORITES -> I18n.L("Favoritas")
        HISTORY -> I18n.L("Escuchadas hace poco")
        else -> name
    }

    // ------------------------------------------------- Última cola de música

    /** Se guarda aparte, sin parar la pantalla, y si llegan varios cambios seguidos solo el último. */
    fun saveSession(queue: List<MediaEntry>, index: Int, position: Long) {
        val q = queue.toList()
        sessionSaver.post { writeSession(q, index, position) }
    }

    private fun writeSession(queue: List<MediaEntry>, index: Int, position: Long) {
        val p = sp ?: return
        val f = sessionFile ?: return
        if (p.contains("session")) p.edit().remove("session").apply() // de versiones anteriores
        if (queue.isEmpty()) { f.delete(); return }
        // Las colas enormes se recortan alrededor de la pista actual.
        val from = (index - 200).coerceAtLeast(0)
        val part = queue.subList(from, minOf(queue.size, from + 500))
        val arr = JSONArray()
        part.forEach { e ->
            arr.put(
                JSONObject().put("id", e.id).put("uri", e.uri.toString()).put("path", e.path ?: JSONObject.NULL)
                    .put("title", e.title).put("artist", e.artist).put("album", e.album).put("albumId", e.albumId)
                    .put("duration", e.duration).put("video", e.isVideo).put("folder", e.folder)
                    .put("folderPath", e.folderPath).put("size", e.size)
                    .put("thumb", e.thumb ?: JSONObject.NULL).put("remoteId", e.remoteId ?: JSONObject.NULL)
            )
        }
        f.writeTextAtomic(JSONObject().put("index", index - from).put("position", position).put("queue", arr).toString())
    }

    fun savePosition(position: Long) {
        sp?.edit()?.putLong("sessionPosition", position)?.apply()
    }

    fun loadSession(): Triple<List<MediaEntry>, Int, Long>? = runCatching {
        val p = sp ?: return null
        val o = JSONObject(sessionFile?.takeIf { it.exists() }?.readTextAtomic() ?: p.getString("session", null) ?: return null)
        val arr = o.getJSONArray("queue")
        val list = (0 until arr.length()).map { i ->
            val e = arr.getJSONObject(i)
            MediaEntry(
                id = e.getLong("id"), uri = Uri.parse(e.getString("uri")), path = if (e.isNull("path")) null else e.getString("path"),
                title = e.getString("title"), artist = e.optString("artist"), album = e.optString("album"), albumId = e.optLong("albumId"),
                duration = e.optLong("duration"), isVideo = e.optBoolean("video"), folder = e.optString("folder"),
                folderPath = e.optString("folderPath"), size = e.optLong("size"),
                thumb = if (e.isNull("thumb")) null else e.optString("thumb").ifBlank { null },
                remoteId = if (e.isNull("remoteId")) null else e.optString("remoteId").ifBlank { null },
            )
        }
        if (list.isEmpty()) return null
        val position = p.getLong("sessionPosition", -1).takeIf { it >= 0 } ?: o.optLong("position")
        Triple(list, o.optInt("index").coerceIn(0, list.lastIndex), position)
    }.getOrNull()
}
