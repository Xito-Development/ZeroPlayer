package dev.xito.player.features

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.palette.graphics.Palette
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import dev.xito.player.data.I18n
import dev.xito.player.data.MediaEntry
import dev.xito.player.playback.Player
import dev.xito.player.ui.components.Gap
import dev.xito.player.ui.components.LoadingBlob
import dev.xito.player.ui.components.XitoSheet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Compartir unas líneas de la letra como imagen (como en Echo Music / Spotify): la carátula difuminada de fondo,
 * la canción arriba y las líneas en grande. Se elige qué líneas (hasta 5) y el estilo.
 */
object LyricsCard {
    const val W = 1080
    const val H = 1350
    private const val PAD = 96f

    /** 0 carátula, 1 color, 2 oscuro, 3 claro. */
    fun render(art: Bitmap?, title: String, artist: String, lines: List<String>, style: Int): Bitmap {
        val bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val palette = art?.let { runCatching { Palette.from(it).generate() }.getOrNull() }
        val vibrant = palette?.getVibrantColor(palette.getDominantColor(0xFF6750A4.toInt())) ?: 0xFF6750A4.toInt()
        val darkMuted = palette?.getDarkMutedColor(0xFF1C1B1F.toInt()) ?: 0xFF1C1B1F.toInt()
        val light = style == 3
        val ink = if (light) 0xFF1A1A1A.toInt() else 0xFFFFFFFF.toInt()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        when (style) {
            0 -> {
                if (art != null) {
                    // "Difuminado" barato: la carátula reducida a 10×10 y ampliada con filtro.
                    val tiny = Bitmap.createScaledBitmap(art, 10, 10, true)
                    c.drawBitmap(Bitmap.createScaledBitmap(tiny, W / 4, H / 4, true), null, RectF(0f, 0f, W.toFloat(), H.toFloat()), paint)
                } else c.drawColor(darkMuted)
                paint.shader = LinearGradient(0f, 0f, 0f, H.toFloat(), intArrayOf(0x33000000, 0x77000000, 0xAA000000.toInt()), null, Shader.TileMode.CLAMP)
                c.drawRect(0f, 0f, W.toFloat(), H.toFloat(), paint); paint.shader = null
            }
            1 -> {
                paint.shader = LinearGradient(0f, 0f, W.toFloat(), H.toFloat(), vibrant, darkMuted, Shader.TileMode.CLAMP)
                c.drawRect(0f, 0f, W.toFloat(), H.toFloat(), paint); paint.shader = null
            }
            2 -> c.drawColor(0xFF101012.toInt())
            else -> c.drawColor(0xFFF6F3EE.toInt())
        }
        // Brillo de cristal arriba.
        paint.shader = LinearGradient(0f, 0f, 0f, H * 0.4f, (if (light) 0x22FFFFFF else 0x18FFFFFF), 0x00FFFFFF, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, W.toFloat(), H * 0.4f, paint); paint.shader = null

        // Cabecera: carátula + título + artista.
        val artSize = 150f
        val top = PAD
        if (art != null) {
            val path = android.graphics.Path().apply { addRoundRect(RectF(PAD, top, PAD + artSize, top + artSize), 28f, 28f, android.graphics.Path.Direction.CW) }
            c.save(); c.clipPath(path)
            c.drawBitmap(art, null, RectF(PAD, top, PAD + artSize, top + artSize), paint)
            c.restore()
        }
        val textX = if (art != null) PAD + artSize + 32f else PAD
        val headW = (W - textX - PAD).toInt()
        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = ink; textSize = 46f; typeface = Typeface.create("sans-serif-medium", Typeface.BOLD) }
        val t = android.text.TextUtils.ellipsize(title, tp, headW.toFloat(), android.text.TextUtils.TruncateAt.END).toString()
        c.drawText(t, textX, top + 64f, tp)
        tp.textSize = 36f; tp.typeface = Typeface.create("sans-serif", Typeface.NORMAL); tp.alpha = 190
        c.drawText(android.text.TextUtils.ellipsize(artist, tp, headW.toFloat(), android.text.TextUtils.TruncateAt.END).toString(), textX, top + 118f, tp)

