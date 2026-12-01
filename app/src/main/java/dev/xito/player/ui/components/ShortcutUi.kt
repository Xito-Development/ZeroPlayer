package dev.xito.player.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddToHomeScreen
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Lan
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.xito.player.data.I18n
import dev.xito.player.data.Shortcuts
import dev.xito.player.playback.Player
import kotlinx.coroutines.launch

/** Icono y color de cada acceso directo (los mismos tonos que los iconos de la pantalla de inicio). */
private fun look(item: Shortcuts.Item): Pair<ImageVector, Color> = when (item.kind) {
    "sec" -> when (item.target) {
        "ytmusic" -> Icons.Rounded.LibraryMusic to Color(0xFFE5484D)
        "youtube" -> Icons.Rounded.SmartDisplay to Color(0xFFE53935)
        "tv" -> Icons.Rounded.LiveTv to Color(0xFF3F7DE8)
        "videos" -> Icons.Rounded.VideoLibrary to Color(0xFF3F7DE8)
        "music" -> Icons.Rounded.MusicNote to Color(0xFFF97316)
        "files" -> Icons.Rounded.SdStorage to Color(0xFFF2A93B)
        "network" -> Icons.Rounded.Lan to Color(0xFF64748B)
        "transfer" -> Icons.Rounded.SwapHoriz to Color(0xFF19A974)
        else -> Icons.Rounded.Explore to Color(0xFF19C37D)
    }
    else -> when (item.target.substringBefore('|')) {
        "ARTIST", "artist" -> Icons.Rounded.Person to Color(0xFFEC4899)
        "ALBUM", "album" -> Icons.Rounded.Album to Color(0xFFF97316)
        "folder" -> Icons.Rounded.Folder to Color(0xFFF2A93B)
        else -> Icons.AutoMirrored.Rounded.PlaylistPlay to Color(0xFFE5484D)
    }
}

/**
 * Opciones de un acceso directo: ponerlo en la pantalla de inicio del móvil y/o en Explorar (dentro de la app).
 * [art] es la carátula local (si la hay) para el icono.
 */
@Composable
fun ShortcutSheet(item: Shortcuts.Item, art: Any? = null, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pinned by Shortcuts.list.collectAsState()
    val inApp = pinned.any { it.id == item.id }
    XitoSheet(I18n.L("Acceso directo"), onDismiss) {
        Text(item.label, Modifier.padding(horizontal = 24.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Box(Modifier.size(8.dp))
        MenuRow(Icons.Rounded.AddToHomeScreen, I18n.L("En la pantalla de inicio del móvil"), I18n.L("Un icono que lo abre directamente")) {
            scope.launch { Shortcuts.pin(context, item, art); onDismiss() }
        }
        if (inApp) MenuRow(Icons.Rounded.Delete, I18n.L("Quitar de Explorar"), danger = true) { Shortcuts.removeInApp(item); onDismiss() }
        else MenuRow(Icons.Rounded.PushPin, I18n.L("En Explorar"), I18n.L("Arriba del todo, dentro de ZeroPlayer")) {
            Shortcuts.addInApp(item); Player.notices.tryEmit(I18n.L("Añadido a Explorar")); onDismiss()
        }
    }
}

/** Elegir una sección para crear su acceso directo. */
@Composable
fun AddShortcutSheet(onDismiss: () -> Unit) {
    var chosen by remember { mutableStateOf<Shortcuts.Item?>(null) }
    chosen?.let { ShortcutSheet(it) { chosen = null; onDismiss() }; return }
    XitoSheet(I18n.L("Añadir acceso directo"), onDismiss) {
        Text(
            I18n.L("Elige una sección. También puedes crear accesos a listas, álbumes, artistas y carpetas con el botón de chincheta de cada una."),
            Modifier.padding(horizontal = 24.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Box(Modifier.size(8.dp))
        Shortcuts.sections.forEach { (name, target, _) ->
            val it = Shortcuts.section(target) ?: return@forEach
            MenuRow(look(it).first, I18n.L(name)) { chosen = it }
        }
    }
}

/** Fila de accesos directos arriba de Explorar (mantén pulsado uno para moverlo o quitarlo). */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ShortcutRow(modifier: Modifier = Modifier) {
    val list by Shortcuts.list.collectAsState()
    var adding by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Shortcuts.Item?>(null) }
    if (adding) AddShortcutSheet { adding = false }
    editing?.let { e ->
        XitoSheet(e.label, { editing = null }) {
            MenuRow(Icons.AutoMirrored.Rounded.ArrowBack, I18n.L("Mover a la izquierda")) { Shortcuts.move(e, -1); editing = null }
            MenuRow(Icons.AutoMirrored.Rounded.ArrowForward, I18n.L("Mover a la derecha")) { Shortcuts.move(e, 1); editing = null }
            val context = LocalContext.current
            val scope = rememberCoroutineScope()
            MenuRow(Icons.Rounded.AddToHomeScreen, I18n.L("En la pantalla de inicio del móvil")) { scope.launch { Shortcuts.pin(context, e); editing = null } }
            MenuRow(Icons.Rounded.Delete, I18n.L("Quitar de Explorar"), danger = true) { Shortcuts.removeInApp(e); editing = null }
        }
    }
    LazyRow(modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        items(list, key = { it.id }) { sc ->
            val (icon, tint) = look(sc)
            Column(
                Modifier.animateItem().width(84.dp).clip(RoundedCornerShape(20.dp))
                    .combinedClickable(onLongClick = { editing = sc }) { Shortcuts.request.value = sc }
                    .padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(Modifier.size(56.dp).clip(CircleShape).background(tint), contentAlignment = Alignment.Center) {
                    if (sc.thumb != null) Artwork(sc.thumb, Modifier.size(56.dp), CircleShape, iconSize = 24.dp)
                    else Icon(icon, null, Modifier.size(28.dp), tint = Color.White)
                }
                Text(sc.label, Modifier.padding(top = 6.dp, start = 4.dp, end = 4.dp), style = MaterialTheme.typography.labelMedium, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
        item(key = "add") {
            Column(Modifier.width(84.dp).clip(RoundedCornerShape(20.dp)).combinedClickable { adding = true }.padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(56.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Add, null, Modifier.size(28.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(if (list.isEmpty()) I18n.L("Acceso directo") else I18n.L("Añadir"), Modifier.padding(top = 6.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
    }
}
