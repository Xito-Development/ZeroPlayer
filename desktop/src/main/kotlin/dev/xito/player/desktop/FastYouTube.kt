package dev.xito.player.desktop

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL

/**
 * Camino rápido para YouTube: la dirección del vídeo se pide directamente a YouTube (clientes de visionOS y de las
 * gafas Oculus, que la dan sin cifrar) en vez de arrancar yt-dlp. Menos de un segundo. Si no vale, null → yt-dlp.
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
    private val failures = java.util.concurrent.ConcurrentHashMap<String, Int>()

    fun videoId(url: String): String? {
        val u = runCatching { URI(url) }.getOrNull() ?: return null
        val host = u.host.orEmpty().lowercase()
        val segs = u.path.orEmpty().split('/').filter { it.isNotEmpty() }
        val query = u.rawQuery.orEmpty().split('&').associate { it.substringBefore('=') to it.substringAfter('=', "") }
        val id = when {
            host.endsWith("youtu.be") -> segs.firstOrNull()
            "youtube.com" in host || "youtube-nocookie.com" in host -> query["v"] ?: if (segs.size >= 2 && segs[0] in setOf("shorts", "embed", "live", "v")) segs[1] else null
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

    private fun visitorData(): String? {
        val now = System.currentTimeMillis()
        visitor?.takeIf { now - visitorAt < 12 * 3600_000L }?.let { return it }
        val o = runCatching {
            post("https://www.youtube.com/youtubei/v1/visitor_id?prettyPrint=false",
                JSONObject().put("context", JSONObject().put("client", JSONObject().put("clientName", "WEB").put("clientVersion", "2.20251110.01.00"))),
                mapOf("User-Agent" to "Mozilla/5.0"))
        }.getOrNull() ?: return null
        val v = o.optJSONObject("responseContext")?.optString("visitorData")?.takeIf { it.isNotBlank() } ?: return null
        visitor = v; visitorAt = now
        return v
    }

    fun warmUp() { runCatching { visitorData() } }

    private fun works(url: String): Boolean = runCatching {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 4000; c.readTimeout = 4000
        c.setRequestProperty("Range", "bytes=0-0")
        val ok = c.responseCode in 200..299
        c.disconnect(); ok
    }.getOrDefault(false)

    private fun list(o: JSONObject?, key: String): List<JSONObject> = o?.optJSONArray(key)?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }.orEmpty()

    fun resolve(url: String, maxHeight: Int, audioOnly: Boolean = false): Resolver.Stream? {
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
            if (details?.optBoolean("isLive") == true) return null
            val formats = list(o.optJSONObject("streamingData"), "adaptiveFormats").filter { it.has("url") }
            val audios = formats.filter { it.optString("mimeType").startsWith("audio/") && !it.optBoolean("isDrc") }
            val order = listOf(251, 140, 250, 249, 139)
            val audio = audios.minByOrNull { order.indexOf(it.optInt("itag")).let { i -> if (i < 0) 99 else i } } ?: continue
            val videos = formats.filter { it.optString("mimeType").startsWith("video/") && it.optInt("height") in 1..maxHeight }
            val hdr = { f: JSONObject -> f.optString("qualityLabel").contains("HDR") }
            val video = videos.filter { !it.optString("mimeType").contains("av01") && !hdr(it) }.ifEmpty { videos }
                .maxWithOrNull(compareBy<JSONObject>({ it.optInt("height") }, { it.optInt("fps") }, { if (it.optString("mimeType").contains("vp9")) 1 else 0 }, { it.optInt("bitrate") }))
            if (video == null && !audioOnly) continue
            if (!works(audio.getString("url"))) { failures.merge(cl.name, 1, Int::plus); continue }
            failures.remove(cl.name)
            // Música: solo el sonido (menos datos y empieza antes).
            if (audioOnly || video == null) return Resolver.Stream(details?.optString("title").orEmpty().ifBlank { url }, details?.optString("author"),
                audio.getString("url"), null, mapOf("User-Agent" to cl.ua), false)
            return Resolver.Stream(details?.optString("title").orEmpty().ifBlank { url }, details?.optString("author"),
                video.getString("url"), audio.getString("url"), mapOf("User-Agent" to cl.ua), true)
        }
        return null
    }
}
