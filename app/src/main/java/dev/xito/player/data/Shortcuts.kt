package dev.xito.player.data

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Shader
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import dev.xito.player.MainActivity
import dev.xito.player.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import coil3.request.allowHardware
import coil3.toBitmap

/**
 * Accesos directos (2.22): a una sección (YouTube Music, TV…), a una página de YouTube Music (lista, álbum, artista)
 * o a una colección del móvil (carpeta, álbum, artista, lista). Se pueden poner en la pantalla de inicio del móvil y
 * también dentro de la app, arriba en Explorar.
 */
object Shortcuts {
    const val ACTION = "dev.xito.player.OPEN_SHORTCUT"
    private const val EXTRA = "zp.sc"

    /**
     * [kind]: "sec" (sección: [target] = ytmusic, youtube, tv, files, network, transfer, videos, music, explore),
     * "ytm" ([target] = TIPO|browseId) o "local" ([target] = folder|ruta|v, album|nombre, artist|nombre, playlist|id).
     */
    data class Item(val kind: String, val target: String, val label: String, val sub: String = "", val thumb: String? = null) {
        val id: String get() = (kind + ":" + target).hashCode().toUInt().toString(36)
        fun json(): JSONObject = JSONObject().put("k", kind).put("t", target).put("l", label).put("s", sub).put("th", thumb ?: JSONObject.NULL)
        companion object {
            fun of(o: JSONObject?): Item? {
                o ?: return null
                val k = o.optString("k"); val t = o.optString("t"); val l = o.optString("l")
                if (k !in setOf("sec", "ytm", "local") || t.isBlank() || l.isBlank() || t.length > 2000 || l.length > 200) return null
                return Item(k, t, l, o.optString("s").take(200), o.optString("th").takeIf { it.startsWith("https://") })
            }
        }
    }

    /** Secciones que se pueden elegir (nombre, destino, icono). */
    val sections = listOf(
        Triple("YouTube Music", "ytmusic", R.drawable.sc_music),
        Triple("YouTube", "youtube", R.drawable.sc_youtube),
        Triple("TV y radio en directo", "tv", R.drawable.sc_tv),
        Triple("Vídeos", "videos", R.drawable.sc_videos),
        Triple("Música", "music", R.drawable.sc_album),
        Triple("Explorar", "explore", R.drawable.sc_explore),
        Triple("Almacenamiento", "files", R.drawable.sc_folder),
        Triple("Red local", "network", R.drawable.sc_network),
        Triple("Enviar archivos", "transfer", R.drawable.sc_transfer),
    )

    fun section(target: String) = sections.firstOrNull { it.second == target }?.let { Item("sec", it.second, I18n.L(it.first)) }

    /** Los que están dentro de la app (Explorar). */
    val list = MutableStateFlow(load())
    /** Acceso directo que hay que abrir (lo atiende la pantalla principal). */
    val request = MutableStateFlow<Item?>(null)

    private fun load(): List<Item> = runCatching {
        val a = JSONArray(Prefs.getString("shortcuts") ?: "[]")
        (0 until a.length()).mapNotNull { Item.of(a.optJSONObject(it)) }
    }.getOrDefault(emptyList())

    private fun save(l: List<Item>) { list.value = l; Prefs.putString("shortcuts", JSONArray().apply { l.forEach { put(it.json()) } }.toString()) }

    fun inApp(item: Item) = list.value.any { it.id == item.id }
    fun addInApp(item: Item) { if (!inApp(item)) save((list.value + item).take(24)) }
    fun removeInApp(item: Item) = save(list.value.filterNot { it.id == item.id })
    fun move(item: Item, by: Int) {
        val l = list.value.toMutableList(); val i = l.indexOfFirst { it.id == item.id }; val j = i + by
        if (i < 0 || j !in l.indices) return
        l.add(j, l.removeAt(i)); save(l)
    }

