package dev.xito.player.features

import android.net.Uri
import dev.xito.player.data.Prefs
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Camino rápido para YouTube y YouTube Music: se pide la dirección del audio/vídeo directamente a YouTube
 * (con los "clientes" de visionOS y de las gafas Oculus, que la dan sin cifrar), en vez de arrancar yt-dlp.
 * Tarda menos de un segundo; yt-dlp, varios. Si algo no cuadra (vídeo con edad, directo, no se puede
 * descargar…) devuelve null y se usa yt-dlp como siempre.
 */
object FastYouTube {
    private class Client(val name: String, val version: String, val id: String, val ua: String, val fields: Map<String, Any>)

    private val clients = listOf(
        Client("VISIONOS", "0.1", "101", "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Safari/605.1.15",
            mapOf("osName" to "visionOS", "osVersion" to "1.3.21O771", "deviceMake" to "Apple", "deviceModel" to "RealityDevice14,1")),
        Client("ANDROID_VR", "1.65.10", "28", "com.google.android.apps.youtube.vr.oculus/1.65.10 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip",
            mapOf("osName" to "Android", "osVersion" to "12L", "deviceMake" to "Oculus", "deviceModel" to "Quest 3", "androidSdkVersion" to 32)),
    )

    @Volatile private var visitor: String? = null
    @Volatile private var visitorAt = 0L
    /** Si un cliente falla seguido, se salta un rato (para no perder tiempo en cada canción). */
    private val failures = java.util.concurrent.ConcurrentHashMap<String, Int>()

    /** El id del vídeo de un enlace de YouTube o YouTube Music. */
    fun videoId(url: String): String? {
        val u = runCatching { Uri.parse(url) }.getOrNull() ?: return null
        val host = u.host.orEmpty()
        val id = when {
            host.endsWith("youtu.be") -> u.pathSegments.firstOrNull()
            host.contains("youtube.com") || host.contains("youtube-nocookie.com") -> u.getQueryParameter("v")
                ?: u.pathSegments.let { s -> if (s.size >= 2 && s[0] in setOf("shorts", "embed", "live", "v")) s[1] else null }
            else -> null
        }
        return id?.takeIf { Regex("[A-Za-z0-9_-]{11}").matches(it) }
    }

    private fun post(url: String, body: JSONObject, headers: Map<String, String>): JSONObject {
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = "POST"; c.doOutput = true; c.connectTimeout = 6000; c.readTimeout = 8000
        c.setRequestProperty("Content-Type", "application/json")
        headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
        c.outputStream.use { it.write(body.toString().toByteArray()) }
        return JSONObject(c.inputStream.bufferedReader().use { it.readText() })
    }

    /** Identificador de "visitante" que YouTube pide a estos clientes (se guarda medio día). */
    private fun visitorData(): String? {
        val now = System.currentTimeMillis()
        visitor?.takeIf { now - visitorAt < 12 * 3600_000L }?.let { return it }
        Prefs.getString("ytVisitor")?.takeIf { it.isNotBlank() && now - (Prefs.getString("ytVisitorAt")?.toLongOrNull() ?: 0) < 12 * 3600_000L }?.let {
            visitor = it; visitorAt = Prefs.getString("ytVisitorAt")?.toLongOrNull() ?: now; return it
        }
        val o = runCatching {
            post("https://www.youtube.com/youtubei/v1/visitor_id?prettyPrint=false",
                JSONObject().put("context", JSONObject().put("client", JSONObject().put("clientName", "WEB").put("clientVersion", "2.20251110.01.00"))),
                mapOf("User-Agent" to "Mozilla/5.0"))
        }.getOrNull() ?: return null
        val v = o.optJSONObject("responseContext")?.optString("visitorData")?.takeIf { it.isNotBlank() } ?: return null
        visitor = v; visitorAt = now
        Prefs.putString("ytVisitor", v); Prefs.putString("ytVisitorAt", now.toString())
        return v
    }

    /** Pide la dirección por adelantado (al abrir la app), para que la primera canción no espere. */
    fun warmUp() { runCatching { visitorData() } }

    /** ¿Se puede descargar? (un byte basta para saberlo). */
    private fun works(url: String, ua: String): Boolean = runCatching {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 4000; c.readTimeout = 4000
        c.setRequestProperty("User-Agent", ua); c.setRequestProperty("Range", "bytes=0-0")
        val ok = c.responseCode in 200..299
        c.disconnect(); ok
    }.getOrDefault(false)

