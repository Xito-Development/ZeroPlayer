package dev.xito.player.ui.screens

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.xito.player.data.I18n
import dev.xito.player.data.Prefs
import dev.xito.player.features.Resolver
import dev.xito.player.features.YouTubeHistory
import dev.xito.player.ui.components.ExpressiveLoader
import dev.xito.player.ui.components.Gap
import dev.xito.player.ui.components.LocalActions
import dev.xito.player.ui.components.bouncyClick
import kotlinx.coroutines.launch

/**
 * YouTube dentro de ZeroPlayer: buscar vídeos y directos, abrir listas y canales, y seguir por donde ibas.
 * Todo pasa por yt-dlp (sin anuncios ni cuenta).
 */
@Composable
fun YouTubeScreen(bottomPad: Dp, onOpenUrl: (String) -> Unit, onExit: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val actions = LocalActions.current
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    var query by rememberSaveable { mutableStateOf("") }
    var liveOnly by rememberSaveable { mutableStateOf(false) }
    var results by remember { mutableStateOf<List<Resolver.YtVideo>?>(null) }
    var title by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val history by YouTubeHistory.items.collectAsState()
    val resumeVersion by Prefs.resumeVersion.collectAsState()
    LaunchedEffect(Unit) { YouTubeHistory.load() }

    BackHandler { if (results != null) { results = null; error = null } else onExit() }

    fun play(list: List<Resolver.YtVideo>, index: Int) = actions.playVideo(list.map { it.entry() }, index)

    /** Los vídeos de un canal (al tocar su nombre o desde «Ir al canal»). */
    fun openChannel(url: String, name: String) {
        focus.clearFocus()
        query = url
        loading = true; error = null; results = null
        scope.launch {
            runCatching { Resolver.ytList(context, url) }
                .onSuccess { results = it; title = name.ifBlank { I18n.L("Vídeos del canal") } }
                .onFailure { error = Resolver.friendly(it) }
            loading = false
        }
    }
    val navChannel by dev.xito.player.features.YtNav.channel.collectAsState()
    LaunchedEffect(navChannel) { navChannel?.let { (url, name) -> dev.xito.player.features.YtNav.channel.value = null; openChannel(url, name) } }

    fun search() {
        val q = query.trim()
        if (q.isEmpty()) return
        focus.clearFocus()
        // Un enlace: si es una lista o un canal se cargan sus vídeos; si no, se abre directamente.
        if (q.startsWith("http://") || q.startsWith("https://")) {
            if (Resolver.isYoutubeList(q)) {
                loading = true; error = null
                scope.launch {
                    runCatching { Resolver.ytList(context, q) }
                        .onSuccess { results = it; title = I18n.L("Vídeos de la lista") }
                        .onFailure { error = Resolver.friendly(it) }
                    loading = false
                }
            } else onOpenUrl(q)
            return
        }
        loading = true; error = null
        scope.launch {
            val target = if (liveOnly) q + " " + I18n.L("en directo") else q
            runCatching { Resolver.ytSearch(context, target) }
                .onSuccess { list -> results = if (liveOnly) list.filter { it.live }.ifEmpty { list } else list; title = I18n.L("Resultados") }
                .onFailure { error = Resolver.friendly(it) }
            loading = false
        }
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = bottomPad + 16.dp)) {
        item {
            Row(Modifier.statusBarsPadding().padding(start = 4.dp, end = 16.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onExit) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, I18n.L("Atrás")) }
                Icon(Icons.Rounded.SmartDisplay, null, tint = Color(0xFFFF0033), modifier = Modifier.size(30.dp))
                Text("  YouTube", style = MaterialTheme.typography.headlineMedium)
            }
        }
        item {
            OutlinedTextField(
                query, { query = it },
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                placeholder = { Text(I18n.L("Busca vídeos o pega un enlace")) },
                leadingIcon = { Icon(Icons.Rounded.Search, null) },
                trailingIcon = { if (query.isNotEmpty()) IconButton({ query = ""; results = null; error = null }) { Icon(Icons.Rounded.Close, I18n.L("Borrar")) } },
                singleLine = true, shape = RoundedCornerShape(50),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { search() }),
            )
        }
        item {
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(!liveOnly, { liveOnly = false; if (results != null) search() }, { Text(I18n.L("Vídeos")) })
                FilterChip(liveOnly, { liveOnly = true; if (results != null) search() }, { Text(I18n.L("En directo")) })
            }
        }
        if (loading) item {
            Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) { ExpressiveLoader(size = 56.dp) }
        }
        error?.let { e -> item { Text(e, Modifier.padding(24.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyLarge) } }

        val list = results
        if (list != null && !loading) {
            item { Text(title, Modifier.padding(start = 20.dp, top = 14.dp, bottom = 6.dp), style = MaterialTheme.typography.titleMedium) }
            if (list.isEmpty()) item { Text(I18n.L("No hay resultados."), Modifier.padding(24.dp)) }
            items(list.size, key = { "r" + list[it].id + it }) { i ->
                val v = list[i]
                YtRow(v, remember(v.id, resumeVersion) { Prefs.resumeFraction(YouTubeHistory.keyOf(v.id)) },
                    onChannel = if (v.channelId.isNotBlank()) ({ openChannel("https://www.youtube.com/channel/${v.channelId}/videos", v.channel) }) else null) { play(list, i) }
            }
        } else if (!loading && error == null) {
            // Sin búsqueda: seguir viendo e historial.
            val continuing = history.filter { Prefs.resumeFraction(YouTubeHistory.keyOf(it.id)) in 0.01f..0.97f }.take(10)
            if (continuing.isNotEmpty()) {
                item { Text(I18n.L("Seguir viendo"), Modifier.padding(start = 20.dp, top = 18.dp, bottom = 8.dp), style = MaterialTheme.typography.titleMedium) }
                item {
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(continuing, key = { "c" + it.id }) { v ->
                            Column(Modifier.width(220.dp).bouncyClick { play(continuing, continuing.indexOf(v)) }) {
                                YtThumb(v, Prefs.resumeFraction(YouTubeHistory.keyOf(v.id)), Modifier.fillMaxWidth())
                                Text(v.title, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
            if (history.isNotEmpty()) {
                item {
                    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.History, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("  " + I18n.L("Vistos hace poco"), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        IconButton({ YouTubeHistory.clear() }) { Icon(Icons.Rounded.DeleteSweep, I18n.L("Borrar historial")) }
                    }
                }
                items(history.size, key = { "h" + history[it].id }) { i ->
                    val v = history[i]
                    YtRow(v, remember(v.id, resumeVersion) { Prefs.resumeFraction(YouTubeHistory.keyOf(v.id)) }) { play(history, i) }
                }
            } else item {
                Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Rounded.SmartDisplay, null, Modifier.size(64.dp), tint = MaterialTheme.colorScheme.primary)
                    Gap(12.dp)
                    Text(I18n.L("Busca cualquier vídeo o directo de YouTube"), style = MaterialTheme.typography.titleMedium)
                    Gap(6.dp)
                    Text(I18n.L("Sin anuncios. También puedes pegar el enlace de una lista o de un canal para verlo entero, o compartir un vídeo desde la app de YouTube a ZeroPlayer."),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun YtRow(v: Resolver.YtVideo, progress: Float, onChannel: (() -> Unit)? = null, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).bouncyClick(onClick = onClick).padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        YtThumb(v, progress, Modifier.width(150.dp))
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(v.title, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            // Toca el nombre del canal para ver sus vídeos.
            if (v.channel.isNotBlank()) Text(v.channel, style = MaterialTheme.typography.bodySmall, color = if (onChannel != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = if (onChannel != null) Modifier.padding(top = 2.dp).clip(RoundedCornerShape(6.dp)).clickable(onClick = onChannel) else Modifier)
        }
    }
}

@Composable
private fun YtThumb(v: Resolver.YtVideo, progress: Float, modifier: Modifier) {
    Box(modifier.aspectRatio(16f / 9f).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
        AsyncImage(v.thumb, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        if (v.live) Text(I18n.L("EN DIRECTO"), Modifier.align(Alignment.BottomEnd).padding(6.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xFFE53935)).padding(horizontal = 5.dp, vertical = 1.dp),
            color = Color.White, style = MaterialTheme.typography.labelSmall)
        else if (v.durationSec > 0) Text(fmt(v.durationSec), Modifier.align(Alignment.BottomEnd).padding(6.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xCC000000)).padding(horizontal = 5.dp, vertical = 1.dp),
            color = Color.White, style = MaterialTheme.typography.labelSmall)
        if (progress in 0.01f..0.99f) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(progress).height(3.dp).background(Color(0xFFFF0033)))
        if (progress > 0.97f) Icon(Icons.Rounded.PlayArrow, null, Modifier.align(Alignment.Center).size(28.dp), tint = Color.White.copy(alpha = 0.85f))
    }
}

private fun fmt(sec: Long): String {
    val h = sec / 3600; val m = (sec % 3600) / 60; val s = sec % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
