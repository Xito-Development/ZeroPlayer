package dev.xito.player.features

import dev.xito.player.data.I18n
import dev.xito.player.data.Library
import dev.xito.player.data.MediaEntry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Favoritas: las del móvil van a Favoritas; las de YouTube Music a la lista "Me gusta" (y a tu cuenta si has entrado). */
object Favorites {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private fun isRemote(e: MediaEntry) = e.remoteId != null && e.isNetwork && !e.live

    fun isFavorite(e: MediaEntry, favKeys: List<String> = Library.favorites.value, lists: List<MusicLists.MList> = MusicLists.lists.value): Boolean =
        if (isRemote(e)) lists.firstOrNull { it.source == "liked" }?.tracks?.any { it.id == e.remoteId } == true
        else e.key in favKeys

    fun toggle(e: MediaEntry) {
        if (isRemote(e)) {
            val t = YtMusic.Track.of(e) ?: return
            val list = MusicLists.lists.value.firstOrNull { it.source == "liked" } ?: MusicLists.add(I18n.L("Me gusta"), "liked", t.thumb, emptyList())
            val has = list.tracks.any { it.id == t.id }
            if (has) MusicLists.removeTrack(list.id, t.id) else MusicLists.addTrack(list.id, t)
            scope.launch { YtMusic.like(t.id, !has) }
        } else Library.toggleFavorite(e.key)
    }

    /** ¿Se puede marcar como favorita? (no los vídeos ni los directos). */
    fun supported(e: MediaEntry) = !e.isVideo && !e.live && (!e.isNetwork || e.remoteId != null)
}
