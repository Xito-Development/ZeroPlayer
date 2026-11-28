package dev.xito.player.ui.components

import androidx.compose.runtime.staticCompositionLocalOf
import dev.xito.player.data.MediaEntry

/** Acciones que necesitan a la actividad: abrir el vídeo, compartir o eliminar archivos. */
class AppActions(
    val playVideo: (List<MediaEntry>, Int) -> Unit = { _, _ -> },
    val showVideo: () -> Unit = {},
    val share: (MediaEntry) -> Unit = {},
    val delete: (MediaEntry) -> Unit = {},
    val openUri: (android.net.Uri, String) -> Unit = { _, _ -> },
)

val LocalActions = staticCompositionLocalOf { AppActions() }
