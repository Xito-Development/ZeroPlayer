package dev.xito.player.data

import android.content.ContentUris
import android.net.Uri

/** Un archivo de vídeo o de audio, o un enlace de red. */
data class MediaEntry(
    val id: Long,
    val uri: Uri,
    val path: String?,
    val title: String,
    val artist: String = "",
    val album: String = "",
    val albumId: Long = 0,
    val duration: Long = 0,
    val isVideo: Boolean,
    val folder: String = "",
    val folderPath: String = "",
    val size: Long = 0,
    val width: Int = 0,
    val height: Int = 0,
    val added: Long = 0,
    val thumb: String? = null,      // carátula o miniatura de internet
    val remoteId: String? = null,   // identificador de YouTube (SponsorBlock)
    val live: Boolean = false,      // canal de TV o radio en directo (se reproduce tal cual, sin buscar el título)
    val alts: List<String> = emptyList(), // otras señales del mismo canal, por si la primera no funciona
    val epg: String? = null,        // identificador del canal en la guía de programación
    val subs: List<String> = emptyList(), // subtítulos externos por internet (los que manda el móvil a ZeroPlayer TV)
) {
    /** Identificador estable para guardar por dónde se quedó la reproducción. */
    val key: String get() = path ?: uri.toString()

    /** Lo que se le pasa al cargador de imágenes para la miniatura o la carátula. */
    val art: Any?
        get() = when {
            thumb != null -> thumb
            // Vídeos: miniatura que nunca sale negra (ver VideoThumbs).
            isVideo && (uri.scheme == "content" || path != null) -> VideoThumb(key, uri, path)
            albumId > 0 -> ContentUris.withAppendedId(ALBUM_ART, albumId)
            else -> null
        }

    val isNetwork: Boolean get() = uri.scheme?.let { it != "content" && it != "file" } ?: false

    companion object {
        private val ALBUM_ART: Uri = Uri.parse("content://media/external/audio/albumart")

        fun external(uri: Uri, title: String, isVideo: Boolean) = MediaEntry(
            id = uri.toString().hashCode().toLong(), uri = uri, path = null, title = title, isVideo = isVideo,
        )

        val VIDEO_EXTENSIONS = setOf("mp4", "mkv", "avi", "mov", "webm", "flv", "wmv", "m4v", "3gp", "ts", "mts", "m2ts", "mpg", "mpeg", "vob", "ogv", "divx", "rmvb", "asf", "f4v")
        val AUDIO_EXTENSIONS = setOf("mp3", "flac", "ogg", "opus", "m4a", "aac", "wav", "wma", "ape", "mka", "aiff", "amr", "mid", "ac3", "dts", "wv", "m4b", "oga")

        fun isVideoName(name: String) = name.substringAfterLast('.', "").lowercase() in VIDEO_EXTENSIONS
        fun isAudioName(name: String) = name.substringAfterLast('.', "").lowercase() in AUDIO_EXTENSIONS

        /** Un archivo encontrado al explorar carpetas. */
        fun fromFile(file: java.io.File) = MediaEntry(
            id = file.absolutePath.hashCode().toLong(), uri = Uri.fromFile(file), path = file.absolutePath,
            title = file.nameWithoutExtension, isVideo = isVideoName(file.name), folder = file.parentFile?.name.orEmpty(),
            folderPath = file.parent.orEmpty(), size = file.length(), added = file.lastModified() / 1000,
        )
    }
}

data class Album(val id: Long, val name: String, val artist: String, val tracks: List<MediaEntry>)
data class Artist(val name: String, val tracks: List<MediaEntry>)
data class Folder(val path: String, val name: String, val items: List<MediaEntry>)

fun formatTime(ms: Long): String {
    val total = (ms.coerceAtLeast(0) / 1000)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

fun formatSize(bytes: Long): String = when {
    bytes >= 1L shl 30 -> "%.1f GB".format(bytes / (1L shl 30).toDouble())
    bytes >= 1L shl 20 -> "%.0f MB".format(bytes / (1L shl 20).toDouble())
    else -> "%.0f KB".format(bytes / 1024.0)
}

fun resolutionLabel(w: Int, h: Int): String {
    val short = minOf(w, h)
    return when {
        short <= 0 -> ""
        short >= 2160 -> "4K"
        short >= 1440 -> "1440p"
        short >= 1080 -> "1080p"
        short >= 720 -> "720p"
        short >= 480 -> "480p"
        else -> "${short}p"
    }
}