    private fun list(o: JSONObject?, key: String): List<JSONObject> = o?.optJSONArray(key)?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }.orEmpty()

    /**
     * Dirección del vídeo [url]. [maxHeight]: calidad máxima de imagen. [audioOnly]: solo el sonido.
     * Null si el camino rápido no vale para este enlace (entonces se usa yt-dlp).
     */
    fun resolve(url: String, audioOnly: Boolean, maxHeight: Int): Resolver.Stream? {
        val id = videoId(url) ?: return null
        val vd = visitorData() ?: return null
        val lang = java.util.Locale.getDefault()
        for (cl in clients.sortedBy { failures[it.name] ?: 0 }) {
            if ((failures[cl.name] ?: 0) >= 6) continue
            val client = JSONObject().put("clientName", cl.name).put("clientVersion", cl.version)
                .put("hl", lang.language.ifBlank { "es" }).put("gl", lang.country.ifBlank { "ES" }).put("visitorData", vd)
            cl.fields.forEach { (k, v) -> client.put(k, v) }
            val o = runCatching {
                post("https://www.youtube.com/youtubei/v1/player?prettyPrint=false",
                    JSONObject().put("videoId", id).put("context", JSONObject().put("client", client)).put("contentCheckOk", true).put("racyCheckOk", true),
                    mapOf("User-Agent" to cl.ua, "X-YouTube-Client-Name" to cl.id, "X-YouTube-Client-Version" to cl.version, "X-Goog-Visitor-Id" to vd))
            }.getOrNull() ?: continue
            if (o.optJSONObject("playabilityStatus")?.optString("status") != "OK") continue
            val details = o.optJSONObject("videoDetails")
            // Los directos van por yt-dlp (necesitan otro tipo de dirección).
            if (details?.optBoolean("isLive") == true || details?.optBoolean("isLiveContent") == true && details.optString("lengthSeconds") == "0") return null
            val formats = list(o.optJSONObject("streamingData"), "adaptiveFormats").filter { it.has("url") }
            val audio = bestAudio(formats) ?: continue
            val video = if (audioOnly) null else bestVideo(formats, maxHeight)
            if (!audioOnly && video == null) continue
            if (!works(audio.getString("url"), cl.ua)) { failures.merge(cl.name, 1, Int::plus); continue }
            failures.remove(cl.name)
            val thumbs = list(details?.optJSONObject("thumbnail"), "thumbnails")
            return Resolver.Stream(
                title = details?.optString("title").orEmpty().ifBlank { url },
                thumbnail = thumbs.maxByOrNull { it.optInt("width") }?.optString("url"),
                videoUrl = video?.getString("url"),
                audioUrl = audio.getString("url"),
                headers = mapOf("User-Agent" to cl.ua),
                durationMs = (details?.optString("lengthSeconds")?.toLongOrNull() ?: 0) * 1000,
                youtubeId = id,
                uploader = details?.optString("author").orEmpty(),
            )
        }
        return null
    }

    /** El mejor sonido: Opus (251) y luego AAC (140), sin la versión "comprimida" (DRC). */
    private fun bestAudio(formats: List<JSONObject>): JSONObject? {
        val audios = formats.filter { it.optString("mimeType").startsWith("audio/") && !it.optBoolean("isDrc") }
        val order = listOf(251, 140, 250, 249, 139)
        return audios.minByOrNull { order.indexOf(it.optInt("itag")).let { i -> if (i < 0) 99 else i } }
            ?: formats.filter { it.optString("mimeType").startsWith("audio/") }.maxByOrNull { it.optInt("bitrate") }
    }

    /** La mejor imagen hasta [maxHeight]: sin AV1 (pocos móviles lo decodifican bien) y sin HDR. */
    private fun bestVideo(formats: List<JSONObject>, maxHeight: Int): JSONObject? {
        val videos = formats.filter { it.optString("mimeType").startsWith("video/") && it.optInt("height") in 1..maxHeight }
        val hdr = { f: JSONObject -> f.optString("qualityLabel").contains("HDR") || f.optJSONObject("colorInfo")?.optString("transferCharacteristics")?.contains("SMPTEST2084") == true }
        val usable = videos.filter { !it.optString("mimeType").contains("av01") && !hdr(it) }.ifEmpty { videos }
        return usable.maxWithOrNull(compareBy<JSONObject>({ it.optInt("height") }, { it.optInt("fps") }, { if (it.optString("mimeType").contains("vp9")) 1 else 0 }, { it.optInt("bitrate") }))
    }
}
