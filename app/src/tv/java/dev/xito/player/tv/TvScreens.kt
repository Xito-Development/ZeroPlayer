package dev.xito.player.tv

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Switch
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import dev.xito.player.BuildConfig
import dev.xito.player.data.I18n
import dev.xito.player.data.Library
import dev.xito.player.data.LiveTv
import dev.xito.player.data.MediaEntry
import dev.xito.player.data.MediaRepo
import dev.xito.player.data.Prefs
import dev.xito.player.data.Updater
import dev.xito.player.data.formatTime
import dev.xito.player.features.Resolver
import dev.xito.player.features.YouTubeHistory
import dev.xito.player.playback.Player
import kotlinx.coroutines.launch

// ------------------------------------------------------------------ Inicio

@Composable
fun TvHome(onOpenPlayer: () -> Unit, onGo: (TvSection) -> Unit) {
    val context = LocalContext.current
    val videos by MediaRepo.videos.collectAsState()
    val audios by MediaRepo.audios.collectAsState()
    val history by Library.history.collectAsState()
    val yt by YouTubeHistory.items.collectAsState()
    val channels by LiveTv.tv.collectAsState()
    val favIds by LiveTv.favorites.collectAsState()
    val state by Player.state.collectAsState()
    val address by TvReceiver.address.collectAsState()
    LaunchedEffect(Unit) { YouTubeHistory.load(); LiveTv.loadFavorites(); runCatching { LiveTv.load(context) } }

    val byKey = remember(videos) { videos.associateBy { it.key } }
    val keepWatching = remember(history, videos) {
        history.mapNotNull { byKey[it] }.filter { Prefs.resumePosition(it.key) > 5_000 }.take(15)
    }
    val recent = remember(videos) { videos.sortedByDescending { it.added }.take(20) }
    val favChannels = remember(channels, favIds) { channels.filter { it.id in favIds && it.app == null } }
    val albums = remember(audios) { MediaRepo.albums(audios).take(20) }

    LazyColumn(contentPadding = PaddingValues(bottom = 48.dp)) {
        item { TvUpdateCard() }
        item {
            Column(
                Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color(0xFF123328), Color(0x00000000)))).padding(start = 48.dp, top = 40.dp, end = 48.dp, bottom = 12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AsyncImage(dev.xito.player.R.drawable.ic_logo, null, Modifier.size(56.dp))
                    Spacer(Modifier.width(16.dp))
                    Text("ZeroPlayer TV", style = MaterialTheme.typography.displaySmall, color = Color.White)
                }
                // Cómo enviar desde el móvil (lo más útil la primera vez).
                Row(
                    Modifier.padding(top = 22.dp).clip(RoundedCornerShape(22.dp)).background(Color(0x22FFFFFF)).border(1.dp, Color(0x332ED696), RoundedCornerShape(22.dp)).padding(18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Cast, null, Modifier.size(36.dp), tint = TvGreen)
                    Column(Modifier.padding(start = 16.dp)) {
                        Text(I18n.L("Envía desde el móvil a «{0}»", TvReceiver.name), style = MaterialTheme.typography.titleMedium, color = Color.White)
                        Text(
                            I18n.L("En ZeroPlayer del móvil: Enviar a TV o altavoz. Misma wifi.") + (address?.let { "  ·  " + I18n.L("Dirección: {0}", it) } ?: ""),
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (!TvReceiver.canOpenItself()) Text(
                            I18n.L("Para que se abra sola al enviar: Ajustes › Abrirse sola al recibir del móvil"),
                            Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall, color = TvGreen,
                        )
                    }
                }
            }
        }
        state.current?.let { cur ->
            item {
                TvRow(I18n.L("Ahora suena"), listOf(cur), { "now" }) { e ->
                    TvCard(e.title, e.artist.ifBlank { null }, e.art, progress = if (state.duration > 0) Player.position.value / state.duration.toFloat() else 0f,
                        placeholder = if (e.isVideo) Icons.Rounded.Movie else Icons.Rounded.MusicNote, onClick = onOpenPlayer)
                }
            }
        }
        item {
            TvRow(I18n.L("Seguir viendo"), keepWatching, { it.key }) { e ->
                TvCard(e.title, e.folder, e.art, progress = if (e.duration > 0) Prefs.resumePosition(e.key) / e.duration.toFloat() else 0f) {
                    tvPlay(listOf(e), 0); onOpenPlayer()
                }
            }
        }
        item {
            TvRow(I18n.L("Canales favoritos"), favChannels, { it.id }) { ch ->
                TvCard(ch.name, ch.subtitle, ch.logo, width = 220.dp, fit = true, placeholder = Icons.Rounded.LiveTv) {
                    tvPlay(favChannels.map { LiveTv.entryFor(it) }, favChannels.indexOf(ch)); onOpenPlayer()
                }
            }
        }
        item {
            TvRow(I18n.L("YouTube: visto hace poco"), yt.take(20), { it.id }) { v ->
                TvCard(v.title, v.channel, v.thumb) { tvPlay(listOf(v.entry()), 0); onOpenPlayer() }
            }
        }
        item {
            TvRow(I18n.L("Vídeos recientes"), recent, { it.key }) { e ->
                TvCard(e.title, e.folder, e.art) { tvPlay(recent, recent.indexOf(e)); onOpenPlayer() }
            }
        }
        item {
            TvRow(I18n.L("Música"), albums, { it.id }) { a ->
                TvCard(a.name, a.artist, a.tracks.firstOrNull()?.art, width = 200.dp, ratio = 1f, placeholder = Icons.Rounded.Album) {
                    tvPlay(a.tracks, 0); onOpenPlayer()
                }
            }
        }
        if (videos.isEmpty() && audios.isEmpty() && favChannels.isEmpty() && yt.isEmpty()) item {
            Column(Modifier.padding(48.dp)) {
                Text(I18n.L("Aún no hay vídeos ni música en esta tele. Prueba la TV en directo, busca en YouTube o envía algo desde el móvil."), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(Modifier.padding(top = 18.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    TvButton(I18n.L("TV en directo"), Icons.Rounded.LiveTv) { onGo(TvSection.Live) }
                    TvButton(I18n.L("Buscar"), Icons.Rounded.Search) { onGo(TvSection.Search) }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ Buscar (YouTube y la tele)

@Composable
fun TvSearch(onOpenPlayer: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Resolver.YtVideo>>(emptyList()) }
    var music by remember { mutableStateOf<dev.xito.player.features.YtMusic.Results?>(null) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val videos by MediaRepo.videos.collectAsState()
    val local = remember(query, videos) { if (query.length < 2) emptyList() else videos.filter { it.title.contains(query, true) }.take(20) }
    fun run() {
        if (query.isBlank()) return
        busy = true; failed = false; music = null
        val q = query.trim()
        scope.launch { music = runCatching { dev.xito.player.features.YtMusic.search(q) }.getOrNull() }
        scope.launch {
            results = runCatching { Resolver.ytSearch(context, q, 40) }.onFailure { failed = music == null }.getOrDefault(emptyList())
            busy = false
        }
    }
    Column(Modifier.fillMaxSize()) {
        TvHeader(I18n.L("Buscar"), I18n.L("YouTube, YouTube Music y los vídeos de esta tele"))
        Row(Modifier.padding(horizontal = 48.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.material3.OutlinedTextField(
                query, { query = it }, Modifier.width(620.dp), singleLine = true,
                placeholder = { androidx.compose.material3.Text(I18n.L("¿Qué quieres ver?")) },
                leadingIcon = { androidx.compose.material3.Icon(Icons.Rounded.Search, null) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { run() }),
            )
            Spacer(Modifier.width(16.dp))
            TvButton(I18n.L("Buscar"), Icons.Rounded.Search) { run() }
        }
        when {
            busy -> TvEmpty(I18n.L("Buscando…"))
            failed -> TvEmpty(I18n.L("No se pudo buscar. ¿Hay internet?"))
            results.isEmpty() && local.isEmpty() && music == null -> TvEmpty(I18n.L("Escribe algo y pulsa Buscar"))
            else -> LazyColumn(contentPadding = PaddingValues(bottom = 48.dp)) {
                item { TvRow(I18n.L("En esta tele"), local, { it.key }) { e -> TvCard(e.title, e.folder, e.art) { tvPlay(local, local.indexOf(e)); onOpenPlayer() } } }
                music?.let { m ->
                    val songs = m.tracks.filter { !it.video }.distinctBy { it.id }.take(20)
                    item { TvRow(I18n.L("YouTube Music: canciones"), songs, { "s" + it.id }) { t -> SongCard(t) { tvPlaySong(scope, t); onOpenPlayer() } } }
                    val cols = m.collections.distinctBy { it.browseId }.take(20)
                    item { TvRow(I18n.L("YouTube Music: artistas, álbumes y listas"), cols, { "c" + it.browseId }) { c -> CollectionCard(c) { TvNav.ytm.value = c } } }
                }
                item {
                    if (results.isNotEmpty()) TvTitle("YouTube")
                }
                items(results.chunked(4)) { row ->
                    Row(Modifier.padding(horizontal = 48.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                        row.forEach { v ->
                            TvCard(v.title, listOfNotNull(v.channel.ifBlank { null }, if (v.live) I18n.L("En directo") else v.durationSec.takeIf { it > 0 }?.let { formatTime(it * 1000) }).joinToString(" · "), v.thumb, width = 300.dp) {
                                val list = results.map { it.entry() }
                                tvPlay(list, results.indexOf(v)); onOpenPlayer()
                            }
                        }
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ TV en directo

@Composable
fun TvLive(onOpenPlayer: () -> Unit) {
    val context = LocalContext.current
    val channels by LiveTv.tv.collectAsState()
    val loading by LiveTv.loading.collectAsState()
    val favIds by LiveTv.favorites.collectAsState()
    LaunchedEffect(Unit) { LiveTv.loadFavorites(); runCatching { LiveTv.load(context) } }
    // Los canales que solo se ven en la app de su cadena no se pueden poner aquí.
    val usable = remember(channels) { channels.filter { it.app == null && it.urls.isNotEmpty() } }
    val groups = remember(usable) { usable.groupBy { it.group } }
    val favs = remember(usable, favIds) { usable.filter { it.id in favIds } }
    Column(Modifier.fillMaxSize()) {
        TvHeader(I18n.L("TV en directo"), I18n.L("Arriba y abajo cambian de canal mientras ves uno"))
        if (usable.isEmpty()) { TvEmpty(if (loading) I18n.L("Cargando canales…") else I18n.L("No se han podido cargar los canales")); return@Column }
        LazyColumn(contentPadding = PaddingValues(bottom = 48.dp)) {
            item {
                TvRow(I18n.L("Favoritos"), favs, { "f" + it.id }) { ch ->
                    TvCard(ch.name, ch.subtitle, ch.logo, width = 220.dp, fit = true, placeholder = Icons.Rounded.LiveTv) {
                        tvPlay(favs.map { LiveTv.entryFor(it) }, favs.indexOf(ch)); onOpenPlayer()
                    }
                }
            }
            groups.forEach { (group, list) ->
                item(key = group) {
                    TvRow(I18n.L(group), list, { it.id }) { ch ->
                        TvCard(ch.name, if (ch.geo) "ES" else null, ch.logo, width = 220.dp, fit = true, placeholder = Icons.Rounded.LiveTv) {
                            tvPlay(list.map { LiveTv.entryFor(it) }, list.indexOf(ch)); onOpenPlayer()
                        }
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ Vídeos (por carpetas)

@Composable
fun TvVideos(onOpenPlayer: () -> Unit) {
    val videos by MediaRepo.videos.collectAsState()
    val folders = remember(videos) { MediaRepo.folders(videos) }
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    val folder = folders.firstOrNull { it.path == open }
    BackHandler(folder != null) { open = null }
    // Al volver de una carpeta, la lista sigue por donde ibas (antes volvía arriba del todo).
    val gridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
    Column(Modifier.fillMaxSize()) {
        if (folder == null) {
            TvHeader(I18n.L("Vídeos"), I18n.L("{0} carpetas", folders.size))
            if (folders.isEmpty()) { TvEmpty(I18n.L("No hay vídeos en esta tele (ni en un USB conectado)")); return@Column }
            LazyVerticalGrid(GridCells.Adaptive(230.dp), state = gridState, contentPadding = PaddingValues(48.dp, 12.dp, 48.dp, 48.dp), horizontalArrangement = Arrangement.spacedBy(22.dp), verticalArrangement = Arrangement.spacedBy(22.dp)) {
                items(folders, key = { it.path }) { f ->
                    TvCard(f.name, I18n.L("{0} vídeos", f.items.size), f.items.firstOrNull()?.art, width = 280.dp, placeholder = Icons.Rounded.Folder) { open = f.path }
                }
            }
        } else {
            val items = remember(folder) { MediaRepo.sortFolder(folder.items, 0) }
            TvHeader(folder.name, I18n.L("{0} vídeos", items.size))
            LazyVerticalGrid(GridCells.Adaptive(230.dp), contentPadding = PaddingValues(48.dp, 12.dp, 48.dp, 48.dp), horizontalArrangement = Arrangement.spacedBy(22.dp), verticalArrangement = Arrangement.spacedBy(22.dp)) {
                items(items, key = { it.key }) { e ->
                    val p = Prefs.resumePosition(e.key)
                    TvCard(e.title, if (e.duration > 0) formatTime(e.duration) else null, e.art, width = 280.dp, progress = if (e.duration > 0 && p > 0) p / e.duration.toFloat() else 0f) {
                        tvPlay(items, items.indexOf(e)); onOpenPlayer()
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ Música (álbumes)

@Composable
fun TvMusic(onOpenPlayer: () -> Unit) {
    val audios by MediaRepo.audios.collectAsState()
    val albums = remember(audios) { MediaRepo.albums(audios) }
    var open by rememberSaveable { mutableStateOf<Long?>(null) }
    val album = albums.firstOrNull { it.id == open }
    BackHandler(album != null) { open = null }
    // Al volver de un álbum, la lista sigue por donde ibas (antes volvía arriba del todo).
    val gridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
    Column(Modifier.fillMaxSize()) {
        if (album == null) {
            TvHeader(I18n.L("Música"), I18n.L("{0} canciones", audios.size))
            if (audios.isEmpty()) { TvEmpty(I18n.L("No hay música en esta tele (ni en un USB conectado)")); return@Column }
            Row(Modifier.padding(horizontal = 48.dp, vertical = 6.dp)) {
                TvButton(I18n.L("Todo en aleatorio"), Icons.Rounded.Shuffle) { tvPlay(audios, 0, shuffle = true); onOpenPlayer() }
            }
            LazyVerticalGrid(GridCells.Adaptive(160.dp), state = gridState, contentPadding = PaddingValues(48.dp, 16.dp, 48.dp, 48.dp), horizontalArrangement = Arrangement.spacedBy(22.dp), verticalArrangement = Arrangement.spacedBy(22.dp)) {
                items(albums, key = { it.id }) { a ->
                    TvCard(a.name, a.artist, a.tracks.firstOrNull()?.art, width = 200.dp, ratio = 1f, placeholder = Icons.Rounded.Album) { open = a.id }
                }
            }
        } else {
            Row(Modifier.fillMaxSize().padding(48.dp)) {
                Column(Modifier.width(320.dp)) {
                    Box(Modifier.size(300.dp).clip(RoundedCornerShape(24.dp)).background(Color(0xFF1B2421)), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Album, null, Modifier.size(80.dp), tint = Color(0x55FFFFFF))
                        AsyncImage(album.tracks.firstOrNull()?.art, null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                    }
                    Text(album.name, Modifier.padding(top = 18.dp), style = MaterialTheme.typography.headlineSmall, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(album.artist, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(Modifier.padding(top = 18.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        TvButton(I18n.L("Reproducir"), Icons.Rounded.PlayArrow) { tvPlay(album.tracks, 0); onOpenPlayer() }
                        TvButton(I18n.L("Aleatorio"), Icons.Rounded.Shuffle) { tvPlay(album.tracks, 0, shuffle = true); onOpenPlayer() }
                    }
                }
                LazyColumn(Modifier.padding(start = 40.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(album.tracks, key = { it.key }) { t ->
                        ListItem(
                            selected = Player.state.collectAsState().value.current?.key == t.key,
                            onClick = { tvPlay(album.tracks, album.tracks.indexOf(t)); onOpenPlayer() },
                            headlineContent = { Text(t.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            supportingContent = { Text(t.artist, maxLines = 1) },
                            leadingContent = { Icon(Icons.Rounded.MusicNote, null) },
                            trailingContent = { Text(formatTime(t.duration)) },
                        )
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ Ajustes

@Composable
fun TvSettings() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by Prefs.settings.collectAsState()
    val update by Updater.state.collectAsState()
    var rename by remember { mutableStateOf(false) }
    var tick by remember { mutableStateOf(0) }
    val address by TvReceiver.address.collectAsState()
    @Suppress("UNUSED_EXPRESSION") tick
    Column(Modifier.fillMaxSize()) {
        TvHeader(I18n.L("Ajustes"))
        LazyColumn(Modifier.width(820.dp), contentPadding = PaddingValues(start = 48.dp, top = 8.dp, bottom = 48.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { TvGroup(I18n.L("Recibir del móvil")) }
            item {
                TvSetting(I18n.L("Nombre de esta tele"), TvReceiver.name + (address?.let { "  ·  $it" } ?: "")) { rename = true }
            }
            item {
                // Android no deja que una app se abra sola sin este permiso: sin él, lo que mandas suena pero no se ve
                // hasta que abres ZeroPlayer TV.
                var canOpen by remember { mutableStateOf(TvReceiver.canOpenItself()) }
                LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(1500); canOpen = TvReceiver.canOpenItself() } }
                TvSetting(
                    I18n.L("Abrirse sola al recibir del móvil"),
                    if (canOpen) I18n.L("Permitido") else I18n.L("Pulsa y activa «Mostrar sobre otras apps» para ZeroPlayer TV"),
                ) { openOverlaySettings(context) }
            }
            item {
                TvSwitch(I18n.L("Preguntar antes de aceptar un móvil nuevo"), I18n.L("Recomendado: así nadie más de la wifi puede enviarte cosas"), TvReceiver.askNew) { TvReceiver.askNew = it; tick++ }
            }
            item {
                TvSwitch(I18n.L("Recibir aunque la app esté cerrada"), I18n.L("Se queda lista al encender la tele"), TvReceiver.always) {
                    TvReceiver.always = it; tick++
                    if (it) TvReceiverService.start(context) else TvReceiverService.stop(context)
                }
            }
            item {
                val names = TvReceiver.trustedNames()
                TvSetting(I18n.L("Olvidar los móviles aceptados"), if (names.isEmpty()) I18n.L("Ninguno") else names.joinToString(", ")) { TvReceiver.forgetAll(); tick++ }
            }
            item { TvGroup(I18n.L("Reproducción")) }
            item {
                val sizes = listOf("Pequeños", "Normales", "Grandes", "Enormes")
                TvSetting(I18n.L("Tamaño de los subtítulos"), I18n.L(sizes.getOrElse(settings.subSize) { "Normales" })) {
                    Prefs.update { it.copy(subSize = (it.subSize + 1) % 4) }; Player.applyEngineSettings()
                }
            }
            item {
                val langs = listOf("Automático", "En español", "En inglés")
                TvSetting(I18n.L("Idioma preferido de audio y subtítulos"), I18n.L(langs.getOrElse(settings.language) { "Automático" })) {
                    Prefs.update { it.copy(language = (it.language + 1) % 3) }; Player.applyEngineSettings()
                }
            }
            item {
                // Carátula que late con la música (Android pide el micrófono para «oír» lo que suena; no se graba nada).
                val beat by TvBeat.enabled.collectAsState()
                val askMic = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { ok -> TvBeat.set(ok) }
                TvSwitch(I18n.L("Carátula al ritmo de la música"), I18n.L("Da un pequeño salto con cada golpe. Pide el permiso de micrófono solo para oír lo que suena en ZeroPlayer"), beat) { v ->
                    if (!v) TvBeat.set(false)
                    else if (androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED) TvBeat.set(true)
                    else askMic.launch(android.Manifest.permission.RECORD_AUDIO)
                }
            }
            item {
                TvSwitch(I18n.L("Saltar patrocinios en YouTube (SponsorBlock)"), I18n.L("Usa datos de SponsorBlock: sponsor.ajay.app"), settings.sponsorBlock) { v -> Prefs.update { it.copy(sponsorBlock = v) } }
            }
            item { TvGroup(I18n.L("Acerca de")) }
            item {
                val status = when (val u = update) {
                    is Updater.State.Available -> I18n.L("Versión nueva: {0}", u.version)
                    is Updater.State.Downloading -> I18n.L("Descargando… {0} %", (u.progress * 100).toInt())
                    is Updater.State.Ready -> I18n.L("Lista para instalar")
                    is Updater.State.UpToDate -> I18n.L("Está al día")
                    is Updater.State.Failed -> I18n.L("No se pudo comprobar")
                    else -> I18n.L("Buscar actualizaciones")
                }
                TvSetting("ZeroPlayer TV ${BuildConfig.VERSION_NAME}", status) {
                    when (val u = update) {
                        is Updater.State.Available -> Updater.startDownload(context)
                        is Updater.State.Ready -> if (Updater.canInstall(context)) Updater.install(context, u.file) else Updater.askInstallPermission(context)
                        else -> scope.launch { Updater.check(manual = true, context = context) }
                    }
                }
            }
            item { TvSetting(I18n.L("Código abierto (GPL-3.0)"), "github.com/Xito-Development/ZeroPlayer") {} }
            item {
                androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(dev.xito.player.R.drawable.firework_logo_dark), "firework Innovations",
                    Modifier.padding(top = 14.dp, start = 12.dp).height(48.dp))
            }
        }
    }
    if (rename) TvRenameDialog({ rename = false }) { TvReceiver.rename(it); rename = false; tick++ }
}

@Composable
private fun TvGroup(text: String) = Text(text, Modifier.padding(top = 18.dp, bottom = 4.dp), style = MaterialTheme.typography.labelLarge, color = TvGreen)

@Composable
private fun TvSetting(title: String, value: String?, onClick: () -> Unit) {
    ListItem(
        selected = false, onClick = onClick,
        headlineContent = { Text(title) },
        supportingContent = value?.let { { Text(it, maxLines = 2, overflow = TextOverflow.Ellipsis) } },
    )
}

@Composable
private fun TvSwitch(title: String, hint: String?, on: Boolean, onChange: (Boolean) -> Unit) {
    ListItem(
        selected = false, onClick = { onChange(!on) },
        headlineContent = { Text(title) },
        supportingContent = hint?.let { { Text(it) } },
        trailingContent = { Switch(checked = on, onCheckedChange = null) },
    )
}

@Composable
private fun TvRenameDialog(onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by remember { mutableStateOf(TvReceiver.name) }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { androidx.compose.material3.Text(I18n.L("Nombre de esta tele")) },
        text = {
            androidx.compose.material3.OutlinedTextField(text, { text = it.take(40) }, singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { if (text.isNotBlank()) onSave(text) }))
        },
        confirmButton = { androidx.compose.material3.TextButton(onClick = { if (text.isNotBlank()) onSave(text) }) { androidx.compose.material3.Text(I18n.L("Guardar")) } },
        dismissButton = { androidx.compose.material3.TextButton(onClick = onDismiss) { androidx.compose.material3.Text(I18n.L("Cancelar")) } },
    )
}

@Suppress("unused") private fun entryKey(e: MediaEntry) = e.key

/** Abre el permiso de «mostrar sobre otras apps» (o, si la tele no lo tiene, la ficha de la app). */
fun openOverlaySettings(context: android.content.Context) {
    val pkg = android.net.Uri.parse("package:" + context.packageName)
    val tries = listOf(
        android.content.Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, pkg),
        android.content.Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION),
        android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg),
    )
    for (i in tries) if (runCatching { context.startActivity(i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) return
}
