package dev.xito.player.features

import dev.xito.player.data.I18n
import dev.xito.player.data.MediaEntry
import dev.xito.player.playback.Player
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/**
 * Ir a la página del artista, del álbum o del canal de lo que suena (o de cualquier canción o vídeo de YouTube).
 * La pantalla de YouTube Music o la de YouTube se abren solas al ver la petición.
 */
object YtNav {
    /** Página de YouTube Music que hay que abrir (artista o álbum). */
    val music = MutableStateFlow<YtMusic.Collection?>(null)
    /** Canal de YouTube que hay que abrir: (enlace a sus vídeos, nombre). */
    val channel = MutableStateFlow<Pair<String, String>?>(null)
    val busy = MutableStateFlow(false)
    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main)

    /** Igual que [go], sin esperar (aunque se cierre el menú desde el que se pidió). */
    fun open(e: MediaEntry, album: Boolean) { scope.launch { go(e, album) } }

    fun openMusic(c: YtMusic.Collection) { music.value = c }
    fun openChannel(id: String, name: String) { channel.value = "https://www.youtube.com/channel/$id/videos" to name }

    /** ¿Es un vídeo de YouTube "normal" (no una canción de YouTube Music)? Su autor se abre como canal de YouTube. */
    private fun plainVideo(e: MediaEntry) = e.isVideo && e.uri.host?.contains("music.youtube") != true

    /** El artista (o canal) o el álbum de [e]. Devuelve false si no tiene. */
    suspend fun go(e: MediaEntry, album: Boolean): Boolean {
        val id = e.remoteId?.takeIf { it.length == 11 } ?: FastYouTube.videoId(e.uri.toString())
        if (id == null) { Player.notices.tryEmit(I18n.L("Solo con canciones y vídeos de YouTube")); return false }
        busy.value = true
        try {
            val (artist, alb) = runCatching { YtMusic.songLinks(id) }.getOrDefault(null to null)
            if (album) {
                if (alb == null) { Player.notices.tryEmit(I18n.L("Esta canción no tiene página de álbum")); return false }
                openMusic(alb); return true
            }
            if (artist == null) { Player.notices.tryEmit(I18n.L("No se ha encontrado la página del artista")); return false }
            // Artistas de música → YouTube Music; canales de personas o vídeos normales → YouTube.
            if (artist.kind == YtMusic.Kind.ARTIST && !plainVideo(e)) openMusic(artist) else openChannel(artist.browseId, artist.title)
            return true
        } finally { busy.value = false }
    }
}
