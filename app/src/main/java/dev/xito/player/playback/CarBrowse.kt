package dev.xito.player.playback

import android.content.ContentProvider
import android.content.ContentUris
import android.content.ContentValues
import android.database.Cursor
import android.graphics.Bitmap
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.support.v4.media.MediaBrowserCompat.MediaItem
import android.support.v4.media.MediaDescriptionCompat
import dev.xito.player.data.I18n
import dev.xito.player.data.Library
import dev.xito.player.data.MediaEntry
import dev.xito.player.data.MediaRepo
import dev.xito.player.features.MusicLists
import dev.xito.player.features.YtMusic
import java.io.File

/**
 * Lo que el coche (Tesla, Android Auto…) puede recorrer desde su pantalla: la cola, favoritas,
 * escuchadas hace poco, tus listas, las listas de YouTube Music y todas las canciones. También buscar.
 */
object CarBrowse {
    const val ROOT = "root"
    private var lastSearch: List<MediaEntry> = emptyList()

    private fun folder(id: String, title: String, subtitle: String? = null) = MediaItem(
        MediaDescriptionCompat.Builder().setMediaId(id).setTitle(title).setSubtitle(subtitle).build(), MediaItem.FLAG_BROWSABLE,
    )

    private fun song(id: String, e: MediaEntry): MediaItem {
        val info = NowInfo.of(e, null)
        return MediaItem(
            MediaDescriptionCompat.Builder().setMediaId(id).setTitle(info.title).setSubtitle(info.artist).setDescription(info.album).setIconUri(ArtProvider.uriFor(e)).build(),
            MediaItem.FLAG_PLAYABLE,
        )
    }

    private fun byKeys(keys: List<String>): List<MediaEntry> {
        val all = MediaRepo.audios.value.associateBy { it.key }
        return keys.mapNotNull { all[it] }
    }

    /** Canciones de cada carpeta del árbol. */
    fun entries(parent: String): List<MediaEntry> = when {
        parent == "queue" -> Player.state.value.queue
        parent == "fav" -> byKeys(Library.favorites.value)
        parent == "recent" -> byKeys(Library.history.value)
        parent == "songs" -> MediaRepo.audios.value.sortedBy { it.title.lowercase() }.take(800)
        parent == "search" -> lastSearch
        parent.startsWith("pl:") -> byKeys(Library.keysOf(parent.removePrefix("pl:")))
        parent.startsWith("ml:") -> MusicLists.lists.value.firstOrNull { it.id == parent.removePrefix("ml:") }?.tracks?.map { it.entry() }.orEmpty()
        else -> emptyList()
    }

    fun children(parent: String): List<MediaItem> = when (parent) {
        ROOT -> buildList {
            add(folder("queue", I18n.L("Cola de reproducción"), Player.state.value.current?.title))
            add(folder("fav", I18n.L("Favoritas")))
            add(folder("recent", I18n.L("Escuchadas hace poco")))
            if (Library.playlists.value.isNotEmpty()) add(folder("lists", I18n.L("Tus listas")))
            if (MusicLists.lists.value.isNotEmpty()) add(folder("ytm", I18n.L("Listas de YouTube Music y Spotify")))
            add(folder("songs", I18n.L("Todas las canciones")))
        }
        "lists" -> Library.playlists.value.map { folder("pl:${it.name}", it.name, "${it.keys.size} ${I18n.L("canciones")}") }
        "ytm" -> MusicLists.lists.value.map { folder("ml:${it.id}", it.name, "${it.tracks.size} ${I18n.L("canciones")}") }
        else -> entries(parent).take(500).mapIndexed { i, e -> song("$parent#$i", e) }
    }

    /** Toque en una canción desde el coche. */
    fun play(mediaId: String) {
        val parent = mediaId.substringBeforeLast('#')
        val index = mediaId.substringAfterLast('#').toIntOrNull() ?: 0
        if (parent == "queue") { Player.jumpTo(index); return }
        val list = entries(parent)
        if (list.isNotEmpty()) Player.playQueue(list, index.coerceIn(0, list.lastIndex))
    }

    /** Búsqueda por voz o con el teclado del coche: primero en el móvil, luego en YouTube Music. */
    suspend fun search(query: String, play: Boolean): List<MediaItem> {
        val q = query.trim().lowercase()
        val local = if (q.isBlank()) MediaRepo.audios.value.shuffled().take(50)
            else MediaRepo.audios.value.filter { it.title.lowercase().contains(q) || it.artist.lowercase().contains(q) || it.album.lowercase().contains(q) }
        lastSearch = local
        if (local.isEmpty() && q.isNotBlank()) {
            lastSearch = runCatching { YtMusic.search(query).tracks.filter { !it.video }.take(30).map { it.entry() } }.getOrDefault(emptyList())
        }
        if (play && lastSearch.isNotEmpty()) Player.playQueue(lastSearch, 0)
        return lastSearch.mapIndexed { i, e -> song("search#$i", e) }
    }
}

/**
 * Carátulas para el coche por dirección (content://…): algunos equipos Bluetooth y Android Auto
 * piden la imagen así en lugar de recibir el dibujo. Solo da las carátulas de lo que suena.
 */
class ArtProvider : ContentProvider() {
    override fun onCreate(): Boolean { dir = File(context!!.cacheDir, "carart").apply { mkdirs() }; return true }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
        val name = uri.lastPathSegment ?: return null
        if (!Regex("^[a-f0-9]{8,40}\\.jpg$").matches(name)) return null
        val f = File(dir ?: return null, name)
        if (!f.exists()) return null
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun getType(uri: Uri) = "image/jpeg"
    override fun query(uri: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<out String>?) = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<out String>?) = 0

    companion object {
        private const val AUTHORITY = "dev.xito.player.art"
        @Volatile private var dir: File? = null
        private var lastKey: String? = null
        private var lastGen: Int = -1

        private fun nameOf(key: String) = java.security.MessageDigest.getInstance("SHA-1").digest(key.toByteArray()).joinToString("") { "%02x".format(it) }.take(24) + ".jpg"

        /** Guarda la carátula de lo que suena y devuelve su dirección. */
        fun publish(key: String, bmp: Bitmap?): Uri? {
            val d = dir ?: return null
            if (bmp == null) return null
            val name = nameOf(key)
            val f = File(d, name)
            if (lastKey != key || lastGen != bmp.generationId || !f.exists()) {
                runCatching {
                    val scaled = if (bmp.width > 500) Bitmap.createScaledBitmap(bmp, 500, 500 * bmp.height / bmp.width, true) else bmp
                    f.outputStream().use { scaled.compress(Bitmap.CompressFormat.JPEG, 90, it) }
                }
                lastKey = key; lastGen = bmp.generationId
                // Solo se guardan las últimas.
                d.listFiles()?.sortedByDescending { it.lastModified() }?.drop(6)?.forEach { it.delete() }
            }
            return Uri.parse("content://$AUTHORITY/$name")
        }

        /** Imagen para una canción de las listas del coche (la de internet o la del disco). */
        fun uriFor(e: MediaEntry): Uri? = when {
            e.thumb?.startsWith("http") == true -> Uri.parse(e.thumb)
            e.albumId > 0 -> ContentUris.withAppendedId(Uri.parse("content://media/external/audio/albumart"), e.albumId)
            else -> null
        }
    }
}