    fun intent(context: Context, item: Item): Intent = Intent(context, MainActivity::class.java)
        .setAction(ACTION).putExtra(EXTRA, item.json().toString())
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)

    /** Lee el acceso directo de un intent (de la pantalla de inicio o de los atajos del icono). */
    fun from(intent: Intent?): Item? {
        if (intent?.action != ACTION) return null
        return Item.of(runCatching { JSONObject(intent.getStringExtra(EXTRA).orEmpty()) }.getOrNull())
    }

    fun canPin(context: Context) = ShortcutManagerCompat.isRequestPinShortcutSupported(context)

    private fun iconRes(item: Item): Int = when (item.kind) {
        "sec" -> sections.firstOrNull { it.second == item.target }?.third ?: R.drawable.sc_explore
        "ytm" -> when (item.target.substringBefore('|')) { "ARTIST" -> R.drawable.sc_artist; "ALBUM" -> R.drawable.sc_album; else -> R.drawable.sc_playlist }
        else -> when (item.target.substringBefore('|')) { "folder" -> R.drawable.sc_folder; "artist" -> R.drawable.sc_artist; "album" -> R.drawable.sc_album; else -> R.drawable.sc_playlist }
    }

    /** Carátula redonda (para el icono del acceso directo). */
    private suspend fun roundArt(context: Context, data: Any?): Bitmap? = withContext(Dispatchers.IO) {
        data ?: return@withContext null
        runCatching {
            val req = coil3.request.ImageRequest.Builder(context).data(data).size(192).allowHardware(false).build()
            val img = (coil3.SingletonImageLoader.get(context).execute(req) as? coil3.request.SuccessResult)?.image ?: return@runCatching null
            val src = img.toBitmap(192, 192)
            val out = Bitmap.createBitmap(192, 192, Bitmap.Config.ARGB_8888)
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = BitmapShader(src, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
            Canvas(out).drawCircle(96f, 96f, 96f, p)
            out
        }.getOrNull()
    }

    /**
     * Pide al móvil que ponga el acceso directo en la pantalla de inicio (sale su aviso para colocarlo).
     * [art] es la carátula si es de una canción local (si no, se usa la de internet o un icono).
     */
    suspend fun pin(context: Context, item: Item, art: Any? = null): Boolean {
        if (!canPin(context)) { dev.xito.player.playback.Player.notices.tryEmit(I18n.L("Tu pantalla de inicio no permite añadir accesos directos")); return false }
        val bmp = roundArt(context, art ?: item.thumb)
        val icon = bmp?.let { IconCompat.createWithBitmap(it) } ?: IconCompat.createWithResource(context, iconRes(item))
        val info = ShortcutInfoCompat.Builder(context, "pin_" + item.id)
            .setShortLabel(item.label.take(24)).setLongLabel(item.label.take(60))
            .setIcon(icon).setIntent(intent(context, item)).build()
        return runCatching { ShortcutManagerCompat.requestPinShortcut(context, info, null) }.getOrDefault(false)
    }

    /** Atajos al mantener pulsado el icono de la app. */
    fun publishAppShortcuts(context: Context) {
        runCatching {
            val l = listOf("ytmusic", "youtube", "tv").mapIndexedNotNull { i, t ->
                val it = section(t) ?: return@mapIndexedNotNull null
                ShortcutInfoCompat.Builder(context, "app_$t").setShortLabel(it.label).setRank(i)
                    .setIcon(IconCompat.createWithResource(context, iconRes(it))).setIntent(intent(context, it)).build()
            } + ShortcutInfoCompat.Builder(context, "app_recognize").setShortLabel(I18n.L("¿Qué suena?")).setRank(3)
                .setIcon(IconCompat.createWithResource(context, R.drawable.sc_recognize))
                .setIntent(Intent(context, MainActivity::class.java).setAction(Intent.ACTION_MAIN).putExtra("zp.open", "recognize")).build()
            ShortcutManagerCompat.setDynamicShortcuts(context, l)
        }
    }
}
