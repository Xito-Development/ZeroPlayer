package dev.xito.player.desktop

import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.graphics.luminance
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import java.io.File

enum class Section(val icon: ImageVector, val es: String, val en: String) {
    VIDEOS(Icons.Rounded.Movie, "Vídeos", "Videos"),
    MUSIC(Icons.Rounded.LibraryMusic, "Música", "Music"),
    TV(Icons.Rounded.LiveTv, "TV y radio", "TV & radio"),
    YTMUSIC(Icons.Rounded.Album, "YouTube Music", "YouTube Music"),
    INTERNET(Icons.Rounded.SmartDisplay, "Internet y YouTube", "Internet & YouTube"),
    TRANSFER(Icons.Rounded.SwapHoriz, "Enviar archivos", "Send files"),
    SETTINGS(Icons.Rounded.Settings, "Ajustes", "Settings");
    val label get() = t(es, en)
}

@Composable
fun Sidebar(section: Section, onSection: (Section) -> Unit, lights: @Composable () -> Unit, onOpenFile: () -> Unit) {
    Column(Modifier.width(232.dp).fillMaxHeight().background(MaterialTheme.colorScheme.surfaceContainerLow).padding(horizontal = 12.dp)) {
        val mac = Settings.values.collectAsState().value.macButtons
        Box(Modifier.height(if (mac) 52.dp else 34.dp).fillMaxWidth(), contentAlignment = Alignment.CenterStart) { lights() }
        Row(Modifier.padding(start = 8.dp, top = 4.dp, bottom = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            logoBitmap?.let { Image(it, null, Modifier.size(30.dp).clip(RoundedCornerShape(8.dp))) }
            Text("ZeroPlayer", Modifier.padding(start = 10.dp), style = MaterialTheme.typography.titleLarge)
        }
        Text(t("BIBLIOTECA", "LIBRARY"), Modifier.padding(start = 10.dp, bottom = 6.dp), style = Label, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Section.entries.filter { it != Section.SETTINGS }.forEach { NavItem(it.icon, it.label, section == it) { onSection(it) } }
        Spacer(Modifier.height(18.dp))
        Text(t("ABRIR", "OPEN"), Modifier.padding(start = 10.dp, bottom = 6.dp), style = Label, color = MaterialTheme.colorScheme.onSurfaceVariant)
        NavItem(Icons.Rounded.FolderOpen, t("Abrir archivo…", "Open file…"), false, onOpenFile)
        Spacer(Modifier.weight(1f))
        NavItem(Section.SETTINGS.icon, Section.SETTINGS.label, section == Section.SETTINGS) { onSection(Section.SETTINGS) }
        Spacer(Modifier.height(14.dp))
    }
}

@Composable
private fun NavItem(icon: ImageVector, label: String, selected: Boolean, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val hover by source.collectIsHoveredAsState()
    val bg by animateColorAsState(when { selected -> MaterialTheme.colorScheme.primary.copy(alpha = 0.18f); hover -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f); else -> Color.Transparent })
    // Rayita de color a la izquierda que crece al elegir, y el icono da un pequeño salto.
    val bar by androidx.compose.animation.core.animateDpAsState(if (selected) 18.dp else 0.dp, spring(dampingRatio = 0.55f, stiffness = 500f))
    val iconScale by animateFloatAsState(if (selected) 1.12f else if (hover) 1.06f else 1f, spring(dampingRatio = 0.45f, stiffness = 500f))
    val shift by androidx.compose.animation.core.animateDpAsState(if (hover && !selected) 3.dp else 0.dp, spring(dampingRatio = 0.7f))
    Box(Modifier.fillMaxWidth().padding(vertical = 1.dp)) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(9.dp)).background(bg).hoverable(source).pointerHoverIcon(Hand).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, null, Modifier.offset(x = shift).size(19.dp).scale(iconScale), tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
            Text(label, Modifier.padding(start = 12.dp).offset(x = shift), style = MaterialTheme.typography.bodyMedium, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
        }
        if (bar > 0.5.dp) Box(Modifier.align(Alignment.CenterStart).width(3.dp).height(bar).clip(CircleShape).background(MaterialTheme.colorScheme.primary))
    }
}

