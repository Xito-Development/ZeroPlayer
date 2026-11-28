package dev.xito.player.features

import android.content.Context
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.provider.Settings
import dev.xito.player.data.I18n
import dev.xito.player.data.MediaEntry
import dev.xito.player.playback.Player

/** Compartir canciones con un enlace que abre en cualquier app (song.link) y ponerlas de tono de llamada. */
object SongShare {
    /** ¿Tiene enlace de YouTube / YouTube Music? */
    fun canLink(e: MediaEntry?) = e?.remoteId?.length == 11

    /** Enlace de Odesli (song.link): quien lo abre elige Spotify, Apple Music, YouTube Music, Deezer… */
    fun link(videoId: String) = "https://song.link/y/$videoId"

    fun shareLink(context: Context, title: String, artist: String, videoId: String) {
        val text = listOf(title, artist).filter { it.isNotBlank() }.joinToString(" — ") + "\n" + link(videoId)
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text).putExtra(Intent.EXTRA_SUBJECT, title)
        context.startActivity(Intent.createChooser(send, I18n.L("Compartir canción")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** ¿Se puede poner de tono? (canciones del teléfono). */
    fun canRingtone(e: MediaEntry?) = e != null && !e.isVideo && e.uri.scheme == "content"

    fun setRingtone(context: Context, e: MediaEntry) {
        if (!Settings.System.canWrite(context)) {
            Player.notices.tryEmit(I18n.L("Permite a ZeroPlayer cambiar los ajustes del sistema y vuelve a tocar «Poner como tono»"))
            runCatching {
                context.startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            return
        }
        val ok = runCatching { RingtoneManager.setActualDefaultRingtoneUri(context, RingtoneManager.TYPE_RINGTONE, e.uri) }.isSuccess
        Player.notices.tryEmit(if (ok) I18n.L("«{0}» es ahora tu tono de llamada", e.title) else I18n.L("No se pudo poner como tono"))
    }
}
