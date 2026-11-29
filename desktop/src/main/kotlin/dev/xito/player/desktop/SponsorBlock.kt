package dev.xito.player.desktop

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray

/**
 * Salta patrocinios y otros tramos de los vídeos de YouTube con la API oficial de SponsorBlock (https://sponsor.ajay.app).
 * Los datos son de la comunidad de SponsorBlock, con licencia CC BY-NC-SA 4.0 (se cita en Ajustes y en la web).
 */
object SponsorBlock {
    data class Segment(val start: Long, val end: Long, val category: String)

    /** Categoría de SponsorBlock y su nombre (español, inglés). */
    val CATEGORIES = listOf(
        Triple("sponsor", "Patrocinios", "Sponsors"),
        Triple("selfpromo", "Autopromoción", "Self-promotion"),
        Triple("interaction", "Recordatorios de suscribirse", "Subscribe reminders"),
        Triple("intro", "Intros", "Intros"),
        Triple("outro", "Créditos finales", "End credits"),
        Triple("music_offtopic", "Partes sin música (en vídeos musicales)", "Non-music parts (in music videos)"),
        Triple("preview", "Avances y resúmenes", "Previews and recaps"),
        Triple("filler", "Relleno", "Filler"),
    )
    const val DEFAULT_MASK = 0b000111 // patrocinios · autopromoción · recordatorios (como en Android)

    const val SITE = "https://sponsor.ajay.app"
    private const val API = "$SITE/api/skipSegments/"
    private val VIDEO_ID = Regex("[A-Za-z0-9_-]{11}")
    private val cache = object : LinkedHashMap<String, List<Segment>>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<Segment>>) = size > 60
    }

    fun label(category: String): String =
        CATEGORIES.firstOrNull { it.first == category }?.let { t(it.second, it.third) } ?: category

    suspend fun segments(id: String, mask: Int): List<Segment> = withContext(Dispatchers.IO) {
        val cats = CATEGORIES.filterIndexed { i, _ -> mask and (1 shl i) != 0 }.map { it.first }
        if (cats.isEmpty() || !VIDEO_ID.matches(id)) return@withContext emptyList()
        val key = "$id:$mask"
        synchronized(cache) { cache[key] }?.let { return@withContext it }
        val found: List<Segment>? = runCatching {
            // Privacidad (lo que recomienda SponsorBlock): no se envía el vídeo, solo los 4 primeros caracteres de su
            // huella SHA-256. El servidor contesta con los tramos de todos los vídeos que empiezan igual y aquí se coge el nuestro.
            val prefix = java.security.MessageDigest.getInstance("SHA-256").digest(id.toByteArray())
                .joinToString("") { "%02x".format(it) }.take(4)
            fun enc(v: String) = java.net.URLEncoder.encode(v, "UTF-8")
            val url = API + prefix + "?categories=" + enc(cats.joinToString(",", "[", "]") { "\"$it\"" }) +
                "&actionTypes=" + enc("[\"skip\"]") + "&service=YouTube"
            val c = java.net.URI(url).toURL().openConnection() as java.net.HttpURLConnection
            c.connectTimeout = 6000; c.readTimeout = 8000
            c.setRequestProperty("User-Agent", "ZeroPlayer/${AppInfo.version} (Windows)")
            c.setRequestProperty("Accept", "application/json")
            when (c.responseCode) {
                404 -> emptyList() // ningún vídeo con ese principio tiene tramos
                200 -> {
                    val arr = JSONArray(c.inputStream.bufferedReader().use { it.readText() })
                    val mine = (0 until arr.length()).map { arr.getJSONObject(it) }.firstOrNull { it.optString("videoID") == id }
                    val segs = mine?.optJSONArray("segments")
                    if (segs == null) emptyList() else (0 until segs.length()).map { segs.getJSONObject(it) }.mapNotNull { o ->
                        if (o.optString("actionType", "skip") != "skip") return@mapNotNull null
                        val seg = o.optJSONArray("segment") ?: return@mapNotNull null
                        Segment((seg.getDouble(0) * 1000).toLong(), (seg.getDouble(1) * 1000).toLong(), o.optString("category"))
                    }.filter { it.end - it.start > 1000 && it.category in cats }.sortedBy { it.start }
                }
                else -> null // fallo del servidor: no se guarda, se volverá a intentar
            }
        }.getOrNull()
        if (found != null) synchronized(cache) { cache[key] = found }
        found.orEmpty()
    }
}