@Composable
fun SearchField(value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.width(260.dp).height(34.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.Search, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Box(Modifier.padding(start = 8.dp).weight(1f)) {
            if (value.isEmpty()) Text(t("Buscar", "Search"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            BasicTextField(value, onChange, singleLine = true, textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface), cursorBrush = SolidColor(MaterialTheme.colorScheme.primary), modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
fun Header(title: String, subtitle: String?, query: String?, onQuery: ((String) -> Unit)?, actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(start = 32.dp, end = 24.dp, top = 22.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.displaySmall)
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        actions()
        if (query != null && onQuery != null) { Spacer(Modifier.width(12.dp)); SearchField(query, onQuery) }
    }
}

@Composable
fun PillButton(text: String, icon: ImageVector?, onClick: () -> Unit, primary: Boolean = true, enabled: Boolean = true) {
    val source = remember { MutableInteractionSource() }
    val hover by source.collectIsHoveredAsState()
    val scale by animateFloatAsState(if (hover && enabled) 1.04f else 1f, spring(dampingRatio = 0.55f))
    val bg = if (primary) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh
    val fg = if (primary) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
    Row(
        Modifier.scale(scale).graphicsLayer { alpha = if (enabled) 1f else 0.45f }.height(38.dp).clip(CircleShape).background(bg).hoverable(source).pointerHoverIcon(Hand)
            .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        icon?.let { Icon(it, null, Modifier.size(18.dp), tint = fg); Spacer(Modifier.width(8.dp)) }
        Text(text, color = fg, style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
    }
}

// ------------------------------------------------------------------------------------ Vídeos

@Composable
fun VideosScreen(onPlay: (List<Item>, Int) -> Unit) {
    val videos by Library.videos.collectAsState()
    val scanning by Library.scanning.collectAsState()
    val posVersion by Settings.positionsVersion.collectAsState()
    var query by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf(0) } // 0 todos · 1 carpetas
    var sort by remember { mutableStateOf(Settings.videoSort) }
    var folder by remember { mutableStateOf<String?>(null) }
    val shown = remember(videos, query, sort) { sortVideos(if (query.isBlank()) videos else videos.filter { it.title.contains(query, true) || it.folder.contains(query, true) }, sort) }
    // Vídeos a medias, del más reciente al más antiguo.
    val continuing = remember(videos, posVersion) { videos.filter { Settings.position(it.key) > 0 && !Settings.isDone(it.key) }.sortedByDescending { Settings.lastAt(it.key) }.take(12) }
    val folders = remember(videos) { videos.groupBy { java.io.File(it.location).parent.orEmpty() }.toList().sortedBy { naturalKey(it.second.first().folder) } }

    folder?.let { path ->
        val items = videos.filter { java.io.File(it.location).parent == path }
        FolderView(path, items, onPlay) { folder = null }
        return
    }
    Column(Modifier.fillMaxSize()) {
        Header(t("Vídeos", "Videos"), if (scanning) t("Buscando…", "Scanning…") else if (videos.size == 1) t("1 vídeo", "1 video") else t("{0} vídeos", "{0} videos").replace("{0}", videos.size.toString()), query, { query = it }) {
            Segmented(listOf(t("Todos", "All"), t("Carpetas", "Folders")), mode) { mode = it }
            Spacer(Modifier.width(10.dp))
            SortButton(VideoSorts, sort) { sort = it; Settings.videoSort = it }
        }
        if (shown.isEmpty() && scanning && query.isBlank()) LoadingState(t("Buscando tus vídeos…", "Looking for your videos…"))
        else if (shown.isEmpty()) EmptyState(Icons.Rounded.Movie, if (query.isNotBlank()) t("Nada coincide con la búsqueda", "Nothing matches your search") else t("No hay vídeos en tus carpetas", "No videos in your folders"), t("Arrastra un archivo aquí o añade carpetas en Ajustes", "Drop a file here or add folders in Settings"))
        else {
            val gridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
            // Si aparece la fila "Seguir viendo" estando arriba del todo, se muestra (si no, la lista se quedaría anclada debajo).
            val hasContinue = continuing.isNotEmpty() && query.isBlank() && mode == 0
            LaunchedEffect(hasContinue) { if (hasContinue && gridState.firstVisibleItemIndex <= 1) gridState.scrollToItem(0) }
            LaunchedEffect(mode, sort) { gridState.scrollToItem(0) }
            LazyVerticalGrid(GridCells.Adaptive(230.dp), Modifier.fillMaxSize(), gridState, contentPadding = PaddingValues(start = 28.dp, end = 28.dp, bottom = 110.dp), horizontalArrangement = Arrangement.spacedBy(18.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            if (mode == 0) {
                if (continuing.isNotEmpty() && query.isBlank()) {
                    item(span = { GridItemSpan(maxLineSpan) }, key = "cont") {
                        Column {
                            SectionTitle(t("Seguir viendo", "Continue watching"))
                            val contState = androidx.compose.foundation.lazy.rememberLazyListState(); val contScope = rememberCoroutineScope()
                            LazyRow(Modifier.wheelRow(contState, contScope), contState, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                                items(continuing, key = { "c" + it.key }) { v -> Box(Modifier.width(280.dp).staggerIn(continuing.indexOf(v))) { VideoCard(v) { onPlay(listOf(v), 0) } } }
                            }
                            Spacer(Modifier.height(6.dp))
                            SectionTitle(t("Todos los vídeos", "All videos"))
                        }
                    }
                }
                items(shown, key = { it.key }) { v -> val i = shown.indexOf(v); Box(Modifier.staggerIn(i)) { VideoCard(v) { onPlay(shown, i) } } }
            } else {
                itemsIndexed(folders, key = { _, it -> it.first }) { i, (path, list) -> Box(Modifier.staggerIn(i)) { FolderCard(list.first().folder.ifBlank { path }, list) { folder = path } } }
            }
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, Modifier.padding(top = 4.dp, bottom = 12.dp), style = MaterialTheme.typography.titleLarge)
}

/** Botón "Ordenar" con su menú. */
@Composable
fun SortButton(options: List<String>, selected: Int, icon: ImageVector = Icons.AutoMirrored.Rounded.Sort, onSelect: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        PillButton(options.getOrElse(selected) { "" }, icon, { open = true }, primary = false)
        androidx.compose.material3.DropdownMenu(open, { open = false }, Modifier.heightIn(max = 440.dp), shape = RoundedCornerShape(14.dp), containerColor = MaterialTheme.colorScheme.surfaceContainerHigh) {
            options.forEachIndexed { i, o ->
                androidx.compose.material3.DropdownMenuItem(
                    { Text(o, style = MaterialTheme.typography.bodyMedium) }, { onSelect(i); open = false },
                    leadingIcon = { Icon(if (i == selected) Icons.Rounded.Check else Icons.Rounded.Remove, null, Modifier.size(18.dp), tint = if (i == selected) MaterialTheme.colorScheme.primary else Color.Transparent) },
                    modifier = Modifier.pointerHoverIcon(Hand),
                )
            }
        }
    }
}

@Composable
private fun FolderCard(name: String, items: List<Item>, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val hover by source.collectIsHoveredAsState()
    val scale by animateFloatAsState(if (hover) 1.03f else 1f, spring(dampingRatio = 0.6f, stiffness = 400f))
    val first = remember(items) { items.minByOrNull { naturalKey(it.title) } ?: items.first() }
    val done = remember(items) { items.count { Settings.isDone(it.key) } }
    Column(Modifier.hoverable(source).pointerHoverIcon(Hand).clickable(interactionSource = source, indication = null, onClick = onClick)) {
        Box(Modifier.scale(scale).fillMaxWidth().aspectRatio(16f / 9f)) {
            // Efecto de "pila" de vídeos detrás.
            Box(Modifier.fillMaxSize().padding(horizontal = 14.dp).offset(y = (-8).dp).clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest))
            Box(Modifier.fillMaxSize().padding(horizontal = 7.dp).offset(y = (-4).dp).clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh))
            Box(Modifier.fillMaxSize().clip(RoundedCornerShape(16.dp)).background(Brush.linearGradient(listOf(tintFor(first.key).copy(alpha = 0.85f), Color(0xFF101014))))) {
                rememberThumb(first)?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xAA000000)))))
                Row(Modifier.align(Alignment.BottomStart).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Folder, null, Modifier.size(18.dp), tint = Color.White)
                    Text("  " + (if (items.size == 1) t("1 vídeo", "1 video") else t("{0} vídeos", "{0} videos").replace("{0}", items.size.toString())) + if (done > 0) " · " + t("{0} vistos", "{0} watched").replace("{0}", done.toString()) else "", color = Color.White, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
        Text(name, Modifier.padding(top = 10.dp), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Una carpeta (por ejemplo, una serie): orden propio, filtros y "Reproducir todo" en ese orden. */
@Composable
private fun FolderView(path: String, all: List<Item>, onPlay: (List<Item>, Int) -> Unit, onBack: () -> Unit) {
    val posVersion by Settings.positionsVersion.collectAsState()
    var sort by remember(path) { mutableStateOf(Settings.folderSort(path)) }
    var filter by remember(path) { mutableStateOf(0) }
    var query by remember(path) { mutableStateOf("") }
    val items = remember(all, sort, filter, query, posVersion) {
        var l = sortVideos(all, sort)
        if (query.isNotBlank()) l = l.filter { it.title.contains(query, true) }
        when (filter) {
            1 -> l.filter { !Settings.isDone(it.key) && Settings.position(it.key) == 0L }
            2 -> l.filter { Settings.position(it.key) > 0L && !Settings.isDone(it.key) }
            3 -> l.filter { Settings.isDone(it.key) }
            else -> l
        }
    }
    // El siguiente para ver: el primero a medias o sin ver, en el orden de la carpeta.
    val nextUp = remember(all, sort, posVersion) { sortVideos(all, sort).firstOrNull { !Settings.isDone(it.key) } }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 24.dp, top = 22.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundIcon(Icons.AutoMirrored.Rounded.ArrowBack, t("Atrás", "Back"), onBack, size = 42.dp)
            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                Text(all.firstOrNull()?.folder ?: java.io.File(path).name, style = MaterialTheme.typography.displaySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(path, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            SearchField(query, { query = it }, Modifier.width(260.dp))
        }
        @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
        androidx.compose.foundation.layout.FlowRow(Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            nextUp?.let { n -> val name = if (n.title.length > 30) n.title.take(29) + "…" else n.title
                PillButton(if (Settings.position(n.key) > 0) t("Seguir: {0}", "Continue: {0}").replace("{0}", name) else t("Ver: {0}", "Play: {0}").replace("{0}", name), Icons.Rounded.PlayArrow, { val l = sortVideos(all, sort); onPlay(l, l.indexOf(n)) }) }
            PillButton(t("Reproducir todo", "Play all"), Icons.AutoMirrored.Rounded.PlaylistPlay, { if (items.isNotEmpty()) onPlay(items, 0) }, primary = false)
            Segmented(listOf(t("Todos", "All"), t("Sin ver", "Unwatched"), t("A medias", "In progress"), t("Vistos", "Watched")), filter) { filter = it }
            SortButton(VideoSorts, sort) { sort = it; Settings.setFolderSort(path, it) }
        }
        if (items.isEmpty()) EmptyState(Icons.Rounded.Movie, t("No hay vídeos con este filtro", "No videos with this filter"), t("Prueba con otro filtro", "Try another filter"))
        else LazyVerticalGrid(GridCells.Adaptive(230.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 28.dp, end = 28.dp, top = 8.dp, bottom = 110.dp), horizontalArrangement = Arrangement.spacedBy(18.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            items(items, key = { it.key }) { v -> val i = items.indexOf(v); Box(Modifier.staggerIn(i)) { VideoCard(v) { onPlay(items, i) } } }
        }
    }
}

@Composable
private fun VideoCard(v: Item, onClick: () -> Unit) {
    // Clic derecho: marcar como visto o no visto, empezar desde el principio y abrir su carpeta.
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.LocalContextMenuRepresentation provides
        if (dark) androidx.compose.foundation.DarkDefaultContextMenuRepresentation else androidx.compose.foundation.LightDefaultContextMenuRepresentation) {
        androidx.compose.foundation.ContextMenuArea(items = {
            val done = Settings.isDone(v.key)
            buildList {
                add(androidx.compose.foundation.ContextMenuItem(if (done) t("Marcar como no visto", "Mark as unwatched") else t("Marcar como visto", "Mark as watched")) { Settings.markDone(v.key, !done) })
                if (Settings.position(v.key) > 0 || done) add(androidx.compose.foundation.ContextMenuItem(t("Ver desde el principio", "Play from the start")) {
                    Settings.markDone(v.key, false); Settings.savePosition(v.key, 0); onClick()
                })
                if (!v.remote) add(androidx.compose.foundation.ContextMenuItem(t("Mostrar en la carpeta", "Show in folder")) { WinShell.reveal(java.io.File(v.location)) })
            }
        }) { VideoCardBody(v, onClick) }
    }
}

@Composable
private fun VideoCardBody(v: Item, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val hover by source.collectIsHoveredAsState()
    val scale by animateFloatAsState(if (hover) 1.035f else 1f, spring(dampingRatio = 0.6f, stiffness = 400f))
    val posVersion by Settings.positionsVersion.collectAsState()
    val resume = remember(v.key, posVersion) { if (Settings.isDone(v.key)) 0f else Settings.watched(v.key) }
    val done = remember(v.key, posVersion) { Settings.isDone(v.key) }
    val duration by produceState(0L, v.key) { value = Thumbs.tagsOf(v)?.duration ?: 0L }
    val tint = tintFor(v.key)
    Column(Modifier.hoverable(source).pointerHoverIcon(Hand).clickable(interactionSource = source, indication = null, onClick = onClick)) {
        Box(
            Modifier.scale(scale).fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(16.dp))
                .background(Brush.linearGradient(listOf(tint.copy(alpha = 0.85f), Color(0xFF101014)))),
            contentAlignment = Alignment.Center,
        ) {
            val thumb = rememberThumb(v)
            val thumbAlpha by animateFloatAsState(if (thumb != null) 1f else 0f, tween(400))
            if (thumb != null) Image(thumb, null, Modifier.fillMaxSize().graphicsLayer { alpha = thumbAlpha }, contentScale = ContentScale.Crop)
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color(if (hover) 0x55000000 else 0x22000000)))))
            val iconScale by animateFloatAsState(if (hover) 1.15f else 1f)
            val iconAlpha by animateFloatAsState(if (hover || thumb == null) 1f else 0f, tween(220))
            Box(Modifier.graphicsLayer { alpha = iconAlpha }.scale(iconScale).size(48.dp).clip(CircleShape).background(Color.White.copy(alpha = if (hover) 0.95f else 0.25f)), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.PlayArrow, null, Modifier.size(28.dp), tint = if (hover) tint else Color.White)
            }
            Text(v.location.substringAfterLast('.').uppercase(), Modifier.align(Alignment.TopEnd).padding(10.dp).clip(RoundedCornerShape(6.dp)).background(Color(0x66000000)).padding(horizontal = 6.dp, vertical = 2.dp), color = Color.White, style = Label)
            if (duration > 0) Text(formatTime(duration), Modifier.align(Alignment.BottomEnd).padding(10.dp).clip(RoundedCornerShape(6.dp)).background(Color(0x99000000)).padding(horizontal = 6.dp, vertical = 2.dp), color = Color.White, style = Label)
            if (done) Box(Modifier.align(Alignment.TopStart).padding(10.dp).size(24.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Check, t("Visto", "Watched"), Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onPrimary)
            }
            if (resume > 0) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp).background(Color(0x55FFFFFF))) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(resume).background(MaterialTheme.colorScheme.primary))
            }
        }
        Text(v.title, Modifier.padding(top = 10.dp), style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text("${v.folder} · ${formatSize(v.sizeBytes)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
}

@Composable
fun LoadingState(title: String) {
    Column(Modifier.fillMaxSize().padding(bottom = 80.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        SpinningCookie(64.dp)
        Text(title, Modifier.padding(top = 18.dp), style = MaterialTheme.typography.titleLarge)
        Text(t("La primera vez puede tardar un poco", "The first time can take a moment"), Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun EmptyState(icon: ImageVector, title: String, text: String) {
    Column(Modifier.fillMaxSize().padding(bottom = 80.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Box(Modifier.size(84.dp).clip(RoundedCornerShape(26.dp)).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.primary)
        }
        Text(title, Modifier.padding(top = 18.dp), style = MaterialTheme.typography.titleLarge)
        Text(text, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// ------------------------------------------------------------------------------------ Música

@Composable
fun MusicScreen(onPlay: (List<Item>, Int) -> Unit) {
    val music by Library.music.collectAsState()
    val scanning by Library.scanning.collectAsState()
    val state by Engine.state.collectAsState()
    var query by remember { mutableStateOf("") }
    val shown = remember(music, query) { if (query.isBlank()) music else music.filter { it.title.contains(query, true) || (it.artist ?: "").contains(query, true) } }
    Column(Modifier.fillMaxSize()) {
        Header(t("Música", "Music"), if (scanning && music.isEmpty()) t("Buscando…", "Scanning…") else t("{0} canciones", "{0} songs").replace("{0}", music.size.toString()), query, { query = it }) {
            if (shown.isNotEmpty()) {
                PillButton(t("Reproducir", "Play"), Icons.Rounded.PlayArrow, { onPlay(shown, 0) })
                Spacer(Modifier.width(8.dp))
                PillButton(t("Aleatorio", "Shuffle"), Icons.Rounded.Shuffle, { if (!Engine.state.value.shuffle) Engine.toggleShuffle(); onPlay(shown, (shown.indices).random()) }, primary = false)
            }
        }
        if (shown.isEmpty() && scanning && query.isBlank()) LoadingState(t("Buscando tu música…", "Looking for your music…"))
        else if (shown.isEmpty()) EmptyState(Icons.Rounded.LibraryMusic, if (query.isNotBlank()) t("Nada coincide con la búsqueda", "Nothing matches your search") else t("No hay música todavía", "No music yet"), t("Añade la carpeta donde guardas tu música en Ajustes", "Add your music folder in Settings"))
        else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 110.dp)) {
            itemsIndexed(shown, key = { _, it -> it.key }) { i, song -> Box(Modifier.staggerIn(i)) { SongRow(song, i + 1, state.current?.key == song.key, state.playing) { onPlay(shown, i) } } }
        }
    }
}

@Composable
private fun SongRow(song: Item, n: Int, current: Boolean, playing: Boolean, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val hover by source.collectIsHoveredAsState()
    val bg by animateColorAsState(if (current) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f) else if (hover) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.05f) else Color.Transparent)
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(bg).hoverable(source).pointerHoverIcon(Hand).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(30.dp), contentAlignment = Alignment.Center) {
            if (current) PlayingBars(playing) else Text("$n", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        ItemArt(song, Modifier.padding(start = 6.dp).size(42.dp), 9.dp, 18.dp)
        val tags by produceState<Thumbs.Tags?>(null, song.key) { value = Thumbs.tagsOf(song) }
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(tags?.title ?: song.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, color = if (current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(tags?.artist ?: song.artist ?: song.folder, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
        Text(tags?.duration?.takeIf { it > 0 }?.let(::formatTime) ?: song.location.substringAfterLast('.').uppercase(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun PlayingBars(playing: Boolean, color: Color = MaterialTheme.colorScheme.primary) {
    val tr = androidx.compose.animation.core.rememberInfiniteTransition()
    Row(Modifier.height(16.dp), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.Bottom) {
        listOf(520, 380, 640).forEach { d ->
            val h by tr.animateFloat(0.25f, 1f, androidx.compose.animation.core.infiniteRepeatable(tween(d), androidx.compose.animation.core.RepeatMode.Reverse))
            Box(Modifier.width(3.dp).fillMaxHeight(if (playing) h else 0.3f).clip(RoundedCornerShape(2.dp)).background(color))
        }
    }
}

// ------------------------------------------------------------------------------------ Internet

@Composable
fun InternetScreen(onPlayUrl: (String) -> Unit, onPlay: (List<Item>, Int) -> Unit = { _, _ -> }) {
    var url by remember { mutableStateOf("") }
    val downloads by Resolver.downloads.collectAsState()
    val scope = rememberCoroutineScope()
    val valid = url.trim().contains("://")
    // YouTube: búsqueda, listas e historial.
    var ytQuery by remember { mutableStateOf("") }
    var liveOnly by remember { mutableStateOf(false) }
    var results by remember { mutableStateOf<List<Resolver.YtVideo>?>(null) }
    var resultsTitle by remember { mutableStateOf("") }
    var ytLoading by remember { mutableStateOf(false) }
    var ytError by remember { mutableStateOf<String?>(null) }
    val history by YouTubeHistory.items.collectAsState()
    val posVersion by Settings.positionsVersion.collectAsState()
    fun playYt(list: List<Resolver.YtVideo>, i: Int) = onPlay(list.map { it.item() }, i)
    fun search() {
        val q = ytQuery.trim(); if (q.isEmpty()) return
        ytLoading = true; ytError = null
        scope.launch {
            runCatching { Resolver.ytSearch(if (liveOnly) q + " " + t("en directo", "live") else q) }
                .onSuccess { list -> results = if (liveOnly) list.filter { it.live }.ifEmpty { list } else list; resultsTitle = t("Resultados", "Results") }
                .onFailure { ytError = it.message }
            ytLoading = false
        }
    }
    fun openLink(u: String) {
        if (Resolver.isYoutubeList(u)) {
            ytLoading = true; ytError = null
            scope.launch {
                runCatching { Resolver.ytList(u) }.onSuccess { results = it; resultsTitle = t("Vídeos de la lista", "Videos in the list") }.onFailure { ytError = it.message }
                ytLoading = false
            }
        } else onPlayUrl(u)
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 110.dp)) {
      item { Header(t("Internet y YouTube", "Internet & YouTube"), t("Busca en YouTube sin anuncios, o abre enlaces de más de mil webs", "Search YouTube without ads, or open links from over a thousand sites"), null, null) }
      item {
        Column(Modifier.padding(horizontal = 32.dp).widthIn(max = 980.dp)) {
            // Buscador de YouTube
            Row(Modifier.fillMaxWidth().height(54.dp).clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainer).border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp)).padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.SmartDisplay, null, tint = Color(0xFFFF0033))
                Box(Modifier.weight(1f).padding(start = 12.dp)) {
                    if (ytQuery.isEmpty()) Text(t("Buscar en YouTube…", "Search YouTube…"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    BasicTextField(ytQuery, { ytQuery = it }, singleLine = true, textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface), cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        modifier = Modifier.fillMaxWidth().onPreviewKeyEvent { e -> if (e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown && e.key == androidx.compose.ui.input.key.Key.Enter) { search(); true } else false })
                }
                Segmented(listOf(t("Vídeos", "Videos"), t("En directo", "Live")), if (liveOnly) 1 else 0) { liveOnly = it == 1; if (results != null && ytQuery.isNotBlank()) search() }
                Spacer(Modifier.width(8.dp))
                PillButton(t("Buscar", "Search"), Icons.Rounded.Search, { search() }, enabled = ytQuery.isNotBlank())
            }
            Spacer(Modifier.height(18.dp))
            Row(Modifier.fillMaxWidth().height(54.dp).clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainer).border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp)).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Link, null, tint = MaterialTheme.colorScheme.primary)
                Box(Modifier.weight(1f).padding(start = 12.dp)) {
                    if (url.isEmpty()) Text(t("Pega aquí un enlace…", "Paste a link here…"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    BasicTextField(url, { url = it }, singleLine = true, textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface), cursorBrush = SolidColor(MaterialTheme.colorScheme.primary), modifier = Modifier.fillMaxWidth())
                }
                RoundIcon(Icons.Rounded.ContentPaste, t("Pegar", "Paste"), {
                    runCatching { url = java.awt.Toolkit.getDefaultToolkit().systemClipboard.getData(java.awt.datatransfer.DataFlavor.stringFlavor) as String }
                }, size = 34.dp)
            }
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PillButton(t("Reproducir", "Play"), Icons.Rounded.PlayArrow, { openLink(url.trim()) }, enabled = valid)
                PillButton(t("Descargar vídeo", "Download video"), Icons.Rounded.Download, { val u = url.trim(); scope.launch { Resolver.download(u, false) } }, primary = false, enabled = valid)
                PillButton(t("Descargar audio", "Download audio"), Icons.Rounded.MusicNote, { val u = url.trim(); scope.launch { Resolver.download(u, true) } }, primary = false, enabled = valid)
            }
            Text(t("Los vídeos se guardan en Vídeos\\ZeroPlayer y el audio en Música\\ZeroPlayer.", "Videos are saved to Videos\\ZeroPlayer and audio to Music\\ZeroPlayer."), Modifier.padding(top = 12.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (downloads.isNotEmpty()) {
                Text(t("DESCARGAS", "DOWNLOADS"), Modifier.padding(top = 28.dp, bottom = 8.dp), style = Label, color = MaterialTheme.colorScheme.onSurfaceVariant)
                downloads.reversed().forEach { d ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (d.done) Icons.Rounded.CheckCircle else if (d.failed) Icons.Rounded.ErrorOutline else Icons.Rounded.Download, null, tint = if (d.failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            Text(d.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                            if (!d.done && !d.failed) LinearProgressIndicator(progress = { d.progress }, Modifier.padding(top = 6.dp).fillMaxWidth().clip(CircleShape))
                            else Text(if (d.done) t("Guardado", "Saved") else t("No se pudo descargar", "Couldn't download"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
      }
      if (ytLoading) item { Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) { SpinningCookie(48.dp) } }
      ytError?.let { e -> item { Text(e, Modifier.padding(horizontal = 32.dp, vertical = 16.dp), color = MaterialTheme.colorScheme.error) } }
      val list = results
      if (!ytLoading && list != null) {
          item {
              Row(Modifier.padding(start = 32.dp, end = 32.dp, top = 22.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                  Text(resultsTitle, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                  if (list.isNotEmpty()) PillButton(t("Reproducir todo", "Play all"), Icons.Rounded.PlayArrow, { playYt(list, 0) }, primary = false)
                  Spacer(Modifier.width(8.dp))
                  RoundIcon(Icons.Rounded.Close, t("Cerrar resultados", "Close results"), { results = null }, size = 36.dp)
              }
          }
          if (list.isEmpty()) item { Text(t("No hay resultados.", "No results."), Modifier.padding(horizontal = 32.dp)) }
          items(list.chunked(4).size) { r -> YtGridRow(list, r, posVersion) { playYt(list, it) } }
      } else if (!ytLoading && history.isNotEmpty()) {
          val continuing = history.filter { v -> val p = Settings.position(YouTubeHistory.keyOf(v.id)); p > 0 && !Settings.isDone(YouTubeHistory.keyOf(v.id)) }.take(8)
          if (continuing.isNotEmpty()) {
              item { Text(t("Seguir viendo", "Continue watching"), Modifier.padding(start = 32.dp, top = 24.dp, bottom = 8.dp), style = MaterialTheme.typography.titleLarge) }
              items(continuing.chunked(4).size) { r -> YtGridRow(continuing, r, posVersion) { playYt(continuing, it) } }
          }
          item {
              Row(Modifier.padding(start = 32.dp, end = 32.dp, top = 24.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                  Text(t("Vistos hace poco en YouTube", "Recently watched on YouTube"), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                  PillButton(t("Borrar historial", "Clear history"), Icons.Rounded.DeleteSweep, { YouTubeHistory.clear() }, primary = false)
              }
          }
          items(history.chunked(4).size) { r -> YtGridRow(history, r, posVersion) { playYt(history, it) } }
      }
    }
}

/** Una fila de 4 vídeos de YouTube (miniatura, duración o EN DIRECTO, progreso, título y canal). */
@Composable
private fun YtGridRow(list: List<Resolver.YtVideo>, row: Int, posVersion: Int, onClick: (Int) -> Unit) {
    Row(Modifier.padding(horizontal = 28.dp, vertical = 8.dp).widthIn(max = 1200.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
        for (c in 0 until 4) {
            val i = row * 4 + c
            val v = list.getOrNull(i)
            if (v == null) { Spacer(Modifier.weight(1f)); continue }
            val source = remember { MutableInteractionSource() }
            val hover by source.collectIsHoveredAsState()
            val scale by animateFloatAsState(if (hover) 1.03f else 1f, spring(dampingRatio = 0.6f, stiffness = 400f))
            val img = rememberArt(v.thumb)
            val key = YouTubeHistory.keyOf(v.id)
            val frac = remember(v.id, posVersion) { Settings.watched(key) }
            Column(Modifier.weight(1f).staggerIn(i).hoverable(source).pointerHoverIcon(Hand).clickable(interactionSource = source, indication = null) { onClick(i) }) {
                Box(Modifier.scale(scale).fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
                    if (img != null) Image(img, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    if (v.live) Text(t("EN DIRECTO", "LIVE"), Modifier.align(Alignment.BottomEnd).padding(8.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xFFE53935)).padding(horizontal = 6.dp, vertical = 2.dp), color = Color.White, style = Label)
                    else if (v.durationSec > 0) Text(formatTime(v.durationSec * 1000), Modifier.align(Alignment.BottomEnd).padding(8.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xCC000000)).padding(horizontal = 6.dp, vertical = 2.dp), color = Color.White, style = Label)
                    if (frac in 0.01f..0.99f) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(frac).height(3.dp).background(Color(0xFFFF0033)))
                }
                Text(v.title, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (v.channel.isNotBlank()) Text(v.channel, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
        }
    }
}

// ------------------------------------------------------------------------------------ Ajustes

@Composable
fun SettingsScreen() {
    val s by Settings.values.collectAsState()
    val up by Updater.status.collectAsState()
    val scope = rememberCoroutineScope()
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 32.dp, end = 32.dp, bottom = 110.dp)) {
        item { Text(t("Ajustes", "Settings"), Modifier.padding(top = 22.dp, bottom = 14.dp), style = MaterialTheme.typography.displaySmall) }
        item {
            SettingsGroup(t("Apariencia", "Appearance"), Icons.Rounded.Palette) {
                SettingRow(t("Tema", "Theme")) { Segmented(listOf(t("Sistema", "System"), t("Claro", "Light"), t("Oscuro", "Dark"), "OLED"), s.theme) { v -> Settings.update { it.copy(theme = v) } } }
                SwitchRow(t("Colores de la carátula", "Album art colors"), t("El color de la app cambia con la carátula de lo que suena", "The app color changes with the cover of what's playing"), s.artColors) { v -> Settings.update { it.copy(artColors = v) } }
                SettingRow(t("Color de acento", "Accent color")) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Accents.forEachIndexed { i, c ->
                            val sel = s.accent == i
                            Box(Modifier.size(24.dp).clip(CircleShape).background(Color(c)).border(if (sel) 3.dp else 0.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f), CircleShape).pointerHoverIcon(Hand).clickable { Settings.update { it.copy(accent = i) } })
                        }
                    }
                }
                SettingRow(t("Estilo de la barra", "Progress bar style")) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SeekStyles.forEach { (i, n) ->
                            val sel = s.seekStyle == i
                            Column(
                                Modifier.width(92.dp).clip(RoundedCornerShape(12.dp))
                                    .background(if (sel) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f) else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.05f))
                                    .border(if (sel) 2.dp else 0.dp, if (sel) MaterialTheme.colorScheme.primary else Color.Transparent, RoundedCornerShape(12.dp))
                                    .pointerHoverIcon(Hand).clickable { Settings.update { it.copy(seekStyle = i, wavy = i != 0) } }.padding(10.dp),
                            ) {
                                SeekStylePreview(i)
                                Text(t(n.first, n.second), style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 4.dp))
                            }
                        }
                    }
                }
                SettingRow(t("Al abrir la app", "When the app opens")) {
                    val opts = listOf(-1 to t("Donde lo dejaste", "Where you left off")) + Section.entries.filter { it != Section.SETTINGS }.map { it.ordinal to t(it.es, it.en) }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        opts.forEach { (v, n) ->
                            val sel = s.startSection == v
                            Text(n, Modifier.clip(RoundedCornerShape(50)).background(if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.07f))
                                .pointerHoverIcon(Hand).clickable { Settings.update { it.copy(startSection = v) } }.padding(horizontal = 12.dp, vertical = 7.dp),
                                color = if (sel) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
                SwitchRow("Liquid Glass", t("La barra de música y los avisos flotantes son de cristal: dejan ver, desenfocado, lo que hay detrás", "The music bar and floating cards are glass: they show what's behind, blurred"), s.liquidGlass) { v -> Settings.update { it.copy(liquidGlass = v) } }
                SwitchRow(t("Mini ventana al minimizar", "Mini window when minimising"), t("Si minimizas con algo sonando, sigue en una ventanita siempre encima", "If you minimise while something plays, it continues in a small always-on-top window"), s.autoPip) { v -> Settings.update { it.copy(autoPip = v) } }
                SettingRow(t("Botones de la ventana", "Window buttons")) { Segmented(listOf("Windows", "macOS"), if (s.macButtons) 1 else 0) { v -> Settings.update { it.copy(macButtons = v == 1) } } }
            }
        }
        item {
            SettingsGroup(t("Reproducción", "Playback"), Icons.Rounded.PlayCircle) {
                SwitchRow(t("Decodificación por hardware", "Hardware decoding"), t("Usa la tarjeta gráfica. Se aplica al reiniciar la app", "Uses the graphics card. Applies after restarting"), s.hwDecoding) { v -> Settings.update { it.copy(hwDecoding = v) } }
                SwitchRow(t("Seguir sonando al cerrar", "Keep playing when closed"), t("Si cierras la ventana con algo sonando, ZeroPlayer se queda en la bandeja (junto al reloj) con sus controles", "If you close the window while something plays, ZeroPlayer stays in the tray (next to the clock) with its controls"), s.closeToTray) { v -> Settings.update { it.copy(closeToTray = v) } }
                // Estado en Discord (antes escondido en las funciones ocultas).
                SwitchRow(t("Estado en Discord", "Discord status"), t("Enseña en tu perfil «Escuchando…» con la canción, la carátula y el tiempo (con la app de Discord abierta)", "Shows \"Listening to…\" on your profile with the song, cover and time (with the Discord app open)"), s.rpc) { v -> Settings.update { it.copy(rpc = v) }; if (v) DiscordRpc.start() }
                if (s.rpc) {
                    SwitchRow(t("Botón «Escuchar en YouTube Music»", "\"Listen on YouTube Music\" button"), t("Los demás pueden abrir lo que suena (solo con YouTube y YouTube Music)", "Others can open what's playing (YouTube and YouTube Music only)"), s.rpcButton) { v -> Settings.update { it.copy(rpcButton = v) } }
                    if (DiscordRpc.status.isNotBlank()) Text(DiscordRpc.status, Modifier.padding(start = 4.dp, bottom = 6.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
                SwitchRow(t("Avisar al cambiar de canción", "Notify on song change"), t("Un aviso de Windows con la canción nueva cuando la ventana está en segundo plano", "A Windows notification with the new song when the window is in the background"), s.trackToasts) { v -> Settings.update { it.copy(trackToasts = v) } }
                SwitchRow(t("Reanudar vídeos", "Resume videos"), t("Continúa cada vídeo donde lo dejaste", "Continue each video where you left off"), s.resume) { v -> Settings.update { it.copy(resume = v) } }
                SwitchRow(t("SponsorBlock en YouTube", "SponsorBlock on YouTube"), t("Salta solos los tramos que marca la comunidad", "Skips the parts the community marks, automatically"), s.sponsorBlock) { v -> Settings.update { it.copy(sponsorBlock = v) } }
                if (s.sponsorBlock) {
                    FlowRow(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SponsorBlock.CATEGORIES.forEachIndexed { i, c ->
                            val on = s.sbCategories and (1 shl i) != 0
                            FilterChip(selected = on, onClick = { Settings.update { it.copy(sbCategories = it.sbCategories xor (1 shl i)) } },
                                label = { Text(t(c.second, c.third)) }, modifier = Modifier.pointerHoverIcon(Hand))
                        }
                    }
                    Text(t("Usa datos de SponsorBlock: sponsor.ajay.app", "Uses SponsorBlock data: sponsor.ajay.app"),
                        Modifier.padding(top = 2.dp, bottom = 4.dp).pointerHoverIcon(Hand).clickable { runCatching { java.awt.Desktop.getDesktop().browse(java.net.URI(SponsorBlock.SITE)) } },
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
                SettingRow(t("Calidad en internet", "Online quality")) { Segmented(listOf(t("Máxima", "Highest"), "1080p", "720p"), s.netQuality) { v -> Settings.update { it.copy(netQuality = v) } } }
                SwitchRow(t("Ahorro de datos", "Data saver"), t("Para conexiones con tarifa limitada: menos calidad en internet y en la TV en directo, y listas de canales cada 3 días", "For metered connections: lower quality online and on live TV, and channel lists every 3 days"), s.dataSaver) { v -> Settings.update { it.copy(dataSaver = v) } }
                if (s.dataSaver) SettingRow(t("Calidad máxima ahorrando", "Max quality while saving")) { Segmented(listOf("360p", "480p", "720p"), s.saverQuality) { v -> Settings.update { it.copy(saverQuality = v) } } }
                val presets by produceState(Engine.equalizerPresets()) { if (value.isEmpty() && Engine.awaitReady()) value = Engine.equalizerPresets() }
                if (presets.isNotEmpty()) SettingRow(t("Ecualizador", "Equalizer")) { SortButton(listOf(t("Apagado", "Off")) + presets, s.eq + 1, Icons.Rounded.GraphicEq) { Engine.setEqualizer(it - 1) } }
                Text(t("Atajos: pulsa F1 mientras ves un vídeo (espacio, flechas, N/P, [ ], 0-9, S para capturas, I para la mini ventana…)", "Shortcuts: press F1 while watching (space, arrows, N/P, [ ], 0-9, S for screenshots, I for the mini window…)"),
                    Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item {
            SettingsGroup(t("Tus dispositivos y Jam", "Your devices and Jam"), Icons.Rounded.Devices) {
                Column(Modifier.padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    DevicesContent()
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(t("Jam: escuchad juntos y añadid canciones", "Jam: listen together and add songs"), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        PillButton("Jam", Icons.Rounded.Groups, { Jam.open.value = true }, primary = false)
                    }
                }
            }
        }
        item {
            SettingsGroup(t("Motor de enlaces (yt-dlp)", "Link engine (yt-dlp)"), Icons.Rounded.Public) {
                val ver by Resolver.version.collectAsState()
                val msg by Resolver.updateMessage.collectAsState()
                var busy by remember { mutableStateOf(false) }
                LaunchedEffect(Unit) { if (ver == null) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Resolver.readVersion() } }
                Text(t("Abre YouTube y más de mil webs. Se actualiza solo cada día. Versión: {0}", "Opens YouTube and over a thousand sites. Updates itself daily. Version: {0}").replace("{0}", ver ?: "—"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                msg?.let { Text(it, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
                Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PillButton(if (busy) t("Actualizando…", "Updating…") else t("Actualizar ahora", "Update now"), Icons.Rounded.Refresh, { if (!busy) scope.launch { busy = true; Resolver.selfUpdate(force = true); busy = false } }, primary = false, enabled = !busy)
                    PillButton(t("Versión diaria (si YouTube falla)", "Nightly (if YouTube fails)"), Icons.Rounded.Science, { if (!busy) scope.launch { busy = true; Resolver.selfUpdate(force = true, nightly = true); busy = false } }, primary = false, enabled = !busy)
                }
            }
        }
        item {
            SettingsGroup(t("Biblioteca", "Library"), Icons.Rounded.Folder) {
                val folders = Library.folders()
                folders.forEach { f ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.FolderOpen, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                        Text(f.absolutePath, Modifier.weight(1f).padding(horizontal = 12.dp), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (s.folders.isNotEmpty()) RoundIcon(Icons.Rounded.Close, t("Quitar", "Remove"), { Settings.update { it.copy(folders = it.folders - f.absolutePath) }; scope.launch { Library.scan() } }, size = 30.dp)
                    }
                }
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PillButton(t("Añadir carpeta", "Add folder"), Icons.Rounded.CreateNewFolder, {
                        pickFolder()?.let { dir -> Settings.update { st -> st.copy(folders = (st.folders.ifEmpty { Library.defaultFolders().map { it.absolutePath } } + dir.absolutePath).distinct()) }; scope.launch { Library.scan() } }
                    }, primary = false)
                    PillButton(t("Volver a buscar", "Rescan"), Icons.Rounded.Refresh, { scope.launch { Library.scan() } }, primary = false)
                }
            }
        }
        if (WinShell.isWindows) item {
            SettingsGroup("Windows", Icons.Rounded.DesktopWindows) {
                SwitchRow(t("Abrir vídeos y música con ZeroPlayer", "Open videos and music with ZeroPlayer"), t("Aparece en “Abrir con” al hacer doble clic en un archivo", "It shows up in “Open with” when you double-click a file"), s.assoc) { v ->
                    Settings.update { it.copy(assoc = v) }; scope.launch(kotlinx.coroutines.Dispatchers.IO) { WinShell.setAssociations(v) }
                }
                SwitchRow(t("Teclas multimedia", "Media keys"), t("Reproducir/pausa, siguiente y anterior del teclado funcionan aunque la app esté detrás", "Your keyboard's play/pause, next and previous keys work even when the app is in the background"), s.mediaKeys) { v -> Settings.update { it.copy(mediaKeys = v) } }
                var shortcut by remember { mutableStateOf(WinShell.desktopShortcut()?.exists() == true) }
                SwitchRow(t("Acceso directo en el escritorio", "Desktop shortcut"), t("Para abrir ZeroPlayer desde el escritorio", "To open ZeroPlayer from the desktop"), shortcut) { v ->
                    shortcut = v; scope.launch(kotlinx.coroutines.Dispatchers.IO) { WinShell.setShortcut(v) }
                }
                Row(Modifier.padding(top = 6.dp)) { PillButton(t("Ver la bienvenida otra vez", "Show welcome again"), Icons.Rounded.Replay, { Settings.update { it.copy(onboarded = false) } }, primary = false) }
                Text(t("Se verá la próxima vez que abras la app.", "It will show the next time you open the app."), Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item {
            SettingsGroup(t("Actualizaciones", "Updates"), Icons.Rounded.SystemUpdate) {
                SwitchRow(t("Actualizar automáticamente", "Update automatically"), t("Busca versiones nuevas al abrir la app", "Checks for new versions on launch"), s.autoUpdate) { v -> Settings.update { it.copy(autoUpdate = v) } }
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        // Tocar 7 veces la versión desbloquea las funciones ocultas.
                        var taps by remember { mutableStateOf(0) }
                        Text("ZeroPlayer ${AppInfo.version}", Modifier.clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null) {
                            taps++
                            if (taps >= 7 && !s.hidden) { Settings.update { it.copy(hidden = true) }; Engine.notices.tryEmit(t("Funciones ocultas desbloqueadas", "Hidden features unlocked")) }
                        }, style = MaterialTheme.typography.titleSmall)
                        Text(
                            when (val u = up) {
                                is Updater.Status.UpToDate -> t("Tienes la última versión", "You're up to date")
                                is Updater.Status.Available -> t("Hay una versión nueva: {0}", "New version available: {0}").replace("{0}", u.version)
                                is Updater.Status.Failed -> u.message
                                else -> t("Las versiones nuevas llegan desde GitHub", "New versions come from GitHub")
                            }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    PillButton(t("Buscar ahora", "Check now"), Icons.Rounded.Refresh, { scope.launch { Updater.check(manual = true) } }, primary = false)
                }
            }
        }
        if (s.hidden) item { HiddenSettings(s) }
        item {
            SettingsGroup(t("Acerca de", "About"), Icons.Rounded.Info) {
                Text(t("Motor de reproducción: libVLC de VideoLAN (LGPL 2.1), a través de vlcj (GPL 3). Enlaces de internet con yt-dlp (Unlicense). ZeroPlayer no es un producto oficial de VideoLAN.", "Playback engine: VideoLAN's libVLC (LGPL 2.1) via vlcj (GPL 3). Internet links via yt-dlp (Unlicense). ZeroPlayer is not an official VideoLAN product."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(t("Estética inspirada en ", "Design inspired by "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("PixelPlayer", Modifier.pointerHoverIcon(Hand).clickable { runCatching { java.awt.Desktop.getDesktop().browse(java.net.URI("https://github.com/PixelPlayerHQ/PixelPlayer")) } },
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                }
                // Marca: firework Innovations (antes Xito Development).
                val darkBg = MaterialTheme.colorScheme.surface.red + MaterialTheme.colorScheme.surface.green + MaterialTheme.colorScheme.surface.blue < 1.5f
                androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(if (darkBg) "firework_logo_dark.png" else "firework_logo_light.png"), "firework Innovations",
                    Modifier.padding(top = 12.dp).height(40.dp))
                if (!Engine.available && Engine.initError != null) Text("VLC: " + Engine.initError, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
private fun SettingsGroup(title: String, icon: ImageVector, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.padding(bottom = 18.dp).widthIn(max = 820.dp)) {
        Row(Modifier.padding(start = 4.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(26.dp).clip(RoundedCornerShape(7.dp)).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onPrimary) }
            Text(title, Modifier.padding(start = 10.dp), style = MaterialTheme.typography.titleMedium)
        }
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainerLow).border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp)).padding(horizontal = 18.dp, vertical = 12.dp), content = content)
    }
}

@Composable
private fun SettingRow(title: String, control: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        control()
    }
}

@Composable
private fun SwitchRow(title: String, text: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked, onChange, Modifier.pointerHoverIcon(Hand))
    }
}

/** Control segmentado al estilo de macOS. */
@Composable
fun Segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Row(Modifier.clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(3.dp)) {
        options.forEachIndexed { i, o ->
            val sel = i == selected
            val bg by animateColorAsState(if (sel) MaterialTheme.colorScheme.surface else Color.Transparent)
            Text(o, Modifier.clip(RoundedCornerShape(8.dp)).background(bg).pointerHoverIcon(Hand).clickable { onSelect(i) }.padding(horizontal = 14.dp, vertical = 6.dp),
                style = MaterialTheme.typography.labelLarge, color = if (sel) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Abrir un archivo con la ventana de Windows. */
fun pickFile(types: List<Pair<String, String>> = NativeDialogs.MEDIA): File? = NativeDialogs.openFiles(false, types).firstOrNull()

/** Abrir varios archivos a la vez. */
fun pickFiles(types: List<Pair<String, String>> = NativeDialogs.MEDIA): List<File> = NativeDialogs.openFiles(true, types)

fun pickFolder(): File? = NativeDialogs.openFolder()

/** Funciones ocultas: textos y app propios para el estado de Discord. */
@Composable
private fun HiddenSettings(s: Settings.Values) {
    SettingsGroup(t("Funciones ocultas", "Hidden features"), Icons.Rounded.Science) {
        if (s.rpc) {
            HiddenField(t("Application ID (discord.com/developers)", "Application ID (discord.com/developers)"), s.rpcAppId) { v -> Settings.update { it.copy(rpcAppId = v.filter { c -> c.isDigit() }) } }
            HiddenField(t("Primera línea ({title}, {artist})", "First line ({title}, {artist})"), s.rpcDetails) { v -> Settings.update { it.copy(rpcDetails = v) } }
            HiddenField(t("Segunda línea", "Second line"), s.rpcState) { v -> Settings.update { it.copy(rpcState = v) } }
            Text(t("Estado en Discord: Application ID de otra app tuya (vacío = ZeroPlayer) y textos propios.", "Discord status: Application ID of another app of yours (empty = ZeroPlayer) and custom texts."),
                Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        SwitchRow(t("Mostrar funciones ocultas", "Show hidden features"), t("Al quitarlo, esta sección se esconde otra vez", "Turning it off hides this section again"), true) { v -> if (!v) Settings.update { it.copy(hidden = false) } }
    }
}

@Composable
private fun HiddenField(label: String, value: String, onChange: (String) -> Unit) {
    var text by remember(label) { mutableStateOf(value) }
    androidx.compose.material3.OutlinedTextField(text, { text = it; onChange(it) }, Modifier.fillMaxWidth().padding(vertical = 4.dp), label = { Text(label) }, singleLine = true, shape = RoundedCornerShape(12.dp))
}
