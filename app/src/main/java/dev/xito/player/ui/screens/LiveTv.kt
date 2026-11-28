package dev.xito.player.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import dev.xito.player.data.I18n
import dev.xito.player.data.LiveTv
import dev.xito.player.data.Prefs
import dev.xito.player.playback.Player
import dev.xito.player.ui.components.ExpressiveLoader
import dev.xito.player.ui.components.ExpressiveIconButton
import dev.xito.player.ui.components.ExpressiveRefresh
import dev.xito.player.ui.components.ExpressiveTextButton
import dev.xito.player.ui.components.Gap
import dev.xito.player.ui.components.LocalActions
import dev.xito.player.ui.components.bouncyClick
import kotlinx.coroutines.launch

/** TV y radio en directo: canales de España (también autonómicos y locales) e internacionales, de TDTChannels. */
@Composable
fun LiveTvScreen(bottomPad: Dp, onExit: () -> Unit) {
    val context = LocalContext.current
    val actions = LocalActions.current
    val scope = rememberCoroutineScope()
    val tv by LiveTv.tv.collectAsState()
    val radio by LiveTv.radio.collectAsState()
    val world by LiveTv.world.collectAsState()
    val worldLoading by LiveTv.worldLoading.collectAsState()
    val epgVersion by dev.xito.player.data.Epg.version.collectAsState()
    val loading by LiveTv.loading.collectAsState()
    val failed by LiveTv.failed.collectAsState()
    val favs by LiveTv.favorites.collectAsState()
    // "tv" (España) · "world" (en español de todo el mundo y deportes) · "radio"
    var mode by rememberSaveable { mutableStateOf(Prefs.getString("tvMode")?.takeIf { it in listOf("tv", "world", "radio") } ?: "tv") }
    val radioMode = mode == "radio"
    var group by rememberSaveable { mutableStateOf(Prefs.getString("tvGroup") ?: "") }
    var guide by remember { mutableStateOf<LiveTv.Channel?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var refreshing by remember { mutableStateOf(false) }
    val uri = LocalUriHandler.current

    BackHandler(onBack = onExit)
    LaunchedEffect(Unit) {
        LiveTv.loadFavorites(); LiveTv.load(context)
        // La guía de programación (ahorrando datos se renueva cada 2 días).
        val age = if (dev.xito.player.features.DataSaver.limitBackground()) 48 * 3600_000L else 20 * 3600_000L
        dev.xito.player.data.Epg.load(java.io.File(context.filesDir, "tdt"), age)
    }
    LaunchedEffect(mode) { if (mode == "world") LiveTv.loadWorld(context) }
    // "Ahora: …" cambia solo cuando acaba cada programa.
    var minute by remember { mutableStateOf(0L) }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(60_000); minute++ } }

    val all = when (mode) { "radio" -> radio; "world" -> world; else -> tv }
    val groups = remember(all) { all.map { it.group }.distinct() }
    val busy = if (mode == "world") worldLoading else loading
    val fav = I18n.L("Favoritos")
    // Categoría: la última elegida; si no hay, Favoritos (si tienes) o la primera.
    val current = when {
        group == "★" && all.any { it.id in favs } -> "★"
        group in groups -> group
        all.any { it.id in favs } -> "★"
        else -> groups.firstOrNull().orEmpty()
    }
    val shown = remember(all, current, query, favs) {
        val q = query.trim().lowercase()
        if (q.isNotEmpty()) all.filter { q in it.name.lowercase() || q in it.group.lowercase() }
        else if (current == "★") all.filter { it.id in favs }
        else all.filter { it.group == current }
    }

    fun play(index: Int) {
        val ch = shown.getOrNull(index) ?: return
        // Atresmedia y Mediaset solo emiten en su app: se abre Atresplayer o Mitele (la app si está instalada, si no la web).
        ch.app?.let { url -> runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))) }; return }
        val playable = shown.filter { it.app == null }
        val list = playable.map { LiveTv.entryFor(it) }
        val i = playable.indexOf(ch).coerceAtLeast(0)
        if (radioMode) Player.playQueue(list, i) else actions.playVideo(list, i)
    }

    ExpressiveRefresh(refreshing, { scope.launch {
        refreshing = true
        if (mode == "world") LiveTv.loadWorld(context, force = true) else LiveTv.load(context, force = true)
        dev.xito.player.data.Epg.load(java.io.File(context.filesDir, "tdt"), 0)
        refreshing = false
    } }) {
        LazyVerticalGrid(
            GridCells.Adaptive(150.dp), Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = bottomPad),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "header") {
                Column {
                    Column(Modifier.statusBarsPadding().padding(top = 12.dp, bottom = 10.dp)) {
                        Row {
                            ExpressiveIconButton(Icons.AutoMirrored.Rounded.ArrowBack, onExit, description = I18n.L("Atrás"))
                            Box(Modifier.weight(1f))
                            if (busy) ExpressiveLoader(Modifier.padding(10.dp), size = 32.dp)
                        }
                        Gap(14.dp)
                        Text(when (mode) { "radio" -> I18n.L("Radio en directo"); "world" -> I18n.L("TV del mundo"); else -> I18n.L("TV en directo") }, style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.onBackground, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(if (mode == "world") I18n.L("{0} canales en español y deportes de todo el mundo", all.size) else I18n.L("{0} canales · España e internacionales", all.size), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    // España / Mundo / Radio
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.surfaceContainer).padding(4.dp)) {
                        listOf(Triple("tv", I18n.L("España"), Icons.Rounded.LiveTv), Triple("world", I18n.L("Mundo"), Icons.Rounded.Public), Triple("radio", I18n.L("Radio"), Icons.Rounded.Radio)).forEach { (m, label, icon) ->
                            val sel = mode == m
                            val bg by animateColorAsState(if (sel) MaterialTheme.colorScheme.primary else Color.Transparent, label = "seg")
                            Row(
                                Modifier.weight(1f).clip(RoundedCornerShape(50)).background(bg).bouncyClick { mode = m; Prefs.putString("tvMode", m) }.padding(vertical = 10.dp),
                                horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(icon, null, Modifier.size(18.dp), tint = if (sel) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant)
                                Text("  $label", style = MaterialTheme.typography.labelLarge, color = if (sel) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                            }
                        }
                    }
                    Gap(10.dp)
                    OutlinedTextField(
                        query, { query = it }, Modifier.fillMaxWidth(), singleLine = true, shape = RoundedCornerShape(50),
                        placeholder = { Text(I18n.L("Buscar canal o comunidad")) },
                        leadingIcon = { Icon(Icons.Rounded.Search, null) },
                        trailingIcon = { if (query.isNotEmpty()) IconButton({ query = "" }) { Icon(Icons.Rounded.Close, I18n.L("Borrar")) } },
                    )
                    Gap(8.dp)
                    if (query.isBlank()) {
                        // La categoría elegida siempre a la vista (al volver a la pantalla, la fila se mueve hasta ella).
                        val chipState = androidx.compose.foundation.lazy.rememberLazyListState()
                        val hasFav = all.any { it.id in favs }
                        LaunchedEffect(current, groups.size) {
                            val i = if (current == "★") 0 else groups.indexOf(current) + (if (hasFav) 1 else 0)
                            if (i >= 0) runCatching { chipState.animateScrollToItem((i - 1).coerceAtLeast(0)) }
                        }
                        LazyRow(state = chipState, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (all.any { it.id in favs }) item {
                                FilterChip(current == "★", { group = "★"; Prefs.putString("tvGroup", "★") }, { Text(fav) }, leadingIcon = { Icon(Icons.Rounded.Star, null, Modifier.size(16.dp)) })
                            }
                            items(groups) { g ->
                                FilterChip(current == g, { group = g; Prefs.putString("tvGroup", g) }, { Text(I18n.L(g)) })
                            }
                        }
                    }
                    Gap(6.dp)
                }
            }
            if (all.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "empty") {
                    Column(Modifier.fillMaxWidth().padding(vertical = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        if (busy || (mode != "world" && !failed)) {
                            ExpressiveLoader(size = 64.dp); Gap(14.dp)
                            Text(I18n.L("Cargando canales…"), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onBackground)
                        } else {
                            Text(I18n.L("No se pudo cargar la lista de canales. Comprueba la conexión."), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Gap(12.dp)
                            ExpressiveTextButton(I18n.L("Reintentar"), Icons.Rounded.Refresh, { scope.launch { if (mode == "world") LiveTv.loadWorld(context, force = true) else LiveTv.load(context, force = true) } })
                        }
                    }
                }
            }
            items(shown, key = { it.id }) { ch ->
                val now = remember(ch.epg, epgVersion, minute) { dev.xito.player.data.Epg.now(ch.epg) }
                ChannelCard(ch, ch.id in favs, now, Modifier.animateItem(), { LiveTv.toggleFavorite(ch) }, { if (ch.epg != null) guide = ch }) { play(shown.indexOf(ch)) }
            }
            item(span = { GridItemSpan(maxLineSpan) }, key = "credit") {
                Column(Modifier.padding(top = 18.dp, bottom = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        if (mode == "world") I18n.L("Lista mundial de iptv-org (canales públicos de libre acceso). Algunos no emiten las 24 horas o solo se ven desde su país. ZeroPlayer no aloja ninguna emisión.")
                        else I18n.L("Lista de canales de TDTChannels. Algunos canales solo se ven desde España. ZeroPlayer no aloja ninguna emisión: se reproducen desde las webs oficiales."),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Gap(6.dp)
                    val link = if (mode == "world") "github.com/iptv-org/iptv" else "github.com/LaQuay/TDTChannels"
                    Row(Modifier.clip(RoundedCornerShape(50)).bouncyClick { runCatching { uri.openUri("https://$link") } }.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Public, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                        Text("  $link", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
    }
    guide?.let { ch -> GuideSheet(ch, { guide = null }) { guide = null; play(shown.indexOf(ch).coerceAtLeast(0)) } }
}

/** Programación de hoy de un canal (mantener pulsado en el canal). */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun GuideSheet(ch: LiveTv.Channel, onDismiss: () -> Unit, onWatch: () -> Unit) {
    val shows = remember(ch.epg) { dev.xito.player.data.Epg.upcoming(ch.epg, 16) }
    dev.xito.player.ui.components.XitoBottomSheet(onDismiss) {
        Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(horizontal = 22.dp).padding(bottom = 28.dp)) {
            Text(ch.name, style = MaterialTheme.typography.headlineSmall)
            Text(I18n.L("Programación"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Gap(14.dp)
            if (shows.isEmpty()) Text(I18n.L("No hay guía para este canal ahora mismo."), style = MaterialTheme.typography.bodyMedium)
            shows.forEachIndexed { i, sh ->
                val nowOn = i == 0 && sh.start <= System.currentTimeMillis()
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(if (nowOn) MaterialTheme.colorScheme.primaryContainer else Color.Transparent).padding(horizontal = 12.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(dev.xito.player.data.Epg.hhmm(sh.start), Modifier.width(56.dp), style = MaterialTheme.typography.labelLarge, color = if (nowOn) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.primary)
                    Text(sh.title, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = if (nowOn) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (nowOn) Text(I18n.L("AHORA"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
                }
            }
            Gap(14.dp)
            ExpressiveTextButton(I18n.L("Ver ahora"), Icons.Rounded.LiveTv, onWatch, Modifier.fillMaxWidth())
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun ChannelCard(ch: LiveTv.Channel, favorite: Boolean, now: dev.xito.player.data.Epg.Show?, modifier: Modifier, onFavorite: () -> Unit, onLongClick: () -> Unit, onClick: () -> Unit) {
    Column(
        modifier.clip(RoundedCornerShape(26.dp)).background(MaterialTheme.colorScheme.surfaceContainer)
            .combinedClickable(onLongClick = onLongClick, onClick = onClick).padding(12.dp),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1.6f).clip(RoundedCornerShape(18.dp)).background(Color.White), contentAlignment = Alignment.Center) {
            Icon(if (ch.radio) Icons.Rounded.Radio else Icons.Rounded.LiveTv, null, Modifier.size(32.dp), tint = Color(0xFF9AA39D))
            if (ch.logo != null) {
                AsyncImage(
                    model = ImageRequest.Builder(LocalContext.current).data(ch.logo).crossfade(true).build(),
                    contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(10.dp),
                )
            }
            // Canales que solo emiten en la app de su cadena
            ch.appName?.let { a -> Box(Modifier.align(Alignment.TopEnd).padding(8.dp).clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.tertiary).padding(horizontal = 6.dp, vertical = 1.dp)) {
                Text(a.uppercase(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onTertiary)
            } }
            // Canales que no emiten las 24 horas
            if (ch.part && ch.app == null) Box(Modifier.align(Alignment.TopEnd).padding(8.dp).clip(RoundedCornerShape(50)).background(Color(0xFF5F6368)).padding(horizontal = 6.dp, vertical = 1.dp)) {
                Text(I18n.L("A RATOS"), style = MaterialTheme.typography.labelSmall, color = Color.White)
            }
            // Punto rojo de "en directo"
            Box(Modifier.align(Alignment.TopStart).padding(8.dp).clip(RoundedCornerShape(50)).background(Color(0xFFE53935)).padding(horizontal = 6.dp, vertical = 1.dp)) {
                Text(I18n.L("DIRECTO"), style = MaterialTheme.typography.labelSmall, color = Color.White)
            }
        }
        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(ch.name, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                // Lo que se emite ahora (guía) o, si no hay guía, la categoría.
                if (now != null) Text(now.title, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                else if (ch.appName != null) Text(I18n.L("Se abre en {0}", ch.appName!!), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                else Text(ch.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onFavorite, Modifier.size(36.dp)) {
                Icon(if (favorite) Icons.Rounded.Star else Icons.Rounded.StarBorder, I18n.L("Favorito"), tint = if (favorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
