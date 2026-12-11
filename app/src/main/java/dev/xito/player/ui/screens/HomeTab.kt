package dev.xito.player.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.xito.player.data.I18n
import dev.xito.player.data.Library
import dev.xito.player.data.MediaEntry
import dev.xito.player.data.MediaRepo
import dev.xito.player.data.Prefs
import dev.xito.player.playback.Player
import dev.xito.player.ui.components.Artwork
import dev.xito.player.ui.components.Gap
import dev.xito.player.ui.components.LocalActions
import dev.xito.player.ui.components.SectionTitle
import dev.xito.player.ui.components.ShortcutRow

/**
 * Pestaña Inicio (2.28): lo que suena o el vídeo a medias, tus accesos directos, botones rápidos a cada sección,
 * lo último que has puesto y lo nuevo del móvil. Todo a un toque.
 */
@Composable
fun HomeTab(
    bottomPad: Dp,
    onOpenFile: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onSub: (Sub) -> Unit,
    onTab: (Int) -> Unit,
    onContinueVideo: () -> Unit,
    onExpandPlayer: () -> Unit,
) {
    val actions = LocalActions.current
    val state by Player.state.collectAsState()
    val history by Library.history.collectAsState()
    val videos by MediaRepo.videos.collectAsState()
    val audios by MediaRepo.audios.collectAsState()
    val resumeV = Prefs.resumeVersion.collectAsState().value
    val played = remember(history, videos, audios) {
        val byKey = (videos + audios).associateBy { it.key }
        history.mapNotNull { byKey[it] }.distinctBy { it.key }.take(12)
    }
    val newVideos = remember(videos) { videos.distinctBy { it.key }.sortedByDescending { it.added }.take(12) }
    val newSongs = remember(audios) { audios.distinctBy { it.key }.sortedByDescending { it.added }.take(12) }
    var listen by remember { mutableStateOf(false) }
    if (listen) WhatsPlayingDialog { listen = false }
    var dialog by remember { mutableStateOf(false) }
    var link by remember { mutableStateOf<String?>(null) }
    if (dialog) UrlDialog({ dialog = false }) { u ->
        dialog = false
        if (dev.xito.player.features.Resolver.needsResolve(android.net.Uri.parse(u))) link = u else onOpenUrl(u)
    }
    link?.let { u -> dev.xito.player.ui.components.LinkSheet(u, { link = null; onOpenUrl(u) }, { link = null }) }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = bottomPad)) {
        item { Greeting() }
        // Lo que suena ahora (o el vídeo que dejaste a medias).
        item {
            val cur = state.current
            val last = remember(resumeV, state.current?.key) { Prefs.lastVideoInfo() }
            when {
                cur != null && state.audioMode -> NowCard(cur.art, cur.title, cur.artist.ifBlank { I18n.L("Sonando ahora") }, state.playing, onExpandPlayer) { Player.toggle() }
                last != null && last.second in 0.02f..0.97f -> ContinueCard(last.first, last.second, onContinueVideo)
            }
        }
        item { SectionTitle(I18n.L("Accesos directos")) }
        item { ShortcutRow(Modifier.padding(bottom = 4.dp)) }
        item { SectionTitle(I18n.L("Ir a")) }
        item {
            val c = MaterialTheme.colorScheme
            val tiles = listOf(
                Tile(Icons.Rounded.LibraryMusic, I18n.L("YouTube Music"), Color(0xFFE53935)) { onSub(Sub.Music) },
                Tile(Icons.Rounded.SmartDisplay, I18n.L("YouTube"), Color(0xFFD32F2F)) { onSub(Sub.YouTube) },
                Tile(Icons.Rounded.LiveTv, I18n.L("TV y radio"), Color(0xFF1E88E5)) { onSub(Sub.Tv) },
                Tile(Icons.Rounded.GraphicEq, I18n.L("¿Qué suena?"), c.primary) { listen = true },
                Tile(Icons.Rounded.FolderOpen, I18n.L("Abrir archivo"), Color(0xFF43A047), onOpenFile),
                Tile(Icons.Rounded.Link, I18n.L("Abrir enlace"), Color(0xFF8E24AA)) { dialog = true },
                Tile(Icons.Rounded.SwapHoriz, I18n.L("Enviar"), Color(0xFFFB8C00)) { onSub(Sub.Transfer) },
                Tile(Icons.Rounded.SdStorage, I18n.L("Archivos"), Color(0xFF546E7A)) { onSub(Sub.Files) },
            )
            Column(Modifier.padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                tiles.chunked(4).forEach { row ->
                    Row(Modifier.fillMaxWidth()) { row.forEach { TileView(it, Modifier.weight(1f)) } }
                }
            }
        }
        if (played.isNotEmpty()) {
            item { Gap(8.dp); SectionTitle(I18n.L("Reproducido hace poco")) }
            item {
                MediaStrip(played, wide = false) { list, i ->
                    val e = list[i]
                    if (e.isVideo) actions.playVideo(listOf(e), 0) else Player.playQueue(listOf(e), 0)
                }
            }
        }
        if (newVideos.isNotEmpty()) {
            item { Gap(8.dp); SectionHeaderMore(I18n.L("Vídeos nuevos")) { onTab(0) } }
            item { MediaStrip(newVideos, wide = true) { list, i -> actions.playVideo(list, i) } }
        }
        if (newSongs.isNotEmpty()) {
            item { Gap(8.dp); SectionHeaderMore(I18n.L("Música añadida")) { onTab(1) } }
            item { MediaStrip(newSongs, wide = false) { list, i -> Player.playQueue(list, i) } }
        }
    }
}

