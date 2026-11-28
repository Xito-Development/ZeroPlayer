package dev.xito.player.playback

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import androidx.core.content.ContextCompat
import dev.xito.player.R
import dev.xito.player.data.Epg
import dev.xito.player.data.I18n
import dev.xito.player.data.MediaEntry

/**
 * Qué se enseña fuera de la app (pantalla del coche, pantalla de bloqueo, relojes…):
 * título, artista y álbum limpios para cada tipo de contenido.
 */
object NowInfo {
    data class Text(val title: String, val artist: String, val album: String)

    fun of(cur: MediaEntry, nowPlaying: String?): Text {
        val np = nowPlaying?.takeIf { it.isNotBlank() && !it.equals(cur.title, true) }
        if (cur.live) {
            // TV: el programa de ahora; radio: la canción que anuncia la emisora ("Artista - Canción").
            val show = Epg.now(cur.epg)?.title
            if (show != null) return Text(show, cur.title, I18n.L("TV en directo"))
            if (np != null) {
                val parts = np.split(" - ", " – ", " — ", limit = 2)
                return if (parts.size == 2 && parts.all { it.isNotBlank() }) Text(parts[1].trim(), parts[0].trim(), cur.title)
                else Text(np, cur.title, I18n.L("En directo"))
            }
            return Text(cur.title, cur.artist.ifBlank { I18n.L("En directo") }, cur.album)
        }
        if (np != null && cur.isNetwork) {
            val parts = np.split(" - ", " – ", " — ", limit = 2)
            if (parts.size == 2 && parts.all { it.isNotBlank() }) return Text(parts[1].trim(), parts[0].trim(), cur.title)
        }
        val artist = cur.artist.ifBlank { if (cur.isVideo) cur.folder.ifBlank { I18n.L("Vídeo") } else I18n.L("Artista desconocido") }
        val album = cur.album.ifBlank { if (cur.isVideo && cur.folder.isNotBlank() && artist != cur.folder) cur.folder else "" }
        return Text(clean(cur.title), artist, album)
    }

    /** Quita la extensión y los guiones bajos de nombres de archivo ("mi_video.mp4" → "mi video"). */
    private fun clean(t: String): String {
        var s = t.trim()
        val ext = s.substringAfterLast('.', "")
        if (ext.length in 2..4 && ext.all { it.isLetterOrDigit() } && ext.lowercase() in exts) s = s.substringBeforeLast('.')
        if (!s.contains(' ') && s.count { it == '_' } >= 1) s = s.replace('_', ' ')
        return s.ifBlank { t }
    }

    private val exts = setOf("mp4", "mkv", "avi", "mov", "webm", "m4v", "3gp", "ts", "flv", "wmv", "mp3", "m4a", "flac", "ogg", "opus", "wav", "aac", "wma")

    /**
     * Carátula para el coche: cuadrada (los vídeos se recortan al centro para que no salgan
     * estirados) y con el logo de ZeroPlayer pequeño, en blanco y sin fondo, abajo a la derecha.
     */
    fun carArt(context: Context, src: Bitmap?, watermark: Boolean, accent: Int?): Bitmap {
        val size = 600
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        if (src != null && src.width > 0 && src.height > 0) {
            val side = minOf(src.width, src.height)
            val l = (src.width - side) / 2; val t = (src.height - side) / 2
            c.drawBitmap(src, Rect(l, t, l + side, t + side), Rect(0, 0, size, size), paint)
        } else {
            // Sin carátula: degradado con el logo grande en el centro.
            val base = accent ?: 0xFF1E6B52.toInt()
            paint.shader = LinearGradient(0f, 0f, size.toFloat(), size.toFloat(), base, darken(base), Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, size.toFloat(), size.toFloat(), paint)
            paint.shader = null
            ContextCompat.getDrawable(context, R.drawable.ic_notification)?.mutate()?.let { d ->
                d.colorFilter = PorterDuffColorFilter(0xFFFFFFFF.toInt(), PorterDuff.Mode.SRC_IN)
                val s = (size * 0.42f).toInt(); val o = (size - s) / 2
                d.setBounds(o, o, o + s, o + s); d.alpha = 235; d.draw(c)
            }
            return out
        }
        if (watermark) drawWatermark(context, c, size)
        return out
    }

    private fun drawWatermark(context: Context, c: Canvas, size: Int) {
        val d = ContextCompat.getDrawable(context, R.drawable.ic_notification)?.mutate() ?: return
        val wm = (size * 0.12f).toInt()
        val margin = size * 0.035f
        val logo = Bitmap.createBitmap(wm, wm, Bitmap.Config.ARGB_8888)
        d.colorFilter = PorterDuffColorFilter(0xFFFFFFFF.toInt(), PorterDuff.Mode.SRC_IN)
        d.setBounds(0, 0, wm, wm); d.draw(Canvas(logo))
        val x = size - margin - wm; val y = size - margin - wm
        // Sombra muy suave solo para que el logo blanco se vea también sobre carátulas claras.
        val offset = IntArray(2)
        val shadow = logo.extractAlpha(Paint().apply { maskFilter = BlurMaskFilter(wm * 0.09f, BlurMaskFilter.Blur.NORMAL) }, offset)
        c.drawBitmap(shadow, x + offset[0], y + offset[1] + wm * 0.03f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x59000000 })
        c.drawBitmap(logo, null, RectF(x, y, x + wm, y + wm), Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { alpha = 240 })
        shadow.recycle(); logo.recycle()
    }

    private fun darken(c: Int): Int {
        val f = 0.45f
        return (0xFF shl 24) or (((c shr 16 and 0xFF) * f).toInt() shl 16) or (((c shr 8 and 0xFF) * f).toInt() shl 8) or ((c and 0xFF) * f).toInt()
    }
}
