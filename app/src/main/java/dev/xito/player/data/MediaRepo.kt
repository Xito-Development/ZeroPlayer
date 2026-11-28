package dev.xito.player.data

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Lee del teléfono la lista de vídeos y de música. */
object MediaRepo {
    val videos = MutableStateFlow<List<MediaEntry>>(emptyList())
    val audios = MutableStateFlow<List<MediaEntry>>(emptyList())
    val loading = MutableStateFlow(false)
    val loadedOnce = MutableStateFlow(false)

    // La búsqueda va en su propio ámbito: si la pantalla se recompone o la app vuelve de segundo plano a mitad,
    // no se corta (antes eso dejaba la lista vacía un momento y salía "No hay vídeos" aunque sí los había).
    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)
    private var job: kotlinx.coroutines.Job? = null

    suspend fun refresh(context: Context) {
        val app = context.applicationContext
        val running = synchronized(this) {
            job?.takeIf { it.isActive } ?: scope.launch {
                loading.value = true
                try {
                    val v = runCatching { query(app, video = true) }.getOrDefault(emptyList())
                    val a = runCatching { query(app, video = false) }.getOrDefault(emptyList())
                        .let { list -> if (Prefs.settings.value.hideShort) list.filter { it.duration == 0L || it.duration >= 30_000 } else list }
                    videos.value = v
                    audios.value = a
                    loadedOnce.value = true
                } finally {
                    loading.value = false
                }
            }.also { job = it }
        }
        running.join()
    }

    private fun query(context: Context, video: Boolean): List<MediaEntry> {
        val collection: Uri = if (video) {
            if (Build.VERSION.SDK_INT >= 29) MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
            else MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        } else {
            if (Build.VERSION.SDK_INT >= 29) MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
            else MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        }
        val common = listOf(
            MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.TITLE,
            MediaStore.MediaColumns.DATA, MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.DATE_ADDED,
            "duration",
        )
        val projection = if (video) common + listOf(MediaStore.MediaColumns.WIDTH, MediaStore.MediaColumns.HEIGHT)
        else common + listOf(MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.ALBUM, MediaStore.Audio.Media.ALBUM_ID)
        val selection = if (video) null else "${MediaStore.Audio.Media.IS_MUSIC} != 0"
        val out = ArrayList<MediaEntry>()
        context.contentResolver.query(collection, projection.toTypedArray(), selection, null, "${MediaStore.MediaColumns.DATE_ADDED} DESC")?.use { c ->
            val iId = c.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
            val iName = c.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
            val iTitle = c.getColumnIndex(MediaStore.MediaColumns.TITLE)
            val iData = c.getColumnIndex(MediaStore.MediaColumns.DATA)
            val iSize = c.getColumnIndex(MediaStore.MediaColumns.SIZE)
            val iAdded = c.getColumnIndex(MediaStore.MediaColumns.DATE_ADDED)
            val iDur = c.getColumnIndex("duration")
            val iW = c.getColumnIndex(MediaStore.MediaColumns.WIDTH)
            val iH = c.getColumnIndex(MediaStore.MediaColumns.HEIGHT)
            val iArtist = c.getColumnIndex(MediaStore.Audio.Media.ARTIST)
            val iAlbum = c.getColumnIndex(MediaStore.Audio.Media.ALBUM)
            val iAlbumId = c.getColumnIndex(MediaStore.Audio.Media.ALBUM_ID)
            while (c.moveToNext()) {
                val id = c.getLong(iId)
                val path = if (iData >= 0) c.getString(iData) else null
                val file = path?.let { File(it) }
                val display = (if (iName >= 0) c.getString(iName) else null) ?: file?.name ?: "Sin título"
                val tagTitle = if (iTitle >= 0) c.getString(iTitle) else null
                val title = if (video) display.substringBeforeLast('.') else (tagTitle?.takeIf { it.isNotBlank() } ?: display.substringBeforeLast('.'))
                val artist = (if (iArtist >= 0) c.getString(iArtist) else null).orEmpty().let { if (it == "<unknown>") "" else it }
                out += MediaEntry(
                    id = id,
                    uri = ContentUris.withAppendedId(collection, id),
                    path = path,
                    title = title,
                    artist = artist,
                    album = (if (iAlbum >= 0) c.getString(iAlbum) else null).orEmpty(),
                    albumId = if (iAlbumId >= 0) c.getLong(iAlbumId) else 0,
                    duration = if (iDur >= 0) c.getLong(iDur) else 0,
                    isVideo = video,
                    folder = file?.parentFile?.name ?: I18n.L("Almacenamiento"),
                    folderPath = file?.parent ?: "",
                    size = if (iSize >= 0) c.getLong(iSize) else 0,
                    width = if (iW >= 0) c.getInt(iW) else 0,
                    height = if (iH >= 0) c.getInt(iH) else 0,
                    added = if (iAdded >= 0) c.getLong(iAdded) else 0,
                )
            }
        }
        return out
    }

    fun albums(list: List<MediaEntry>): List<Album> = list.groupBy { it.albumId }
        .map { (id, tracks) ->
            Album(id, tracks.first().album.ifBlank { I18n.L("Álbum desconocido") },
                tracks.map { it.artist }.filter { it.isNotBlank() }.distinct().let { if (it.size == 1) it.first() else if (it.isEmpty()) "" else I18n.L("Varios artistas") },
                tracks.sortedBy { it.title.lowercase() })
        }.sortedBy { it.name.lowercase() }

    fun artists(list: List<MediaEntry>): List<Artist> = list.groupBy { it.artist.ifBlank { I18n.L("Artista desconocido") } }
        .map { (name, tracks) -> Artist(name, tracks.sortedBy { it.title.lowercase() }) }
        .sortedBy { it.name.lowercase() }

    /** Orden "natural": "Episodio 2" va antes que "Episodio 10". */
    fun naturalKey(t: String) = t.lowercase().replace(Regex("\\d+")) { it.value.padStart(8, '0') }

    /** Formas de ordenar una carpeta. */
    val folderSorts get() = listOf(I18n.L("Nombre (episodios)"), I18n.L("Nombre, al revés"), I18n.L("Más recientes"), I18n.L("Más antiguos"), I18n.L("Duración"), I18n.L("Tamaño"))

    fun sortFolder(list: List<MediaEntry>, mode: Int): List<MediaEntry> = when (mode) {
        1 -> list.sortedByDescending { naturalKey(it.title) }
        2 -> list.sortedByDescending { it.added }
        3 -> list.sortedBy { it.added }
        4 -> list.sortedByDescending { it.duration }
        5 -> list.sortedByDescending { it.size }
        else -> list.sortedBy { naturalKey(it.title) }
    }

    fun folders(list: List<MediaEntry>): List<Folder> = list.groupBy { it.folderPath }
        .map { (path, items) -> Folder(path, items.first().folder, items) }
        .sortedBy { it.name.lowercase() }

    /** Nombre legible de un archivo abierto desde otra app o desde el selector de archivos. */
    fun displayName(context: Context, uri: Uri): String {
        if (uri.scheme == "content") {
            runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getString(0)?.let { return it.substringBeforeLast('.') }
                }
            }
        }
        return (uri.lastPathSegment ?: uri.toString()).substringAfterLast('/').substringBeforeLast('.').ifBlank { uri.toString() }
    }
}
