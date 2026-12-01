package dev.xito.player.ui.screens

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material.icons.rounded.Check
import kotlinx.coroutines.launch

import androidx.compose.runtime.rememberCoroutineScope

import dev.xito.player.ui.components.ExpressiveRefresh

import dev.xito.player.data.I18n

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlaylistRemove
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.RingVolume
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.xito.player.data.Library
import dev.xito.player.data.MediaEntry
import dev.xito.player.data.MediaRepo
import dev.xito.player.data.Prefs
import dev.xito.player.data.formatSize
import dev.xito.player.data.formatTime
import dev.xito.player.data.resolutionLabel
import dev.xito.player.playback.Player
import dev.xito.player.ui.components.Artwork
import dev.xito.player.ui.components.ConfirmDialog
import dev.xito.player.ui.components.LoadingBlob
import dev.xito.player.ui.components.ExpressiveLoader
import dev.xito.player.ui.components.rememberStaggerClock
import dev.xito.player.ui.components.stagger
import dev.xito.player.features.PlayingBars
import dev.xito.player.ui.components.PillTabs
import dev.xito.player.ui.components.SkeletonRows
import dev.xito.player.ui.components.WavyDivider
import androidx.compose.foundation.clickable
import dev.xito.player.ui.components.EmptyState
import dev.xito.player.ui.components.ExpressiveIconButton
import dev.xito.player.ui.components.ExpressiveTextButton
import dev.xito.player.ui.components.Gap
import dev.xito.player.ui.components.InfoSheet
import dev.xito.player.ui.components.LocalActions
import dev.xito.player.ui.components.MenuRow
import dev.xito.player.ui.components.NameDialog
import dev.xito.player.ui.components.PlaylistPickerSheet
import dev.xito.player.ui.components.SortSheet
import dev.xito.player.ui.components.XitoSheet
import dev.xito.player.ui.components.bouncyClick
import dev.xito.player.ui.components.scallopShape
import dev.xito.player.ui.theme.MonoDigits
import java.text.DateFormat
import java.util.Date

/**
 * Lista que se abre al entrar en una carpeta, un álbum, un artista o una lista.
 * Si [playlist] no es nulo, las canciones se leen en vivo de esa lista.
 */
data class Detail(
    val title: String,
    val subtitle: String,
    val items: List<MediaEntry>,
    val isVideo: Boolean,
    val playlist: String? = null,
    val art: Any? = null,
    val folder: String? = null, // carpeta real (se puede ordenar y filtrar)
)

private val FullSpan: (LazyGridItemSpanScope) -> GridItemSpan = { GridItemSpan(it.maxLineSpan) }

private val VideoSorts = listOf(I18n.L("Más recientes"), I18n.L("Nombre"), I18n.L("Duración"), I18n.L("Tamaño"))
private val SongSorts = listOf(I18n.L("Título"), I18n.L("Artista"), I18n.L("Más recientes"), I18n.L("Duración"))

private fun sortVideos(list: List<MediaEntry>, mode: Int) = when (mode) {
    1 -> list.sortedBy { it.title.lowercase() }
    2 -> list.sortedByDescending { it.duration }
    3 -> list.sortedByDescending { it.size }
    else -> list
}

private fun sortSongs(list: List<MediaEntry>, mode: Int) = when (mode) {
    1 -> list.sortedWith(compareBy({ it.artist.lowercase() }, { it.title.lowercase() }))
    2 -> list.sortedByDescending { it.added }
    3 -> list.sortedByDescending { it.duration }
    else -> list.sortedBy { it.title.lowercase() }
}