private data class Tile(val icon: ImageVector, val label: String, val color: Color, val onClick: () -> Unit)

@Composable
private fun TileView(t: Tile, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(20.dp)).clickable(onClick = t.onClick).padding(vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(54.dp).clip(RoundedCornerShape(18.dp)).background(t.color.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
            Icon(t.icon, null, Modifier.size(28.dp), tint = t.color)
        }
        Text(t.label, Modifier.padding(top = 6.dp, start = 2.dp, end = 2.dp), style = MaterialTheme.typography.labelMedium, maxLines = 2,
            overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }
}

/** Saludo según la hora y la fecha de hoy. */
@Composable
private fun Greeting() {
    val h = remember { java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY) }
    val hello = when (h) { in 6..13 -> I18n.L("Buenos días"); in 14..20 -> I18n.L("Buenas tardes"); else -> I18n.L("Buenas noches") }
    val date = remember {
        java.text.SimpleDateFormat("EEEE, d MMMM", java.util.Locale.getDefault()).format(java.util.Date()).replaceFirstChar { it.uppercase() }
    }
    Row(Modifier.statusBarsPadding().padding(start = 20.dp, end = 16.dp, top = 18.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(hello, style = MaterialTheme.typography.headlineLarge)
            Text(date, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(dev.xito.player.R.drawable.ic_logo), null, Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)))
    }
}

@Composable
private fun NowCard(art: Any?, title: String, sub: String, playing: Boolean, onOpen: () -> Unit, onToggle: () -> Unit) {
    Row(
        Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(28.dp))
            .background(MaterialTheme.colorScheme.primaryContainer).clickable(onClick = onOpen).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(art, Modifier.size(64.dp), RoundedCornerShape(18.dp))
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(I18n.L("SONANDO AHORA"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onPrimaryContainer, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.75f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box(Modifier.size(52.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary).clickable(onClick = onToggle), contentAlignment = Alignment.Center) {
            Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (playing) I18n.L("Pausa") else I18n.L("Reproducir"), tint = MaterialTheme.colorScheme.onPrimary)
        }
    }
}

@Composable
private fun ContinueCard(title: String, fraction: Float, onClick: () -> Unit) {
    Column(
        Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(28.dp))
            .background(MaterialTheme.colorScheme.secondaryContainer).clickable(onClick = onClick).padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(I18n.L("SEGUIR VIENDO"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSecondaryContainer, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Box(Modifier.padding(start = 12.dp).size(48.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.PlayArrow, null, tint = MaterialTheme.colorScheme.onPrimary)
            }
        }
        Gap(10.dp)
        LinearProgressIndicator(progress = { fraction }, Modifier.fillMaxWidth().clip(RoundedCornerShape(50)))
    }
}

@Composable
private fun SectionHeaderMore(title: String, onMore: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { SectionTitle(title) }
        Text(I18n.L("Ver todo"), Modifier.clip(RoundedCornerShape(50)).clickable(onClick = onMore).padding(horizontal = 12.dp, vertical = 6.dp),
            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
    }
}

/** Fila que se desliza de lado con miniaturas (vídeos, apaisadas) o carátulas (música, cuadradas). */
@Composable
private fun MediaStrip(list: List<MediaEntry>, wide: Boolean, onPlay: (List<MediaEntry>, Int) -> Unit) {
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        itemsIndexed(list, key = { _, e -> e.key }) { i, e ->
            val w = if (wide) 200.dp else 132.dp
            Column(Modifier.width(w).clip(RoundedCornerShape(20.dp)).clickable { onPlay(list, i) }) {
                Artwork(e.art, Modifier.fillMaxWidth().aspectRatio(if (wide || e.isVideo) 16f / 9f else 1f), RoundedCornerShape(20.dp), video = e.isVideo)
                Text(e.title, Modifier.padding(top = 6.dp, start = 2.dp), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!e.isVideo && e.artist.isNotBlank()) Text(e.artist, Modifier.padding(start = 2.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