        // Las líneas, lo más grandes que quepan.
        val text = lines.joinToString("\n").trim()
        val lp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = ink; typeface = Typeface.create("sans-serif-black", Typeface.NORMAL) }
        val width = (W - PAD * 2).toInt()
        val maxH = H - (top + artSize + 90f) - 190f
        var size = 84f
        var layout: StaticLayout
        while (true) {
            lp.textSize = size
            layout = StaticLayout.Builder.obtain(text, 0, text.length, lp, width).setAlignment(Layout.Alignment.ALIGN_NORMAL).setLineSpacing(0f, 1.1f).build()
            if (layout.height <= maxH || size <= 40f) break
            size -= 4f
        }
        val y = top + artSize + 90f + (maxH - layout.height).coerceAtLeast(0f) / 2f
        c.save(); c.translate(PAD, y); layout.draw(c); c.restore()

        // Pie: la marca.
        val fp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = ink; alpha = 170; textSize = 34f; typeface = Typeface.create("sans-serif-medium", Typeface.BOLD) }
        c.drawText("♪ ZeroPlayer", PAD, H - PAD + 10f, fp)
        return bmp
    }

    suspend fun loadArt(context: Context, model: Any?): Bitmap? = withContext(Dispatchers.IO) {
        if (model == null) return@withContext null
        runCatching {
            val req = ImageRequest.Builder(context).data(model).size(600).allowHardware(false).build()
            (SingletonImageLoader.get(context).execute(req) as? SuccessResult)?.image?.toBitmap()
        }.getOrNull()
    }

    fun share(context: Context, bmp: Bitmap) {
        val dir = File(context.cacheDir, "share").apply { mkdirs() }
        val file = File(dir, "letra.png")
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val send = Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(send, I18n.L("Compartir letra")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }

    /** Guarda en Imágenes/ZeroPlayer (Android 10 o más, sin pedir permisos). */
    fun save(context: Context, bmp: Bitmap): Boolean = runCatching {
        if (Build.VERSION.SDK_INT < 29) return false
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "ZeroPlayer-letra-${System.currentTimeMillis()}.png")
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/ZeroPlayer")
        }
        val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return false
        context.contentResolver.openOutputStream(uri)?.use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) } != null
    }.getOrDefault(false)
}

/** Hoja para elegir líneas y estilo, con la vista previa real de la imagen. */
@Composable
fun LyricsShareSheet(entry: MediaEntry, lines: List<String>, start: Int, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val first = (start - 2).coerceAtLeast(0)
    val window = remember(lines, start) { (first until (start + 10).coerceAtMost(lines.size)).filter { lines[it].isNotBlank() } }
    var picked by remember(lines, start) {
        mutableStateOf(listOf(start, start + 1).filter { it in lines.indices && lines[it].isNotBlank() }.toSet())
    }
    var style by remember { mutableIntStateOf(0) }
    var art by remember { mutableStateOf<Bitmap?>(null) }
    var preview by remember { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(entry.key) { art = LyricsCard.loadArt(context, entry.art) }
    LaunchedEffect(picked, style, art) {
        val chosen = picked.sorted().map { lines[it] }
        preview = withContext(Dispatchers.Default) { LyricsCard.render(art, entry.title, entry.artist.orEmpty(), chosen.ifEmpty { listOf("♪") }, style) }
    }
    XitoSheet(I18n.L("Compartir letra"), onDismiss) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            val p = preview
            if (p == null) Box(Modifier.size(200.dp), contentAlignment = Alignment.Center) { LoadingBlob() }
            else Image(p.asImageBitmap(), I18n.L("Vista previa"), Modifier.fillMaxWidth(0.62f).aspectRatio(LyricsCard.W / LyricsCard.H.toFloat()).clip(RoundedCornerShape(20.dp)))
        }
        Gap(12.dp)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(I18n.L("Carátula"), I18n.L("Color"), I18n.L("Oscuro"), I18n.L("Claro")).forEachIndexed { i, n ->
                FilterChip(style == i, { style = i }, label = { Text(n) })
            }
        }
        Gap(8.dp)
        Text(I18n.L("Elige hasta 5 líneas"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState())) {
            window.forEach { i ->
                val on = i in picked
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                        .background(if (on) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface)
                        .clickable { picked = if (on) picked - i else if (picked.size < 5) picked + i else picked }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(if (on) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked, null, Modifier.size(20.dp), tint = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(lines[i], Modifier.padding(start = 10.dp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Gap(12.dp)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button({ preview?.let { LyricsCard.share(context, it) } }, enabled = preview != null && picked.isNotEmpty()) {
                Icon(Icons.Rounded.Share, null, Modifier.size(18.dp)); Text("  " + I18n.L("Compartir"))
            }
            if (Build.VERSION.SDK_INT >= 29) FilledTonalButton({
                val p = preview ?: return@FilledTonalButton
                scope.launch {
                    val ok = withContext(Dispatchers.IO) { LyricsCard.save(context, p) }
                    Player.notices.tryEmit(if (ok) I18n.L("Imagen guardada en Imágenes/ZeroPlayer") else I18n.L("No se pudo guardar la imagen"))
                }
            }, enabled = preview != null && picked.isNotEmpty()) {
                Icon(Icons.Rounded.Save, null, Modifier.size(18.dp)); Text("  " + I18n.L("Guardar"))
            }
        }
    }
}
