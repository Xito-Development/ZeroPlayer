package dev.xito.player.ui.components

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.xito.player.data.I18n

/** Qué hacer con un enlace: reproducirlo o descargar el vídeo o el audio en la mejor calidad. */
@Composable
fun LinkSheet(url: String, onPlay: () -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current.applicationContext
    XitoSheet(I18n.L("Enlace"), onDismiss) {
        Text(url, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Gap(14.dp)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            MenuRow(Icons.Rounded.PlayArrow, I18n.L("Reproducir"), I18n.L("Con la mejor calidad disponible")) { onPlay() }
            MenuRow(Icons.Rounded.Download, I18n.L("Descargar vídeo"), I18n.L("Se guarda en Películas/ZeroPlayer")) { startDownload(context, url, false); onDismiss() }
            MenuRow(Icons.Rounded.LibraryMusic, I18n.L("Descargar audio (MP3)"), I18n.L("Se guarda en Música/ZeroPlayer")) { startDownload(context, url, true); onDismiss() }
        }
    }
}

fun startDownload(context: android.content.Context, url: String, audio: Boolean) {
    Toast.makeText(context, I18n.L("Descargando… lo verás en Explorar"), Toast.LENGTH_SHORT).show()
    dev.xito.player.features.DownloadService.start(context, url, audio)
}