@Composable
fun ScreenHeader(title: String, modifier: Modifier = Modifier, actions: @Composable () -> Unit = {}) {
    Row(modifier.fillMaxWidth().statusBarsPadding().padding(start = 4.dp, top = 18.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { actions() }
    }
}

@Composable
private fun SearchField(query: String, onChange: (String) -> Unit, visible: Boolean, hint: String) {
    val focus = remember { FocusRequester() }
    AnimatedVisibility(visible, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
        LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
        TextField(
            query, onChange,
            Modifier.fillMaxWidth().padding(bottom = 10.dp).focusRequester(focus),
            placeholder = { Text(hint) },
            leadingIcon = { Icon(Icons.Rounded.Search, null) },
            trailingIcon = { if (query.isNotEmpty()) IconButton({ onChange("") }) { Icon(Icons.Rounded.Close, I18n.L("Borrar")) } },
            singleLine = true,
            shape = CircleShape,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            colors = TextFieldDefaults.colors(
                focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh, unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            ),
        )
    }
}

@Composable
private fun LibraryGate(hasPermission: Boolean, onRequestPermission: () -> Unit, video: Boolean) {
    val loaded by MediaRepo.loadedOnce.collectAsState()
    val loading by MediaRepo.loading.collectAsState()
    when {
        !hasPermission -> EmptyState(
            Icons.Rounded.Lock, I18n.L("Falta un permiso"),
            I18n.L("Para mostrar tus {0}, ZeroPlayer necesita acceso a los archivos multimedia del teléfono.", if (video) I18n.L("vídeos") else "canciones"),
        ) { ExpressiveTextButton(I18n.L("Dar permiso"), null, onRequestPermission) }
        !loaded || loading -> Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
            Gap(20.dp)
            ExpressiveLoader(size = 64.dp)
            Gap(16.dp)
            Text(if (video) I18n.L("Buscando tus vídeos…") else I18n.L("Buscando tu música…"), style = MaterialTheme.typography.titleMedium)
            Gap(4.dp)
            Text(I18n.L("La primera vez puede tardar un poco"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Gap(24.dp); SkeletonRows()
        }
        else -> EmptyState(
            if (video) Icons.Rounded.Movie else Icons.Rounded.MusicNote,
            if (video) I18n.L("No hay vídeos") else I18n.L("No hay música"),
            I18n.L("Copia archivos al teléfono o usa la pestaña Explorar para abrir un archivo, una carpeta o un enlace."),
        )
    }
}

// ---------------------------------------------------------------------------------- Vídeo

@Composable
fun VideoTab(hasPermission: Boolean, onRequestPermission: () -> Unit, bottomPad: Dp, onOpen: (Detail) -> Unit) {
    val actions = LocalActions.current
    val videos by MediaRepo.videos.collectAsState()
    val settings by Prefs.settings.collectAsState()
    val resumeVersion by Prefs.resumeVersion.collectAsState()
    var mode by rememberSaveable { mutableIntStateOf(0) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var sorting by remember { mutableStateOf(false) }
    var menuFor by remember { mutableStateOf<MediaEntry?>(null) }
    val filtered = remember(videos, query, settings.videoSort) {
        sortVideos(if (query.isBlank()) videos else videos.filter { it.title.contains(query, true) || it.folder.contains(query, true) }, settings.videoSort)
    }
    val folders = remember(filtered) { MediaRepo.folders(filtered) }
    val clock = rememberStaggerClock(mode)
    val last = remember(videos, resumeVersion) {
        Prefs.lastVideoKey().takeIf { it.isNotEmpty() && Prefs.resumePosition(it) > 0 }?.let { k -> videos.firstOrNull { it.key == k } }
    }

    val refreshCtx = androidx.compose.ui.platform.LocalContext.current
    val refreshScope = rememberCoroutineScope()
    var refreshing by remember { mutableStateOf(false) }
    ExpressiveRefresh(refreshing, { refreshScope.launch { refreshing = true; val t = System.currentTimeMillis(); MediaRepo.refresh(refreshCtx); kotlinx.coroutines.delay((900 - (System.currentTimeMillis() - t)).coerceAtLeast(0)); refreshing = false } }) {
    LazyVerticalGrid(
        columns = if (settings.videoGrid && mode == 0) GridCells.Adaptive(if (LocalWide.current) 200.dp else 156.dp) else if (LocalWide.current) GridCells.Adaptive(420.dp) else GridCells.Fixed(1),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = bottomPad),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(span = FullSpan, key = "header") {
            Column {
                ScreenHeader(I18n.L("Vídeos")) {
                    ExpressiveIconButton(if (searching) Icons.Rounded.Close else Icons.Rounded.Search, { searching = !searching; if (!searching) query = "" }, selected = searching, description = I18n.L("Buscar"))
                    ExpressiveIconButton(Icons.AutoMirrored.Rounded.Sort, { sorting = true }, selected = settings.videoSort != 0, description = I18n.L("Ordenar"))
                    ExpressiveIconButton(if (settings.videoGrid) Icons.Rounded.ViewAgenda else Icons.Rounded.GridView, { Prefs.update { it.copy(videoGrid = !it.videoGrid) } }, description = I18n.L("Cambiar vista"))
                }
                SearchField(query, { query = it }, searching, I18n.L("Buscar vídeos"))
                if (hasPermission && videos.isNotEmpty()) PillTabs(listOf(I18n.L("Todos"), I18n.L("Carpetas")), mode, { mode = it }, Modifier.padding(bottom = 4.dp))
            }
        }
        if (!hasPermission || videos.isEmpty()) {
            item(span = FullSpan, key = "gate") { LibraryGate(hasPermission, onRequestPermission, video = true) }
            return@LazyVerticalGrid
        }
        if (mode == 0) {
            if (last != null && query.isBlank()) {
                item(span = FullSpan, key = "continue") { ContinueCard(last, resumeVersion) { actions.playVideo(listOf(last), 0) } }
            }
            if (settings.videoGrid) {
                itemsIndexed(filtered, key = { _, e -> e.id }) { i, e -> VideoCard(e, resumeVersion, Modifier.animateItem().stagger(i, clock), { menuFor = e }) { actions.playVideo(filtered, i) } }
            } else {
                itemsIndexed(filtered, key = { _, e -> e.id }) { i, e -> VideoRow(e, resumeVersion, Modifier.animateItem().stagger(i, clock), { menuFor = e }) { actions.playVideo(filtered, i) } }
            }
        } else {
            items(folders, key = { it.path }) { f ->
                CollectionRow(Icons.Rounded.Folder, f.name, "${f.items.size} ${if (f.items.size == 1) I18n.L("vídeo") else I18n.L("vídeos")}", f.items.first().art, video = true, modifier = Modifier.animateItem()) {
                    onOpen(Detail(f.name, f.path, f.items, true, folder = f.path))
                }
            }
        }
        if (filtered.isEmpty()) item(span = FullSpan, key = "none") { Text(I18n.L("Sin resultados"), Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
    }
    if (sorting) SortSheet(VideoSorts, settings.videoSort, { sorting = false }) { v -> Prefs.update { it.copy(videoSort = v) } }
    menuFor?.let { e -> EntryMenu(e, null) { menuFor = null } }
}

/** Marca de "visto" en la miniatura. */
@Composable
private fun WatchedMark(key: String, version: Int, modifier: Modifier = Modifier) {
    val w = remember(key, version) { Prefs.isWatched(key) && Prefs.resumePosition(key) == 0L }
    if (w) Box(modifier.size(22.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
        Icon(Icons.Rounded.Check, I18n.L("Visto"), Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onPrimary)
    }
}

@Composable
private fun ResumeBar(key: String, version: Int, modifier: Modifier = Modifier) {
    val f = remember(key, version) { Prefs.resumeFraction(key) }
    if (f > 0f) {
        Box(modifier.fillMaxWidth().height(4.dp).background(Color.Black.copy(alpha = 0.45f))) {
            Box(Modifier.fillMaxWidth(f).height(4.dp).background(MaterialTheme.colorScheme.primary))
        }
    }
}

@Composable
private fun Badge(text: String, modifier: Modifier = Modifier) {
    Text(
        text, modifier.clip(RoundedCornerShape(8.dp)).background(Color.Black.copy(alpha = 0.62f)).padding(horizontal = 7.dp, vertical = 3.dp),
        color = Color.White, style = MonoDigits.copy(fontSize = MaterialTheme.typography.labelSmall.fontSize),
    )
}

@Composable
private fun VideoCard(e: MediaEntry, resumeVersion: Int, modifier: Modifier = Modifier, onLongClick: (() -> Unit)? = null, onClick: () -> Unit) {
    Column(modifier.clip(RoundedCornerShape(24.dp)).bouncyClick(onLongClick, onClick)) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 10f).clip(RoundedCornerShape(24.dp))) {
            Artwork(e.art, Modifier.fillMaxSize(), RoundedCornerShape(0.dp), video = true, iconSize = 36.dp)
            val res = resolutionLabel(e.width, e.height)
            if (res.isNotEmpty() && minOf(e.width, e.height) >= 720) Badge(res, Modifier.align(Alignment.TopStart).padding(8.dp))
            if (e.duration > 0) Badge(formatTime(e.duration), Modifier.align(Alignment.BottomEnd).padding(8.dp))
            ResumeBar(e.key, resumeVersion, Modifier.align(Alignment.BottomCenter))
            WatchedMark(e.key, resumeVersion, Modifier.align(Alignment.TopEnd).padding(8.dp))
        }
        Column(Modifier.padding(horizontal = 6.dp, vertical = 8.dp)) {
            Text(e.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(listOf(formatSize(e.size), e.folder).filter { it.isNotBlank() }.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
fun VideoRow(e: MediaEntry, resumeVersion: Int, modifier: Modifier = Modifier, onLongClick: (() -> Unit)? = null, onClick: () -> Unit) {
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(MaterialTheme.colorScheme.surfaceContainerLow).bouncyClick(onLongClick, onClick).padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(width = 128.dp, height = 76.dp).clip(RoundedCornerShape(16.dp))) {
            Artwork(e.art, Modifier.fillMaxSize(), RoundedCornerShape(0.dp), video = true)
            if (e.duration > 0) Badge(formatTime(e.duration), Modifier.align(Alignment.BottomEnd).padding(5.dp))
            ResumeBar(e.key, resumeVersion, Modifier.align(Alignment.BottomCenter))
            WatchedMark(e.key, resumeVersion, Modifier.align(Alignment.TopEnd).padding(5.dp))
        }
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            Text(e.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Gap(2.dp)
            val res = resolutionLabel(e.width, e.height)
            Text(listOf(res, if (e.size > 0) formatSize(e.size) else "", e.folder).filter { it.isNotEmpty() }.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (onLongClick != null) IconButton(onLongClick) { Icon(Icons.Rounded.MoreVert, I18n.L("Más opciones"), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Composable
private fun ContinueCard(e: MediaEntry, resumeVersion: Int, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(32.dp)).background(MaterialTheme.colorScheme.primaryContainer).bouncyClick(onClick = onClick).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(width = 132.dp, height = 84.dp).clip(RoundedCornerShape(24.dp))) {
            Artwork(e.art, Modifier.fillMaxSize(), RoundedCornerShape(0.dp), video = true)
            ResumeBar(e.key, resumeVersion, Modifier.align(Alignment.BottomCenter))
        }
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(I18n.L("CONTINUAR VIENDO"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            Text(e.title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onPrimaryContainer, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val pos = remember(e.key, resumeVersion) { Prefs.resumePosition(e.key) }
            Text("${formatTime(pos)} de ${formatTime(e.duration)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f))
        }
        Box(Modifier.size(52.dp).clip(remember { scallopShape(8, 0.07f) }).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.PlayArrow, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(28.dp))
        }
        Gap(w = 4.dp)
    }
}

@Composable
fun CollectionRow(icon: ImageVector, title: String, subtitle: String, art: Any?, video: Boolean, modifier: Modifier = Modifier, round: Boolean = false, onClick: () -> Unit) {
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(MaterialTheme.colorScheme.surfaceContainerLow).bouncyClick(onClick = onClick).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(contentAlignment = Alignment.BottomEnd) {
            Artwork(art, Modifier.size(56.dp), if (round) remember { scallopShape(10, 0.06f) } else RoundedCornerShape(16.dp), video = video)
            if (!round) Box(Modifier.size(24.dp).clip(CircleShape).background(MaterialTheme.colorScheme.tertiaryContainer), contentAlignment = Alignment.Center) {
                Icon(icon, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onTertiaryContainer)
            }
        }
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

// --------------------------------------------------------------------------------- Música

private fun songs(n: Int) = "${n} ${if (n == 1) I18n.L("canción") else "canciones"}"

@Composable
fun MusicTab(hasPermission: Boolean, onRequestPermission: () -> Unit, bottomPad: Dp, onOpen: (Detail) -> Unit) {
    val audios by MediaRepo.audios.collectAsState()
    val state by Player.state.collectAsState()
    val settings by Prefs.settings.collectAsState()
    val favorites by Library.favorites.collectAsState()
    val history by Library.history.collectAsState()
    val playlists by Library.playlists.collectAsState()
    val smart by Library.smart.collectAsState()
    var mode by rememberSaveable { mutableIntStateOf(0) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var sorting by remember { mutableStateOf(false) }
    var creating by remember { mutableStateOf(false) }
    var creatingSmart by remember { mutableStateOf(false) }
    var menuFor by remember { mutableStateOf<MediaEntry?>(null) }
    val filtered = remember(audios, query) {
        if (query.isBlank()) audios else audios.filter { it.title.contains(query, true) || it.artist.contains(query, true) || it.album.contains(query, true) }
    }
    val songs = remember(filtered, settings.songSort) { sortSongs(filtered, settings.songSort) }
    val albums = remember(filtered) { MediaRepo.albums(filtered) }
    val artists = remember(filtered) { MediaRepo.artists(filtered) }
    val folders = remember(filtered) { MediaRepo.folders(filtered) }
    val byKey = remember(audios) { audios.associateBy { it.key } }
    val currentKey = state.current?.takeIf { !it.isVideo }?.key
    val clock = rememberStaggerClock(mode)

    val refreshCtx = androidx.compose.ui.platform.LocalContext.current
    val refreshScope = rememberCoroutineScope()
    var refreshing by remember { mutableStateOf(false) }
    ExpressiveRefresh(refreshing, { refreshScope.launch { refreshing = true; val t = System.currentTimeMillis(); MediaRepo.refresh(refreshCtx); kotlinx.coroutines.delay((900 - (System.currentTimeMillis() - t)).coerceAtLeast(0)); refreshing = false } }) {
    LazyVerticalGrid(
        columns = if (mode == 1) GridCells.Adaptive(if (LocalWide.current) 180.dp else 148.dp) else if (LocalWide.current) GridCells.Adaptive(400.dp) else GridCells.Fixed(1),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = bottomPad),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(if (mode == 1) 12.dp else 6.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(span = FullSpan, key = "header") {
            Column {
                ScreenHeader(I18n.L("Música")) {
                    ExpressiveIconButton(if (searching) Icons.Rounded.Close else Icons.Rounded.Search, { searching = !searching; if (!searching) query = "" }, selected = searching, description = I18n.L("Buscar"))
                    ExpressiveIconButton(Icons.AutoMirrored.Rounded.Sort, { sorting = true }, selected = settings.songSort != 0, description = I18n.L("Ordenar canciones"))
                }
                SearchField(query, { query = it }, searching, I18n.L("Buscar canciones, artistas o álbumes"))
                if (hasPermission && audios.isNotEmpty()) {
                    PillTabs(listOf(I18n.L("Canciones"), I18n.L("Álbumes"), I18n.L("Artistas"), I18n.L("Listas"), I18n.L("Carpetas")), mode, { mode = it })
                    Gap(6.dp)
                }
            }
        }
        if (!hasPermission || audios.isEmpty()) {
            item(span = FullSpan, key = "gate") { LibraryGate(hasPermission, onRequestPermission, video = false) }
            return@LazyVerticalGrid
        }
        when (mode) {
            0 -> {
                item(span = FullSpan, key = "actions") { PlayAllRow(songs) }
                itemsIndexed(songs, key = { _, e -> e.id }) { i, e ->
                    SongRow(e, e.key == currentKey, state.playing, Modifier.animateItem().stagger(i, clock), onMore = { menuFor = e }) { Player.playQueue(songs, i) }
                }
            }
            1 -> items(albums, key = { it.id }) { a ->
                Column(Modifier.animateItem().clip(RoundedCornerShape(28.dp)).bouncyClick { onOpen(Detail(a.name, a.artist.ifBlank { I18n.L("Álbum") }, a.tracks, false, art = a.tracks.first().art)) }) {
                    Artwork(a.tracks.first().art, Modifier.fillMaxWidth().aspectRatio(1f), RoundedCornerShape(28.dp), iconSize = 44.dp)
                    Column(Modifier.padding(horizontal = 8.dp, vertical = 8.dp)) {
                        Text(a.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(a.artist.ifBlank { songs(a.tracks.size) }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            2 -> items(artists, key = { it.name }) { a ->
                CollectionRow(Icons.Rounded.MusicNote, a.name, songs(a.tracks.size), a.tracks.first().art, video = false, modifier = Modifier.animateItem(), round = true) {
                    onOpen(Detail(a.name, I18n.L("Artista"), a.tracks, false, art = a.tracks.first().art))
                }
            }
            3 -> {
                item(key = "fav") {
                    val n = favorites.count { it in byKey }
                    CollectionRow(Icons.Rounded.Favorite, I18n.L("Favoritas"), songs(n), favorites.firstNotNullOfOrNull { byKey[it]?.art }, video = false) {
                        onOpen(Detail(I18n.L("Favoritas"), I18n.L("Lista"), emptyList(), false, playlist = Library.FAVORITES))
                    }
                }
                item(key = "history") {
                    val n = history.count { it in byKey }
                    CollectionRow(Icons.Rounded.History, I18n.L("Escuchadas hace poco"), songs(n), history.firstNotNullOfOrNull { byKey[it]?.art }, video = false) {
                        onOpen(Detail(I18n.L("Escuchadas hace poco"), I18n.L("Historial"), emptyList(), false, playlist = Library.HISTORY))
                    }
                }
                items(playlists, key = { "pl:" + it.name }) { p ->
                    CollectionRow(Icons.AutoMirrored.Rounded.QueueMusic, p.name, songs(p.keys.count { it in byKey }), p.keys.firstNotNullOfOrNull { byKey[it]?.art }, video = false, modifier = Modifier.animateItem()) {
                        onOpen(Detail(p.name, I18n.L("Lista"), emptyList(), false, playlist = p.name))
                    }
                }
                item(key = "new") { ExpressiveTextButton(I18n.L("Nueva lista"), Icons.Rounded.Add, { creating = true }, Modifier.fillMaxWidth().padding(top = 6.dp), primary = false) }
                item(key = "smartTitle") { Text(I18n.L("Carpetas inteligentes"), Modifier.padding(top = 18.dp, start = 4.dp, bottom = 2.dp), style = MaterialTheme.typography.titleMedium) }
                items(smart, key = { "sm:" + it.name }) { f ->
                    val items = remember(f, audios) { Library.smartItems(f, audios) }
                    CollectionRow(Icons.Rounded.AutoAwesome, f.name, "${I18n.L(SmartTypes.getOrElse(f.type) { "" })} · ${songs(items.size)}", items.firstOrNull()?.art, video = false, modifier = Modifier.animateItem()) {
                        onOpen(Detail(f.name, I18n.L("Carpeta inteligente"), emptyList(), false, playlist = Library.SMART + f.name))
                    }
                }
                item(key = "newSmart") { ExpressiveTextButton(I18n.L("Nueva carpeta inteligente"), Icons.Rounded.AutoAwesome, { creatingSmart = true }, Modifier.fillMaxWidth().padding(top = 6.dp), primary = false) }
            }
            else -> items(folders, key = { it.path }) { f ->
                CollectionRow(Icons.Rounded.Folder, f.name, songs(f.items.size), f.items.first().art, video = false, modifier = Modifier.animateItem()) {
                    onOpen(Detail(f.name, f.path, f.items, false, folder = f.path))
                }
            }
        }
        if (filtered.isEmpty() && mode != 3) item(span = FullSpan, key = "none") { Text(I18n.L("Sin resultados"), Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
    }
    if (sorting) SortSheet(SongSorts, settings.songSort, { sorting = false }) { v -> Prefs.update { it.copy(songSort = v) } }
    if (creating) NameDialog(I18n.L("Nueva lista"), I18n.L("Crear"), { creating = false }) { Library.createPlaylist(it); creating = false }
    if (creatingSmart) SmartFolderDialog { creatingSmart = false }
    menuFor?.let { e -> EntryMenu(e, null) { menuFor = null } }
}

@Composable
private fun PlayAllRow(songs: List<MediaEntry>) {
    Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ExpressiveTextButton(I18n.L("Reproducir"), Icons.Rounded.PlayArrow, { Player.playQueue(songs, 0) }, Modifier.weight(1.2f))
        ExpressiveTextButton(I18n.L("Aleatorio"), Icons.Rounded.Shuffle, { Player.playShuffled(songs) }, Modifier.weight(1f), primary = false)
    }
}

@Composable
fun SongRow(e: MediaEntry, current: Boolean, playing: Boolean, modifier: Modifier = Modifier, onMore: (() -> Unit)? = null, onClick: () -> Unit) {
    val bg by animateColorAsState(if (current) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow, tween(300), label = "rowBg")
    val corner by animateDpAsState(if (current) 30.dp else 22.dp, label = "rowCorner")
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(corner)).background(bg).bouncyClick(onMore, onClick).padding(start = 8.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Artwork(e.art, Modifier.size(52.dp), RoundedCornerShape(if (current) 26.dp else 15.dp), iconSize = 24.dp)
            androidx.compose.animation.AnimatedVisibility(current, enter = scaleIn() + fadeIn(), exit = fadeOut()) {
                Box(Modifier.size(52.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.45f)), contentAlignment = Alignment.Center) {
                    PlayingBars(playing, color = Color.White, height = 20.dp)
                }
            }
        }
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(e.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = if (current) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface)
            Text(e.artist.ifBlank { I18n.L("Artista desconocido") }, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = if (current) MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f) else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (e.duration > 0) Text(formatTime(e.duration), style = MonoDigits.copy(fontSize = MaterialTheme.typography.labelMedium.fontSize), color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (onMore != null) {
            Gap(w = 8.dp)
            Box(Modifier.size(36.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest).clickable(onClick = onMore), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.MoreVert, I18n.L("Más opciones"), Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurface)
            }
            Gap(w = 10.dp)
        } else Gap(w = 14.dp)
    }
}

/** Datos básicos de un archivo que no está sonando. */
fun entryInfo(e: MediaEntry): List<Pair<String, String>> = buildList {
    add(I18n.L("Nombre") to e.title)
    if (e.artist.isNotBlank()) add(I18n.L("Artista") to e.artist)
    if (e.album.isNotBlank()) add(I18n.L("Álbum") to e.album)
    if (e.duration > 0) add(I18n.L("Duración") to formatTime(e.duration))
    if (e.width > 0 && e.height > 0) add("Resolución" to "${e.width}×${e.height}")
    if (e.size > 0) add(I18n.L("Tamaño") to formatSize(e.size))
    if (e.added > 0) add(I18n.L("Añadido") to DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(e.added * 1000)))
    add((if (e.path != null) I18n.L("Ubicación") else I18n.L("Dirección")) to (e.path ?: e.uri.toString()))
}

/** Menú de una canción o un vídeo. [playlist] es la lista desde la que se abrió, si la hay. */
@Composable
fun EntryMenu(e: MediaEntry, playlist: String?, onDismiss: () -> Unit) {
    val actions = LocalActions.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val favorites by Library.favorites.collectAsState()
    var mode by remember { mutableIntStateOf(0) }
    when (mode) {
        1 -> InfoSheet(I18n.L("Información"), entryInfo(e), onDismiss)
        2 -> PlaylistPickerSheet(listOf(e.key), onDismiss)
        3 -> ConfirmDialog(I18n.L("¿Eliminar del teléfono?"), I18n.L("«{0}» se borrará del almacenamiento. No se puede deshacer.", e.title), I18n.L("Eliminar"), onDismiss) { actions.delete(e); onDismiss() }
        else -> XitoSheet(e.title, onDismiss) {
            val meta = listOf(e.artist, e.album.takeIf { !e.isVideo }.orEmpty(), if (e.size > 0) formatSize(e.size) else "").filter { it.isNotBlank() }.joinToString(" · ")
            if (meta.isNotEmpty()) Text(meta, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Gap(12.dp)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (e.isVideo) {
                    MenuRow(Icons.Rounded.PlayArrow, I18n.L("Reproducir")) { actions.playVideo(listOf(e), 0); onDismiss() }
                    MenuRow(Icons.Rounded.Headphones, I18n.L("Reproducir solo el sonido"), I18n.L("Suena como música, con la pantalla apagada si quieres")) { Player.playQueue(listOf(e), 0, asAudio = true); onDismiss() }
                    val watched = Prefs.isWatched(e.key) && Prefs.resumePosition(e.key) == 0L
                    MenuRow(Icons.Rounded.Check, if (watched) I18n.L("Marcar como no visto") else I18n.L("Marcar como visto")) { Prefs.setWatched(e.key, !watched); onDismiss() }
                } else {
                    val fav = e.key in favorites
                    MenuRow(Icons.AutoMirrored.Rounded.PlaylistPlay, I18n.L("Reproducir a continuación")) { Player.playNext(e); onDismiss() }
                    MenuRow(Icons.AutoMirrored.Rounded.QueueMusic, I18n.L("Añadir a la cola")) { Player.addToQueue(e); onDismiss() }
                    MenuRow(if (fav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, if (fav) I18n.L("Quitar de favoritas") else I18n.L("Añadir a favoritas"), highlighted = fav) { Library.toggleFavorite(e.key) }
                    MenuRow(Icons.AutoMirrored.Rounded.PlaylistAdd, I18n.L("Añadir a una lista…")) { mode = 2 }
                    if (playlist != null) MenuRow(Icons.Rounded.PlaylistRemove, I18n.L("Quitar de esta lista")) { Library.removeFromPlaylist(playlist, e.key); onDismiss() }
                }
                MenuRow(Icons.Rounded.Info, I18n.L("Información")) { mode = 1 }
                if (e.uri.scheme == "content") {
                    MenuRow(Icons.Rounded.Share, I18n.L("Compartir")) { actions.share(e); onDismiss() }
                    MenuRow(Icons.Rounded.SwapHoriz, I18n.L("Enviar a otro dispositivo"), I18n.L("Por wifi a otro móvil o PC")) { dev.xito.player.transfer.Transfer.sendLater(listOf(e.uri)); onDismiss() }
                    if (dev.xito.player.features.SongShare.canRingtone(e)) MenuRow(Icons.Rounded.RingVolume, I18n.L("Poner como tono de llamada")) { dev.xito.player.features.SongShare.setRingtone(context, e); onDismiss() }
                    MenuRow(Icons.Rounded.Delete, I18n.L("Eliminar del teléfono"), danger = true) { if (android.os.Build.VERSION.SDK_INT >= 30) { actions.delete(e); onDismiss() } else mode = 3 }
                }
            }
        }
    }
}

// ------------------------------------------------------------- Carpeta / álbum / artista / lista

@Composable
fun CollectionScreen(detail: Detail, bottomPad: Dp, onBack: () -> Unit) {
    val actions = LocalActions.current
    val state by Player.state.collectAsState()
    val resumeVersion by Prefs.resumeVersion.collectAsState()
    val audios by MediaRepo.audios.collectAsState()
    val videos by MediaRepo.videos.collectAsState()
    val favorites by Library.favorites.collectAsState()
    val history by Library.history.collectAsState()
    val playlists by Library.playlists.collectAsState()
    var menuFor by remember { mutableStateOf<MediaEntry?>(null) }
    var confirm by remember { mutableStateOf(false) }
    val clock = rememberStaggerClock(detail)

    // Las listas se leen en vivo; lo demás se filtra por si se ha borrado algún archivo.
    val smartFolders by Library.smart.collectAsState()
    val smartFolder = remember(detail, smartFolders) { Library.smartOf(detail.playlist) }
    val baseItems = remember(detail, audios, videos, favorites, history, playlists, smartFolder) {
        if (smartFolder != null) Library.smartItems(smartFolder, audios)
        else if (detail.playlist != null) {
            val byKey = audios.associateBy { it.key }
            Library.keysOf(detail.playlist).mapNotNull { byKey[it] }
        } else {
            val alive = (if (detail.isVideo) videos else audios).mapTo(HashSet()) { it.key }
            if (alive.isEmpty()) detail.items else detail.items.filter { it.key in alive }
        }
    }
    // Carpetas: orden elegido (se guarda por carpeta) y filtros. La cola y "siguiente" siguen este mismo orden.
    val sortVersion by Prefs.folderSortVersion.collectAsState()
    var sortMode by remember(detail.folder, sortVersion) { mutableIntStateOf(detail.folder?.let { Prefs.folderSort(it) } ?: 0) }
    var filter by rememberSaveable(detail.folder) { mutableIntStateOf(0) } // 0 todos · 1 sin ver · 2 a medias · 3 vistos
    var query by rememberSaveable(detail.folder) { mutableStateOf("") }
    var searching by rememberSaveable(detail.folder) { mutableStateOf(false) }
    var sorting by remember { mutableStateOf(false) }
    val items = remember(baseItems, sortMode, filter, query, resumeVersion) {
        if (detail.folder == null) baseItems else {
            var l = MediaRepo.sortFolder(baseItems, sortMode)
            if (query.isNotBlank()) l = l.filter { it.title.contains(query.trim(), true) }
            if (detail.isVideo) l = when (filter) {
                1 -> l.filter { !Prefs.isWatched(it.key) && Prefs.resumePosition(it.key) == 0L }
                2 -> l.filter { Prefs.resumePosition(it.key) > 0L }
                3 -> l.filter { Prefs.isWatched(it.key) }
                else -> l
            }
            l
        }
    }
    val currentKey = state.current?.takeIf { !it.isVideo }?.key
    val userPlaylist = detail.playlist != null && detail.playlist != Library.FAVORITES && detail.playlist != Library.HISTORY

    LazyVerticalGrid(
        columns = if (LocalWide.current) GridCells.Adaptive(420.dp) else GridCells.Fixed(1),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = bottomPad),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(if (detail.isVideo) 10.dp else 6.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(key = "header", span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
            Column(Modifier.statusBarsPadding().padding(top = 12.dp, bottom = 8.dp)) {
                Row {
                    ExpressiveIconButton(Icons.AutoMirrored.Rounded.ArrowBack, onBack, description = I18n.L("Atrás"))
                    Box(Modifier.weight(1f))
                    if (detail.folder != null) {
                        ExpressiveIconButton(if (searching) Icons.Rounded.Close else Icons.Rounded.Search, { searching = !searching; if (!searching) query = "" }, selected = searching, description = I18n.L("Buscar"))
                        Gap(w = 8.dp)
                        ExpressiveIconButton(Icons.AutoMirrored.Rounded.Sort, { sorting = true }, selected = sortMode != 0, description = I18n.L("Ordenar"))
                    }
                    // 2.22 · Acceso directo a esta carpeta, álbum, artista o lista.
                    var pin by remember { mutableStateOf(false) }
                    val pinItem = remember(detail) {
                        val target = when {
                            detail.folder != null -> "folder|${detail.folder}|${if (detail.isVideo) "v" else "a"}"
                            detail.playlist != null -> if (detail.playlist == Library.HISTORY) null else "playlist|${detail.playlist}"
                            detail.subtitle == I18n.L("Artista") -> detail.items.firstOrNull()?.artist?.let { "artist|$it" }
                            else -> detail.items.firstOrNull()?.album?.takeIf { it.isNotBlank() }?.let { "album|$it" }
                        }
                        target?.let { dev.xito.player.data.Shortcuts.Item("local", it, detail.title, detail.subtitle.takeIf { detail.folder == null }.orEmpty()) }
                    }
                    if (pinItem != null) {
                        ExpressiveIconButton(Icons.Rounded.PushPin, { pin = true }, description = I18n.L("Acceso directo"))
                        Gap(w = 8.dp)
                        if (pin) dev.xito.player.ui.components.ShortcutSheet(pinItem, detail.art ?: detail.items.firstOrNull()?.art) { pin = false }
                    }
                    if (userPlaylist || (detail.playlist == Library.HISTORY && items.isNotEmpty())) {
                        ExpressiveIconButton(Icons.Rounded.Delete, { confirm = true }, description = if (userPlaylist) I18n.L("Eliminar lista") else I18n.L("Borrar historial"))
                    }
                }
                Gap(16.dp)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (detail.art != null) {
                        Artwork(detail.art, Modifier.size(112.dp), RoundedCornerShape(32.dp), iconSize = 40.dp)
                        Gap(w = 16.dp)
                    }
                    Column(Modifier.weight(1f)) {
                        Text(detail.title, style = MaterialTheme.typography.displaySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text("${detail.subtitle} · ${items.size} ${if (items.size == 1) I18n.L("elemento") else I18n.L("elementos")}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (detail.folder != null) {
                    SearchField(query, { query = it }, searching, I18n.L("Buscar en la carpeta"))
                    if (detail.isVideo) {
                        Gap(8.dp)
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(I18n.L("Todos"), I18n.L("Sin ver"), I18n.L("A medias"), I18n.L("Vistos")).forEachIndexed { i, t ->
                                FilterChip(filter == i, { filter = i }, { Text(t) })
                            }
                        }
                    }
                }
                Gap(8.dp)
                WavyDivider()
                Gap(8.dp)
                if (items.isNotEmpty()) {
                    if (detail.isVideo) ExpressiveTextButton(I18n.L("Reproducir todo"), Icons.Rounded.PlayArrow, { actions.playVideo(items, 0) }, Modifier.fillMaxWidth())
                    else PlayAllRow(items)
                } else {
                    Text(
                        if (smartFolder != null) I18n.L("Todavía no hay canciones que cumplan la regla.") else if (detail.playlist != null) I18n.L("Esta lista está vacía. Añade canciones desde el menú ⋮ de cada canción.") else I18n.L("No queda nada aquí."),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        if (detail.isVideo) {
            itemsIndexed(items, key = { _, e -> e.id }) { i, e -> VideoRow(e, resumeVersion, Modifier.animateItem(), { menuFor = e }) { actions.playVideo(items, i) } }
        } else {
            itemsIndexed(items, key = { _, e -> e.id }) { i, e -> SongRow(e, e.key == currentKey, state.playing, Modifier.animateItem().stagger(i, clock), onMore = { menuFor = e }) { Player.playQueue(items, i) } }
        }
    }
    menuFor?.let { e -> EntryMenu(e, detail.playlist.takeIf { smartFolder == null }) { menuFor = null } }
    if (sorting && detail.folder != null) SortSheet(MediaRepo.folderSorts, sortMode, { sorting = false }) { v -> sortMode = v; Prefs.setFolderSort(detail.folder, v) }
    if (confirm) {
        if (smartFolder != null) ConfirmDialog(I18n.L("¿Eliminar la carpeta inteligente?"), I18n.L("Se borrará «{0}». Las canciones no se tocan.", detail.title), I18n.L("Eliminar"), { confirm = false }) {
            Library.deleteSmart(smartFolder.name); confirm = false; onBack()
        } else if (userPlaylist) ConfirmDialog(I18n.L("¿Eliminar la lista?"), I18n.L("Se borrará la lista «{0}». Las canciones no se tocan.", detail.title), I18n.L("Eliminar"), { confirm = false }) {
            Library.deletePlaylist(detail.playlist!!); confirm = false; onBack()
        } else ConfirmDialog(I18n.L("¿Borrar el historial?"), I18n.L("Se vaciará la lista de canciones escuchadas hace poco."), I18n.L("Borrar"), { confirm = false }) {
            Library.clearHistory(); confirm = false
        }
    }
}
