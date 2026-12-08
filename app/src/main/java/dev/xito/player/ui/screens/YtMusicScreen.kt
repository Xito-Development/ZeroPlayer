package dev.xito.player.ui.screens

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Login
import androidx.compose.material.icons.rounded.Logout
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.blur
import kotlinx.coroutines.flow.first
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.ThumbDown
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Swipe
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.xito.player.data.I18n
import dev.xito.player.features.MusicLists
import dev.xito.player.features.Resolver
import dev.xito.player.features.YtMusic
import dev.xito.player.playback.Player
import dev.xito.player.ui.components.Artwork
import dev.xito.player.ui.components.ExpressiveIconButton
import dev.xito.player.ui.components.ExpressiveTextButton
import dev.xito.player.ui.components.Gap
import dev.xito.player.ui.components.LoadingBlob
import dev.xito.player.ui.components.LocalActions
import dev.xito.player.ui.components.MenuRow
import dev.xito.player.ui.components.PillTabs
import dev.xito.player.ui.components.XitoSheet
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Qué se ve dentro de la pantalla: un álbum, una lista, un artista o una lista guardada. */
private sealed interface Open {
    data class Remote(val c: YtMusic.Collection) : Open
    data object Liked : Open
    data object Flow : Open
    data object Stats : Open
    data class Local(val id: String) : Open
    data class Feed(val nav: YtMusic.Nav) : Open
}

/** Lo ya cargado en esta sesión: al volver atrás se ve al momento y por donde ibas (sin cargarlo otra vez). */
private object YtmMem {
    var home: List<YtMusic.Shelf>? = null
    var homeAt = 0L
    var explore: List<YtMusic.Shelf>? = null
    var exploreAt = 0L
    val feeds = java.util.concurrent.ConcurrentHashMap<YtMusic.Nav, Pair<String, List<YtMusic.Shelf>>>()
    val pages = java.util.concurrent.ConcurrentHashMap<String, Pair<YtMusic.Page, List<YtMusic.Collection>>>()
    val songs = java.util.concurrent.ConcurrentHashMap<String, List<YtMusic.Track>>()
    fun fresh(at: Long) = System.currentTimeMillis() - at < 20 * 60_000
}

/** Reproduce una canción y pone detrás su radio (canciones parecidas). */
private fun playWithRadio(scope: kotlinx.coroutines.CoroutineScope, t: YtMusic.Track) {
    Player.playQueue(listOf(t.entry()), 0)
    scope.launch {
        val b = dev.xito.player.features.QueueBrain
        val radio = runCatching { YtMusic.radio(t.id) }.getOrDefault(emptyList()).filter { it.id != t.id }
        val more = b.radioBatch(listOf(radio), knownIds = setOf(t.id), knownKeys = setOf(b.songKey(t.title, t.artists)),
            recentIds = dev.xito.player.features.MusicHistory.recent(40).mapTo(HashSet()) { it.id }, lastArtists = listOf(b.mainArtist(t.artists)), limit = 25,
            seedTexts = listOf(t.title + " " + t.artists), seedArtists = setOf(b.mainArtist(t.artists)))
        if (Player.state.value.current?.remoteId == t.id) Player.appendQueue(more.map { it.entry() })
    }
}

private fun playList(tracks: List<YtMusic.Track>, index: Int, shuffle: Boolean = false) {
    if (tracks.isEmpty()) return
    val entries = tracks.map { it.entry() }
    if (shuffle) Player.playShuffled(entries) else Player.playQueue(entries, index)
}

@Composable
fun YtMusicScreen(bottomPad: Dp, onExit: () -> Unit) {
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    var query by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf<YtMusic.Results?>(null) }
    var filter by remember { mutableStateOf<String?>(null) }
    var suggestions by remember { mutableStateOf<List<String>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var tab by rememberSaveable { mutableStateOf(0) }
    // Lo que has ido abriendo, en orden (búsqueda → artista → álbum…): «Atrás» vuelve al anterior, donde estabas,
    // y no al principio. Cada página guarda por dónde ibas bajando.
    val stack = remember { androidx.compose.runtime.mutableStateListOf<Pair<Int, Open>>() }
    var nextId by rememberSaveable { mutableStateOf(1) }
    val holder = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    fun push(o: Open) { stack.add(nextId to o); nextId++ }
    fun pop() { if (stack.isNotEmpty()) holder.removeState("o" + stack.removeAt(stack.lastIndex).first) }
    // "Ir al artista / álbum" desde el reproductor o un menú.
    val navMusic by dev.xito.player.features.YtNav.music.collectAsState()
    LaunchedEffect(navMusic) { navMusic?.let { push(Open.Remote(it)); dev.xito.player.features.YtNav.music.value = null } }
    var menuFor by remember { mutableStateOf<Pair<YtMusic.Track, String?>?>(null) }
    var login by remember { mutableStateOf(false) }
    var importing by remember { mutableStateOf(false) }
    val state by Player.state.collectAsState()

    BackHandler {
        when {
            stack.isNotEmpty() -> pop()
            results != null -> { results = null; error = null; filter = null }
            else -> onExit()
        }
    }

    fun search(q: String = query, params: String? = null) {
        val text = q.trim()
        if (text.isEmpty()) return
        focus.clearFocus(); suggestions = emptyList(); query = text
        // Un enlace de lista (Spotify, YouTube Music, YouTube): se ofrece clonarlo.
        if (text.startsWith("http") && MusicLists.canImport(text)) { importing = true; return }
        loading = true; error = null; filter = params
        scope.launch {
            runCatching { YtMusic.search(text, params) }
                .onSuccess { results = it }
                .onFailure { error = I18n.L("No se pudo buscar: {0}", it.message ?: I18n.L("sin conexión")) }
            loading = false
        }
    }

    // Sugerencias mientras escribes.
    LaunchedEffect(query) {
        if (query.length < 2 || results != null) return@LaunchedEffect
        delay(250)
        suggestions = if (query.startsWith("http")) emptyList() else YtMusic.suggestions(query)
    }

    @Composable
    fun MainList() {
        LazyColumn(Modifier.fillMaxSize(), state = androidx.compose.foundation.lazy.rememberLazyListState(), contentPadding = PaddingValues(bottom = bottomPad + 16.dp)) {
            item {
                Row(Modifier.statusBarsPadding().padding(start = 4.dp, end = 16.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onExit) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, I18n.L("Atrás")) }
                    Box(Modifier.size(30.dp).clip(CircleShape).background(Color(0xFFFF0033)), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.PlayArrow, null, Modifier.size(20.dp), tint = Color.White)
                    }
                    Text("  YouTube Music", style = MaterialTheme.typography.headlineMedium, maxLines = 1)
                }
            }
            item {
                OutlinedTextField(
                    query, { query = it; if (it.isBlank()) { results = null; suggestions = emptyList() } },
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    placeholder = { Text(I18n.L("Canciones, artistas o un enlace de lista")) },
                    leadingIcon = { Icon(Icons.Rounded.Search, null) },
                    trailingIcon = { if (query.isNotEmpty()) IconButton({ query = ""; results = null; error = null; suggestions = emptyList() }) { Icon(Icons.Rounded.Close, I18n.L("Borrar")) } },
                    singleLine = true, shape = RoundedCornerShape(50),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { search() }),
                )
            }
            if (suggestions.isNotEmpty() && results == null && !loading) {
                items(suggestions) { s ->
                    Row(Modifier.fillMaxWidth().clickable { search(s) }.padding(horizontal = 28.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Search, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(s, Modifier.padding(start = 14.dp), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            if (loading) item { Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) { LoadingBlob() } }
            error?.let { e -> item { Text(e, Modifier.padding(24.dp), color = MaterialTheme.colorScheme.error) } }
            val r = results
            if (r != null && !loading) {
                if (r.filters.isNotEmpty()) item {
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(r.filters) { (name, params) ->
                            FilterChip(filter == params, { search(query, if (filter == params) null else params) }, label = { Text(name) })
                        }
                    }
                }
                if (r.collections.isNotEmpty()) {
                    items(r.collections.take(if (filter == null) 4 else 40), key = { "c" + it.browseId }) { c -> CollectionRow(c) { push(Open.Remote(c)) } }
                }
                itemsIndexed(r.tracks, key = { _, t -> "t" + t.id }) { _, t ->
                    TrackRow(t, state.current?.remoteId == t.id, state.playing, { menuFor = t to null }) { playWithRadio(scope, t) }
                }
                if (r.tracks.isEmpty() && r.collections.isEmpty()) item { Text(I18n.L("Sin resultados"), Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                return@LazyColumn
            }
            if (loading || suggestions.isNotEmpty()) return@LazyColumn
            item { PillTabs(listOf(I18n.L("Inicio"), I18n.L("Explorar"), I18n.L("Biblioteca"), I18n.L("Tus listas")), tab, { tab = it }, Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
            when (tab) {
                0 -> item { HomeFeed(onPlay = { playWithRadio(scope, it) }, onOpen = { push(it) }, onFlow = { push(Open.Flow) }, onStats = { push(Open.Stats) }) }
                1 -> item { ExploreFeed(onPlay = { playWithRadio(scope, it) }, onOpen = { push(it) }) }
                2 -> item { LibraryPane(onLogin = { login = true }, onOpen = { push(it) }) }
                else -> item { LocalListsPane(onImport = { importing = true }, onOpen = { push(Open.Local(it)) }) }
            }
        }
    }

    AnimatedContent(stack.lastOrNull(), transitionSpec = {
        val fwd = (targetState?.first ?: 0) > (initialState?.first ?: 0)
        (slideInHorizontally { if (fwd) it / 5 else -it / 5 } + fadeIn()) togetherWith (slideOutHorizontally { if (fwd) -it / 5 else it / 5 } + fadeOut())
    }, label = "ytmOpen") { top ->
      holder.SaveableStateProvider(top?.let { "o" + it.first } ?: "main") {
        val o = top?.second
        when {
            o == Open.Flow -> FlowPage(bottomPad, onBack = { pop() }, onMenu = { t -> menuFor = t to null })
            o == Open.Stats -> StatsPage(bottomPad, onBack = { pop() }, onPlayList = { list, i, shuffle -> playList(list, i, shuffle) })
            o is Open.Feed -> FeedPage(o.nav, bottomPad, onBack = { pop() }, onPlay = { playWithRadio(scope, it) }, onOpen = { push(it) })
            o != null -> PageView(o, bottomPad, onBack = { pop() }, onMenu = { t, listId -> menuFor = t to listId }, onOpen = { push(it) })
            else -> MainList()
        }
      }
    }

    menuFor?.let { (t, listId) -> TrackMenu(t, listId) { menuFor = null } }
    if (login) LoginDialog { login = false }
    if (importing) ImportSheet(initial = query.takeIf { it.startsWith("http") }.orEmpty()) { importing = false; if (query.startsWith("http")) query = "" }
}

@Composable
private fun TrackRow(t: YtMusic.Track, current: Boolean, playing: Boolean, onMore: () -> Unit, onClick: () -> Unit) {
    val e = remember(t) { t.entry() }
    SongRow(e, current, playing, Modifier.padding(horizontal = 16.dp, vertical = 3.dp), onMore = onMore, onClick = onClick)
}

@Composable
private fun CollectionRow(c: YtMusic.Collection, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).clip(RoundedCornerShape(22.dp)).background(MaterialTheme.colorScheme.surfaceContainerLow).clickable(onClick = onClick).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Artwork(c.thumb, Modifier.size(56.dp), if (c.kind == YtMusic.Kind.ARTIST) CircleShape else RoundedCornerShape(14.dp), iconSize = 24.dp)
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(c.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(c.subtitle.ifBlank { kindName(c.kind) }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(when (c.kind) { YtMusic.Kind.ARTIST -> Icons.Rounded.Person; YtMusic.Kind.ALBUM -> Icons.Rounded.Album; else -> Icons.AutoMirrored.Rounded.QueueMusic }, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Gap(w = 6.dp)
    }
}

private fun kindName(k: YtMusic.Kind) = when (k) { YtMusic.Kind.ALBUM -> I18n.L("Álbum"); YtMusic.Kind.ARTIST -> I18n.L("Artista"); else -> I18n.L("Lista") }

/** Inicio: "Para ti" (hecho con lo que escuchas) y las estanterías de YouTube Music ("Selección rápida", "Mezclas"…). */
@Composable
private fun HomeFeed(onPlay: (YtMusic.Track) -> Unit, onOpen: (Open) -> Unit, onFlow: () -> Unit = {}, onStats: () -> Unit = {}) {
    var shelves by remember { mutableStateOf(YtmMem.home?.takeIf { YtmMem.fresh(YtmMem.homeAt) }) }
    var failed by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { if (shelves == null) runCatching { YtMusic.home() }.onSuccess { shelves = it; YtmMem.home = it; YtmMem.homeAt = System.currentTimeMillis() }.onFailure { failed = it.message } }
    Column {
        FlowCard(onFlow)
        val history by dev.xito.player.features.MusicHistory.items.collectAsState()
        if (history.isNotEmpty()) StatsCard(onStats)
        ForYou(onPlay)
        val list = shelves
        if (list == null) {
            if (failed != null) Text(I18n.L("No se pudo cargar el inicio de YouTube Music"), Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            else Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) { LoadingBlob() }
            return@Column
        }
        Shelves(list, onPlay, onOpen)
        if (list.isEmpty()) Text(I18n.L("YouTube Music no ha devuelto nada para tu zona. Prueba a buscar."), Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** "Tu mezcla" y "Escuchado hace poco", con lo que escuchas en ZeroPlayer (aunque no entres con tu cuenta). */
@Composable
private fun ForYou(onPlay: (YtMusic.Track) -> Unit) {
    val history by dev.xito.player.features.MusicHistory.items.collectAsState()
    if (history.isEmpty()) return
    val scope = rememberCoroutineScope()
    var mixing by remember { mutableStateOf(false) }
    val recent = remember(history) { dev.xito.player.features.MusicHistory.recent(20) }
    Text(I18n.L("Para ti"), Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 10.dp), style = MaterialTheme.typography.titleLarge)
    Row(
        Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(28.dp))
            .background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.tertiary)))
            .clickable {
                if (mixing) return@clickable
                mixing = true
                scope.launch {
                    val mix = runCatching { dev.xito.player.features.MusicHistory.mix() }.getOrDefault(emptyList())
                    mixing = false
                    if (mix.isEmpty()) Player.notices.tryEmit(I18n.L("No se pudo hacer la mezcla ahora (¿sin conexión?)")) else playList(mix, 0)
                }
            }.padding(18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(64.dp)) {
            recent.take(3).forEachIndexed { i, t ->
                Artwork(t.thumb ?: t.entry().thumb, Modifier.padding(start = (i * 10).dp, top = (i * 6).dp).size(44.dp), RoundedCornerShape(12.dp), iconSize = 18.dp)
            }
        }
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(I18n.L("Tu mezcla"), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onPrimary)
            Text(if (mixing) I18n.L("Preparando canciones para ti…") else I18n.L("Canciones nuevas parecidas a lo que más escuchas, mezcladas con tus favoritas"),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f), maxLines = 2)
        }
        if (mixing) LoadingBlob(size = 36.dp)
        else Box(Modifier.size(48.dp).clip(CircleShape).background(MaterialTheme.colorScheme.onPrimary), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.PlayArrow, I18n.L("Reproducir"), tint = MaterialTheme.colorScheme.primary)
        }
    }
    Text(I18n.L("Escuchado hace poco"), Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 10.dp), style = MaterialTheme.typography.titleLarge)
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(recent, key = { "h" + it.id }) { t -> ShelfCard(t.thumb ?: t.entry().thumb, t.title, t.artists, round = false) { onPlay(t) } }
    }
    // Olvidadas favoritas: las que ponías mucho y hace semanas que no suenan.
    val forgotten = remember(history) { dev.xito.player.features.MusicHistory.forgotten(15) }
    if (forgotten.size >= 3) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 18.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(I18n.L("Olvidadas favoritas"), style = MaterialTheme.typography.titleLarge)
                Text(I18n.L("Las ponías mucho y hace tiempo que no suenan"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton({ playList(forgotten, 0, shuffle = true) }) { Icon(Icons.Rounded.PlayArrow, I18n.L("Reproducir")) }
        }
        LazyRow(Modifier.padding(top = 6.dp), contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(forgotten, key = { "f" + it.id }) { t -> ShelfCard(t.thumb ?: t.entry().thumb, t.title, t.artists, round = false) { playList(forgotten, forgotten.indexOf(t)) } }
        }
    }
}

/** Explorar: Novedades, Listas de éxitos, Estados de ánimo y géneros, Pódcasts… */
@Composable
private fun ExploreFeed(onPlay: (YtMusic.Track) -> Unit, onOpen: (Open) -> Unit) {
    var shelves by remember { mutableStateOf(YtmMem.explore?.takeIf { YtmMem.fresh(YtmMem.exploreAt) }) }
    var failed by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { if (shelves == null) runCatching { YtMusic.explore() }.onSuccess { shelves = it; YtmMem.explore = it; YtmMem.exploreAt = System.currentTimeMillis() }.onFailure { failed = it.message } }
    val list = shelves
    if (list == null) {
        if (failed != null) Text(I18n.L("No se pudo cargar Explorar"), Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        else Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) { LoadingBlob() }
        return
    }
    Column {
        // Accesos fijos, por si YouTube Music no los manda en tu zona.
        val fixed = listOf(
            YtMusic.Nav(I18n.L("Novedades"), "FEmusic_new_releases"),
            YtMusic.Nav(I18n.L("Listas de éxitos"), "FEmusic_charts"),
        )
        val sent = list.flatMap { it.buttons }.filter { it.browseId != "FEmusic_moods_and_genres_category" || it.params != null }
        val top = (sent.filter { it.params == null || it.browseId == "FEmusic_charts" } + fixed).distinctBy { it.browseId }
        var listen by remember { mutableStateOf(false) }
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(22.dp))
                .background(MaterialTheme.colorScheme.secondaryContainer).clickable { listen = true }.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.GraphicEq, null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
            Column(Modifier.weight(1f).padding(start = 14.dp)) {
                Text(I18n.L("¿Qué suena?"), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
                Text(I18n.L("Reconoce la canción que suena cerca y ponla"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f))
            }
        }
        if (listen) WhatsPlayingDialog { listen = false }
        NavButtons(top, big = true) { onOpen(openNav(it)) }
        Shelves(list.map { sh -> sh.copy(buttons = sh.buttons.filter { b -> top.none { it.browseId == b.browseId } }) }, onPlay, onOpen)
    }
}

/** Una página de estanterías (abierta desde Explorar o desde "Ver todo"). */
@Composable
private fun FeedPage(nav: YtMusic.Nav, bottomPad: Dp, onBack: () -> Unit, onPlay: (YtMusic.Track) -> Unit, onOpen: (Open) -> Unit) {
    var data by remember(nav) { mutableStateOf(YtmMem.feeds[nav]) }
    var failed by remember(nav) { mutableStateOf<String?>(null) }
    LaunchedEffect(nav) { if (data == null) runCatching { YtMusic.feed(nav) }.onSuccess { data = it; YtmMem.feeds[nav] = it }.onFailure { failed = it.message } }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = bottomPad + 16.dp)) {
        item {
            Row(Modifier.statusBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                ExpressiveIconButton(Icons.AutoMirrored.Rounded.ArrowBack, onBack, description = I18n.L("Atrás"))
                Text(data?.first ?: nav.title, Modifier.padding(start = 14.dp), style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        val d = data
        when {
            d != null -> item {
                Shelves(d.second, onPlay, onOpen)
                if (d.second.isEmpty()) Text(I18n.L("Aquí no hay nada en tu zona"), Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            failed != null -> item { Text(I18n.L("No se pudo cargar: {0}", failed.orEmpty()), Modifier.padding(24.dp), color = MaterialTheme.colorScheme.error) }
            else -> item { Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) { LoadingBlob() } }
        }
    }
}

/** Un enlace de YouTube Music: las listas y artistas se abren en su pantalla; lo demás, como página de estanterías. */
private fun openNav(n: YtMusic.Nav): Open = when {
    n.browseId.startsWith("VL") || n.browseId.startsWith("MPRE") -> Open.Remote(YtMusic.Collection(n.browseId, n.title, "", null, YtMusic.Kind.PLAYLIST))
    n.browseId.startsWith("UC") -> Open.Remote(YtMusic.Collection(n.browseId, n.title, "", null, YtMusic.Kind.ARTIST))
    else -> Open.Feed(n)
}

/** Botones de colores (géneros, estados de ánimo, secciones). */
@Composable
private fun NavButtons(buttons: List<YtMusic.Nav>, big: Boolean = false, onClick: (YtMusic.Nav) -> Unit) {
    if (buttons.isEmpty()) return
    androidx.compose.foundation.layout.FlowRow(
        Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), maxItemsInEachRow = if (big) 2 else 3,
    ) {
        buttons.forEach { b ->
            val stripe = b.color?.let { Color(it.toInt() or 0xFF000000.toInt()) } ?: MaterialTheme.colorScheme.primary
            Row(
                Modifier.weight(1f).height(if (big) 64.dp else 52.dp).clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh).clickable { onClick(b) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.width(6.dp).fillMaxHeight().background(stripe))
                Text(b.title, Modifier.padding(horizontal = 12.dp), style = if (big) MaterialTheme.typography.titleSmall else MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun Shelves(list: List<YtMusic.Shelf>, onPlay: (YtMusic.Track) -> Unit, onOpen: (Open) -> Unit) {
    Column {
        list.forEach { sh ->
            if (sh.title.isNotBlank()) Row(Modifier.padding(start = 20.dp, end = 12.dp, top = 18.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(sh.title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                sh.more?.let { m -> androidx.compose.material3.TextButton({ onOpen(openNav(m.copy(title = sh.title))) }) { Text(I18n.L("Ver todo")) } }
            }
            NavButtons(sh.buttons) { onOpen(openNav(it)) }
            if (sh.tracks.isNotEmpty() || sh.collections.isNotEmpty()) LazyRow(Modifier.padding(top = 4.dp), contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(sh.tracks, key = { "t" + it.id }) { t -> ShelfCard(t.thumb ?: t.entry().thumb, t.title, t.artists, round = false) { onPlay(t) } }
                items(sh.collections, key = { "c" + it.browseId }) { c -> ShelfCard(c.thumb, c.title, c.subtitle, round = c.kind == YtMusic.Kind.ARTIST) { onOpen(Open.Remote(c)) } }
            }
        }
    }
}

@Composable
private fun ShelfCard(art: Any?, title: String, subtitle: String, round: Boolean, onClick: () -> Unit) {
    Column(Modifier.width(148.dp).clip(RoundedCornerShape(20.dp)).clickable(onClick = onClick).padding(bottom = 6.dp)) {
        Artwork(art, Modifier.size(148.dp), if (round) CircleShape else RoundedCornerShape(20.dp), iconSize = 40.dp)
        Text(title, Modifier.padding(top = 8.dp, start = 4.dp, end = 4.dp), style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(subtitle, Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Biblioteca de tu cuenta de YouTube Music. */
@Composable
private fun LibraryPane(onLogin: () -> Unit, onOpen: (Open) -> Unit) {
    val scope = rememberCoroutineScope()
    var signed by remember { mutableStateOf(YtMusic.signedIn) }
    var lists by remember { mutableStateOf<List<YtMusic.Collection>?>(null) }
    var albums by remember { mutableStateOf<List<YtMusic.Collection>>(emptyList()) }
    var artists by remember { mutableStateOf<List<YtMusic.Collection>>(emptyList()) }
    var history by remember { mutableStateOf<List<YtMusic.Track>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var syncing by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(signed) {
        if (!signed) return@LaunchedEffect
        launch { runCatching { YtMusic.libraryAlbums() }.onSuccess { albums = it } }
        launch { runCatching { YtMusic.libraryArtists() }.onSuccess { artists = it } }
        launch { runCatching { YtMusic.accountHistory() }.onSuccess { history = it } }
        runCatching { YtMusic.libraryPlaylists() }.onSuccess { lists = it; error = null }.onFailure { error = it.message }
    }
    // Al volver de la pantalla de entrar.
    LaunchedEffect(Unit) { while (true) { delay(1000); if (YtMusic.signedIn != signed) signed = YtMusic.signedIn } }
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!signed) {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(MaterialTheme.colorScheme.primaryContainer).padding(20.dp)) {
                Text(I18n.L("Conecta tu cuenta de YouTube Music"), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
                Gap(6.dp)
                Text(I18n.L("Verás tus listas, álbumes, artistas, lo que te gusta y lo último que has escuchado, el inicio hecho para ti, también en el Web Player, y podrás importarlo todo a ZeroPlayer. La sesión se guarda solo en este móvil."),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f))
                Gap(14.dp)
                ExpressiveTextButton(I18n.L("Entrar con Google"), Icons.Rounded.Login, onLogin, Modifier.fillMaxWidth())
            }
            return@Column
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Person, null, tint = MaterialTheme.colorScheme.primary)
            Text(YtMusic.accountName ?: I18n.L("Tu cuenta"), Modifier.weight(1f).padding(start = 10.dp), style = MaterialTheme.typography.titleMedium)
            IconButton({ YtMusic.signOut(); CookieManager.getInstance().removeAllCookies(null); android.webkit.WebStorage.getInstance().deleteAllData(); signed = false; lists = null }) { Icon(Icons.Rounded.Logout, I18n.L("Cerrar sesión")) }
        }
        MenuRow(Icons.Rounded.Favorite, I18n.L("Canciones que te gustan")) { onOpen(Open.Liked) }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        val l = lists
        if (l == null && error == null) Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { LoadingBlob(size = 40.dp) }
        // Lo último que has escuchado en YouTube Music (en cualquier dispositivo).
        if (history.isNotEmpty()) {
            Text(I18n.L("Escuchado en YouTube Music"), Modifier.padding(top = 10.dp), style = MaterialTheme.typography.titleMedium)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(history, key = { "yh" + it.id }) { t -> ShelfCard(t.thumb ?: t.entry().thumb, t.title, t.artists, round = false) { playList(history, history.indexOf(t)) } }
            }
        }
        if (albums.isNotEmpty()) {
            Text(I18n.L("Tus álbumes"), Modifier.padding(top = 10.dp), style = MaterialTheme.typography.titleMedium)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(albums, key = { "ya" + it.browseId }) { c -> ShelfCard(c.thumb, c.title, c.subtitle, round = false) { onOpen(Open.Remote(c)) } }
            }
        }
        if (artists.isNotEmpty()) {
            Text(I18n.L("Tus artistas"), Modifier.padding(top = 10.dp), style = MaterialTheme.typography.titleMedium)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(artists, key = { "yr" + it.browseId }) { c -> ShelfCard(c.thumb, c.title, c.subtitle, round = true) { onOpen(Open.Remote(c)) } }
            }
        }
        if (!l.isNullOrEmpty()) Text(I18n.L("Tus listas"), Modifier.padding(top = 10.dp), style = MaterialTheme.typography.titleMedium)
        l?.forEach { c -> CollectionRow(c) { onOpen(Open.Remote(c)) } }
        if (!l.isNullOrEmpty() || albums.isNotEmpty()) {
            // Importar todo: tus listas, tus álbumes y las que te gustan, como listas de ZeroPlayer.
            ExpressiveTextButton(syncing ?: I18n.L("Importar todo a ZeroPlayer"), Icons.Rounded.Sync, {
                if (syncing != null) return@ExpressiveTextButton
                scope.launch {
                    val have = MusicLists.lists.value.map { it.name }.toSet()
                    val all = listOf(YtMusic.Collection("VLLM", I18n.L("Canciones que te gustan"), "", null, YtMusic.Kind.PLAYLIST)) + l.orEmpty() + albums
                    all.forEachIndexed { i, c ->
                        syncing = "${i + 1}/${all.size} · ${c.title}"
                        if (c.title !in have) runCatching { YtMusic.page(c.browseId) }.getOrNull()?.let { p -> if (p.tracks.isNotEmpty()) MusicLists.add(c.title, "ytmusic", p.thumb ?: c.thumb, p.tracks, MusicLists.ytmUrl(c.browseId)) }
                    }
                    syncing = null
                    Player.notices.tryEmit(I18n.L("Importado: {0} listas y álbumes", all.size))
                }
            }, Modifier.fillMaxWidth(), primary = false)
        }
    }
}

/** Listas guardadas en el móvil (clonadas o hechas por ti). */
@Composable
private fun LocalListsPane(onImport: () -> Unit, onOpen: (String) -> Unit) {
    val lists by MusicLists.lists.collectAsState()
    val progress by MusicLists.importing.collectAsState()
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ExpressiveTextButton(I18n.L("Clonar una lista de Spotify o YouTube Music"), Icons.AutoMirrored.Rounded.PlaylistAdd, onImport, Modifier.fillMaxWidth())
        // Sincronizar todas de un toque (como el "Fast Sync" de Echo Music).
        if (lists.any { it.url != null } && progress == null) {
            val scope = rememberCoroutineScope()
            ExpressiveTextButton(I18n.L("Sincronizar las clonadas"), Icons.Rounded.Sync, {
                scope.launch {
                    val n = MusicLists.syncAll()
                    Player.notices.tryEmit(if (n > 0) I18n.L("{0} canciones nuevas", n.toString()) else I18n.L("Tus listas ya estaban al día"))
                }
            }, Modifier.fillMaxWidth(), primary = false)
        }
        progress?.let { p -> ImportProgress(p) }
        if (lists.isEmpty() && progress == null) Text(I18n.L("Aún no tienes listas. Pega el enlace de una lista de Spotify, YouTube Music o YouTube para clonarla, o añade canciones desde el menú ⋮."),
            Modifier.padding(8.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        lists.forEach { l ->
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(MaterialTheme.colorScheme.surfaceContainerLow).clickable { onOpen(l.id) }.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Artwork(l.thumb, Modifier.size(56.dp), RoundedCornerShape(14.dp), iconSize = 24.dp)
                Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                    Text(l.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${l.tracks.size} ${I18n.L("canciones")} · ${sourceName(l.source)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

private fun sourceName(s: String) = when (s) { "spotify" -> "Spotify"; "ytmusic" -> "YouTube Music"; "youtube" -> "YouTube"; else -> I18n.L("Tuya") }

@Composable
private fun ImportProgress(p: MusicLists.Progress) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(MaterialTheme.colorScheme.secondaryContainer).padding(16.dp)) {
        Text(if (p.total > 0) I18n.L("Clonando «{0}»: {1} de {2}", p.name, p.done.toString(), p.total.toString()) else p.name,
            style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
        Gap(10.dp)
        if (p.total > 0) LinearProgressIndicator({ p.done / p.total.toFloat() }, Modifier.fillMaxWidth().height(6.dp).clip(CircleShape))
        else LinearProgressIndicator(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape))
    }
}

/** Álbum, lista, artista, "Me gusta" o lista guardada. */
@Composable
private fun PageView(o: Open, bottomPad: Dp, onBack: () -> Unit, onMenu: (YtMusic.Track, String?) -> Unit, onOpen: (Open) -> Unit) {
    val scope = rememberCoroutineScope()
    val state by Player.state.collectAsState()
    val localLists by MusicLists.lists.collectAsState()
    val memKey = (o as? Open.Remote)?.c?.browseId
    var page by remember(o) { mutableStateOf(memKey?.let { YtmMem.pages[it]?.first }) }
    var related by remember(o) { mutableStateOf(memKey?.let { YtmMem.pages[it]?.second }.orEmpty()) }
    var error by remember(o) { mutableStateOf<String?>(null) }
    var saved by remember(o) { mutableStateOf(false) }
    val local = (o as? Open.Local)?.let { l -> localLists.firstOrNull { it.id == l.id } }
    LaunchedEffect(o) {
        if (page != null) return@LaunchedEffect
        when (o) {
            is Open.Local, is Open.Feed, Open.Flow, Open.Stats -> {}
            Open.Liked -> runCatching { YtMusic.likedSongs() }.onSuccess { page = it.copy(title = I18n.L("Canciones que te gustan")) }.onFailure { error = it.message }
            is Open.Remote -> runCatching {
                if (o.c.kind == YtMusic.Kind.ARTIST) YtMusic.artist(o.c.browseId).let { (p, cols) -> related = cols; p.copy(title = p.title.ifBlank { o.c.title }, thumb = p.thumb ?: o.c.thumb) }
                else YtMusic.page(o.c.browseId).let { p -> p.copy(title = p.title.ifBlank { o.c.title }, thumb = p.thumb ?: o.c.thumb) }
            }.onSuccess { page = it; YtmMem.pages[o.c.browseId] = it to related }.onFailure { error = it.message }
        }
    }
    val title = local?.name ?: page?.title ?: (o as? Open.Remote)?.c?.title.orEmpty()
    val thumb = local?.thumb ?: page?.thumb ?: (o as? Open.Remote)?.c?.thumb
    // Artista: primero sus más escuchadas (lo que trae su página) y, al momento, TODAS sus canciones.
    val artist = (o as? Open.Remote)?.c?.takeIf { it.kind == YtMusic.Kind.ARTIST }
    var allSongs by remember(o) { mutableStateOf(artist?.let { YtmMem.songs[it.browseId] }) }
    LaunchedEffect(o, page != null) {
        val p = page ?: return@LaunchedEffect
        if (artist == null || allSongs != null) return@LaunchedEffect
        val name = p.title.ifBlank { artist.title }
        val all = runCatching { YtMusic.artistSongs(artist.browseId, name, p.tracks) }.getOrDefault(p.tracks)
        allSongs = all
        YtmMem.songs[artist.browseId] = all
        Player.artistSongsLoaded(name, all.map { it.entry() })
    }
    val tracks = local?.tracks ?: allSongs ?: page?.tracks.orEmpty()
    val listId = local?.id
    val play: (Int, Boolean) -> Unit = { i, shuffle ->
        if (artist != null) Player.playArtist(title, tracks.map { it.entry() }, i, shuffle, id = artist.browseId) else playList(tracks, i, shuffle)
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = bottomPad + 16.dp)) {
        item {
            Column(Modifier.statusBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ExpressiveIconButton(Icons.AutoMirrored.Rounded.ArrowBack, onBack, description = I18n.L("Atrás"))
                    Box(Modifier.weight(1f))
                    if (local?.url != null) {
                        val scope = rememberCoroutineScope()
                        var busy by remember { mutableStateOf(false) }
                        ExpressiveIconButton(Icons.Rounded.Sync, {
                            if (busy) return@ExpressiveIconButton
                            busy = true
                            scope.launch {
                                runCatching { MusicLists.sync(local.id) }
                                    .onSuccess { n -> Player.notices.tryEmit(if (n > 0) I18n.L("{0} canciones nuevas", n.toString()) else I18n.L("La lista ya estaba al día")) }
                                    .onFailure { Player.notices.tryEmit(it.message ?: I18n.L("No se pudo sincronizar")) }
                                busy = false
                            }
                        }, description = I18n.L("Sincronizar con la lista original"), selected = busy)
                        Gap(w = 6.dp)
                    }
                    if (local != null) ExpressiveIconButton(Icons.Rounded.Delete, { MusicLists.delete(local.id); onBack() }, description = I18n.L("Eliminar lista"))
                    // 2.22 · Acceso directo a esta lista, álbum o artista.
                    (o as? Open.Remote)?.c?.let { c ->
                        var pin by remember { mutableStateOf(false) }
                        ExpressiveIconButton(Icons.Rounded.PushPin, { pin = true }, description = I18n.L("Acceso directo"))
                        if (pin) dev.xito.player.ui.components.ShortcutSheet(
                            dev.xito.player.data.Shortcuts.Item("ytm", "${c.kind}|${c.browseId}", title.ifBlank { c.title }, c.subtitle, (thumb as? String) ?: c.thumb),
                        ) { pin = false }
                    }
                }
                Gap(16.dp)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Artwork(thumb, Modifier.size(128.dp), if ((o as? Open.Remote)?.c?.kind == YtMusic.Kind.ARTIST) CircleShape else RoundedCornerShape(30.dp), iconSize = 44.dp)
                    Gap(w = 16.dp)
                    Column(Modifier.weight(1f)) {
                        Text(title, style = MaterialTheme.typography.headlineSmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        val sub = local?.let { sourceName(it.source) } ?: page?.subtitle.orEmpty()
                        if (sub.isNotBlank()) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                        if (tracks.isNotEmpty()) Text("${tracks.size} ${I18n.L("canciones")}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (artist != null && page != null && allSongs == null) Text(I18n.L("Buscando todas sus canciones…"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                        if (artist != null && allSongs != null) Text(I18n.L("La cola sigue solo con canciones suyas"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                    }
                }
                Gap(16.dp)
                if (tracks.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ExpressiveTextButton(I18n.L("Reproducir"), Icons.Rounded.PlayArrow, { play(0, false) }, Modifier.weight(1f))
                    ExpressiveTextButton(I18n.L("Aleatorio"), Icons.Rounded.Shuffle, { play(0, true) }, Modifier.weight(1f), primary = false)
                    if (local == null) ExpressiveIconButton(if (saved) Icons.Rounded.Favorite else Icons.AutoMirrored.Rounded.PlaylistAdd, {
                        if (!saved) { MusicLists.add(title, "ytmusic", thumb, tracks, (o as? Open.Remote)?.c?.browseId?.let { MusicLists.ytmUrl(it) }); saved = true }
                    }, size = 56.dp, selected = saved, description = I18n.L("Clonar a Tus listas"))
                }
            }
        }
        if (page == null && local == null && error == null) item { Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) { LoadingBlob() } }
        error?.let { e -> item { Text(e, Modifier.padding(24.dp), color = MaterialTheme.colorScheme.error) } }
        itemsIndexed(tracks, key = { i, t -> "$i${t.id}" }) { i, t ->
            TrackRow(t, state.current?.remoteId == t.id, state.playing, { onMenu(t, listId) }) { play(i, false) }
        }
        if (related.isNotEmpty()) {
            item { Text(I18n.L("Discos y listas"), Modifier.padding(start = 20.dp, top = 18.dp, bottom = 8.dp), style = MaterialTheme.typography.titleLarge) }
            items(related, key = { "r" + it.browseId }) { c -> CollectionRow(c) { onOpen(Open.Remote(c)) } }
        }
    }
}

/** Menú ⋮ de una canción de YouTube Music. */
@Composable
private fun TrackMenu(t: YtMusic.Track, listId: String?, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val actions = LocalActions.current
    val scope = rememberCoroutineScope()
    val lists by MusicLists.lists.collectAsState()
    var choosing by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }
    XitoSheet(t.title, onDismiss) {
        Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (!choosing) {
                MenuRow(Icons.Rounded.SkipNext, I18n.L("Reproducir a continuación")) { Player.playNext(t.entry()); onDismiss() }
                MenuRow(Icons.AutoMirrored.Rounded.QueueMusic, I18n.L("Añadir a la cola")) { Player.addToQueue(t.entry()); onDismiss() }
                MenuRow(Icons.Rounded.Radio, I18n.L("Iniciar radio")) { playWithRadio(scope, t); onDismiss() }
                MenuRow(Icons.AutoMirrored.Rounded.PlaylistAdd, I18n.L("Añadir a una lista")) { choosing = true }
                MenuRow(Icons.Rounded.Share, I18n.L("Compartir canción"), I18n.L("Enlace que abre en Spotify, YouTube Music, Apple Music…")) {
                    dev.xito.player.features.SongShare.shareLink(context, t.title, t.artists, t.id); onDismiss()
                }
                MenuRow(Icons.Rounded.Person, I18n.L("Ir al artista"), t.artists) { dev.xito.player.features.YtNav.open(t.entry(), album = false); onDismiss() }
                if (t.album.isNotBlank()) MenuRow(Icons.Rounded.Album, I18n.L("Ir al álbum"), t.album) { dev.xito.player.features.YtNav.open(t.entry(), album = true); onDismiss() }
                val who = dev.xito.player.features.ArtistBlock.main(t.artists)
                if (who.isNotBlank()) MenuRow(Icons.Rounded.Block, I18n.L("No recomendar a {0}", who), I18n.L("No saldrá en el inicio, las radios, las mezclas ni Music Flow")) {
                    dev.xito.player.features.ArtistBlock.block(who); Player.notices.tryEmit(I18n.L("No volverá a salir {0}", who)); onDismiss()
                }
                MenuRow(Icons.Rounded.SmartDisplay, I18n.L("Ver el vídeo")) {
                    actions.playVideo(listOf(Resolver.YtVideo(t.id, t.title, t.artists, t.durationSec, false).entry()), 0); onDismiss()
                }
                MenuRow(Icons.Rounded.Download, I18n.L("Descargar la canción")) {
                    scope.launch { Resolver.download(context.applicationContext, "https://music.youtube.com/watch?v=${t.id}", audioOnly = true) }
                    Player.notices.tryEmit(I18n.L("Descargando «{0}»…", t.title)); onDismiss()
                }
                if (YtMusic.signedIn) MenuRow(Icons.Rounded.Favorite, I18n.L("Me gusta en YouTube Music")) {
                    scope.launch { if (YtMusic.like(t.id, true)) Player.notices.tryEmit(I18n.L("Añadida a tus «Me gusta»")) }; onDismiss()
                }
                if (listId != null) MenuRow(Icons.Rounded.Delete, I18n.L("Quitar de esta lista"), danger = true) { MusicLists.removeTrack(listId, t.id); onDismiss() }
            } else {
                lists.forEach { l -> MenuRow(Icons.AutoMirrored.Rounded.QueueMusic, l.name, "${l.tracks.size}") { MusicLists.addTrack(l.id, t); Player.notices.tryEmit(I18n.L("Añadida a «{0}»", l.name)); onDismiss() } }
                OutlinedTextField(newName, { newName = it }, Modifier.fillMaxWidth(), placeholder = { Text(I18n.L("Nueva lista")) }, singleLine = true, shape = RoundedCornerShape(18.dp),
                    trailingIcon = { IconButton({ if (newName.isNotBlank()) { MusicLists.add(newName.trim(), "own", t.thumb, listOf(t)); Player.notices.tryEmit(I18n.L("Añadida a «{0}»", newName.trim())); onDismiss() } }) { Icon(Icons.Rounded.Add, I18n.L("Crear")) } })
            }
        }
    }
}

/** Pegar el enlace de una lista de Spotify, YouTube Music o YouTube y clonarla. */
@Composable
private fun ImportSheet(initial: String, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    var link by remember { mutableStateOf(initial) }
    var error by remember { mutableStateOf<String?>(null) }
    val progress by MusicLists.importing.collectAsState()
    var done by remember { mutableStateOf<MusicLists.MList?>(null) }
    XitoSheet(I18n.L("Clonar una lista"), onDismiss) {
        Text(I18n.L("Pega el enlace de una lista o álbum de Spotify, YouTube Music o YouTube. Las canciones de Spotify se buscan en YouTube Music."),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Gap(12.dp)
        OutlinedTextField(link, { link = it; error = null }, Modifier.fillMaxWidth(), placeholder = { Text("https://open.spotify.com/playlist/…") }, singleLine = true, shape = RoundedCornerShape(18.dp),
            trailingIcon = { IconButton({ clipboard.getText()?.text?.trim()?.let { link = it } }) { Icon(Icons.Rounded.ContentPaste, I18n.L("Pegar")) } })
        Gap(12.dp)
        progress?.let { ImportProgress(it); Gap(12.dp) }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall); Gap(8.dp) }
        done?.let { Text(I18n.L("Lista «{0}» clonada con {1} canciones", it.name, it.tracks.size.toString()), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall); Gap(8.dp) }
        if (done == null) ExpressiveTextButton(I18n.L("Clonar"), Icons.AutoMirrored.Rounded.PlaylistAdd, {
            if (progress != null) return@ExpressiveTextButton
            val l = link.trim()
            if (!MusicLists.canImport(l)) { error = I18n.L("Ese enlace no es una lista de Spotify, YouTube Music o YouTube"); return@ExpressiveTextButton }
            scope.launch { runCatching { MusicLists.import(l) }.onSuccess { done = it }.onFailure { error = it.message } }
        }, Modifier.fillMaxWidth())
        else ExpressiveTextButton(I18n.L("Listo"), null, onDismiss, Modifier.fillMaxWidth())
    }
}

/** Entrar con tu cuenta de Google para ver tu biblioteca de YouTube Music. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun LoginDialog(onDone: () -> Unit) {
    Dialog(onDone, DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
            Row(Modifier.statusBarsPadding().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onDone) { Icon(Icons.Rounded.Close, I18n.L("Cerrar")) }
                Text(I18n.L("Entrar en YouTube Music"), style = MaterialTheme.typography.titleMedium)
            }
            AndroidView({ ctx ->
                WebView(ctx).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    // Google no deja entrar desde vistas web marcadas como tales: se quita la marca "wv".
                    settings.userAgentString = settings.userAgentString.replace("; wv", "").replace("Version/4.0 ", "")
                    CookieManager.getInstance().setAcceptCookie(true)
                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                    webViewClient = object : WebViewClient() {
                        override fun onPageFinished(view: WebView, url: String) {
                            if (url.startsWith("https://music.youtube.com")) {
                                val c = CookieManager.getInstance().getCookie("https://music.youtube.com").orEmpty()
                                if (c.contains("SAPISID")) { YtMusic.signIn(c); CookieManager.getInstance().removeAllCookies(null); CookieManager.getInstance().flush(); android.webkit.WebStorage.getInstance().deleteAllData(); view.clearCache(true); view.clearHistory(); onDone() }
                            }
                        }
                    }
                    loadUrl("https://accounts.google.com/ServiceLogin?ltmpl=music&service=youtube&passive=true&continue=https%3A%2F%2Fmusic.youtube.com%2F")
                }
            }, Modifier.fillMaxSize())
        }
    }
}


/**
 * "¿Qué suena?" (como Echo Find): escucha con el micrófono la canción que suena cerca,
 * dice cuál es y la pone en YouTube Music.
 */
@Composable
internal fun WhatsPlayingDialog(onDismiss: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var phase by remember { mutableStateOf(0) } // 0 pidiendo permiso · 1 escuchando · 2 resultado
    var result by remember { mutableStateOf<dev.xito.player.features.SongId.Outcome?>(null) }
    var run by remember { mutableStateOf(0) }
    val mic = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) run++ else { result = dev.xito.player.features.SongId.Outcome.Failed(I18n.L("Hace falta el permiso del micrófono")); phase = 2 }
    }
    LaunchedEffect(Unit) {
        if (androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED) run++
        else mic.launch(android.Manifest.permission.RECORD_AUDIO)
    }
    LaunchedEffect(run) {
        if (run == 0) return@LaunchedEffect
        phase = 1; result = null
        // Si suena algo en ZeroPlayer, se pausa para no oírse a sí mismo.
        if (Player.state.value.playing) Player.pause()
        result = dev.xito.player.features.SongId.listen(dev.xito.player.data.Prefs.settings.value.auddToken)
        phase = 2
    }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        icon = { if (result != null) Icon(Icons.Rounded.GraphicEq, null) },
        title = { if (result != null) Text(I18n.L("¿Qué suena?")) },
        text = {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                when (val r = result) {
                    null -> {
                        val lv by dev.xito.player.features.SongId.micLevel.collectAsState()
                        val st by dev.xito.player.features.SongId.stage.collectAsState()
                        val pr by dev.xito.player.features.SongId.progress.collectAsState()
                        dev.xito.player.features.ListeningOrb(level = lv, progress = pr, size = 210.dp)
                        Gap(10.dp)
                        androidx.compose.animation.Crossfade(st, label = "stage") { s ->
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(when (s) { 0 -> I18n.L("Escuchando…"); 1 -> I18n.L("Buscando la canción…"); else -> I18n.L("Último intento…") },
                                    style = MaterialTheme.typography.titleMedium)
                                Text(when (s) { 0 -> I18n.L("Acerca el móvil a la música"); 1 -> I18n.L("Sigo escuchando mientras busco"); else -> I18n.L("Comparando todo lo que he oído") },
                                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    is dev.xito.player.features.SongId.Outcome.Found -> {
                        val pop = remember { androidx.compose.animation.core.Animatable(0.6f) }
                        LaunchedEffect(r) { pop.animateTo(1f, androidx.compose.animation.core.spring(0.5f, 300f)) }
                        Artwork(r.match.art, Modifier.size(170.dp).graphicsLayer { scaleX = pop.value; scaleY = pop.value; alpha = ((pop.value - 0.6f) / 0.4f).coerceIn(0f, 1f) }, RoundedCornerShape(28.dp), iconSize = 56.dp)
                        Gap(14.dp)
                        Text(r.match.title, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(r.match.artist, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Gap(14.dp)
                        ExpressiveTextButton(I18n.L("Reproducir en YouTube Music"), Icons.Rounded.PlayArrow, {
                            scope.launch {
                                val t = runCatching { YtMusic.match(r.match.title, r.match.artist) }.getOrNull()
                                if (t == null) Player.notices.tryEmit(I18n.L("No está en YouTube Music")) else playWithRadio(scope, t)
                                onDismiss()
                            }
                        }, Modifier.fillMaxWidth())
                        Gap(6.dp)
                        ExpressiveTextButton(I18n.L("Abrir en otra app"), null, { dev.xito.player.features.SongId.openInMusicApp(context, r.match) }, Modifier.fillMaxWidth(), primary = false)
                    }
                    is dev.xito.player.features.SongId.Outcome.Failed -> Text(I18n.L(r.reason), color = MaterialTheme.colorScheme.error)
                    else -> Text(I18n.L("No la he reconocido. Prueba más cerca o cuando suene más fuerte."))
                }
            }
        },
        confirmButton = {
            if (phase == 2 && result !is dev.xito.player.features.SongId.Outcome.Found) androidx.compose.material3.TextButton({ run++ }) { Text(I18n.L("Otra vez")) }
        },
        dismissButton = { androidx.compose.material3.TextButton(onDismiss) { Text(I18n.L("Cerrar")) } },
    )
}


/** Acceso a Music Flow desde el inicio. */
@Composable
private fun FlowCard(onFlow: () -> Unit) {
    Row(
        Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth().clip(RoundedCornerShape(28.dp))
            .background(MaterialTheme.colorScheme.tertiaryContainer).clickable(onClick = onFlow).padding(18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(48.dp).clip(CircleShape).background(MaterialTheme.colorScheme.tertiary), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Swipe, null, tint = MaterialTheme.colorScheme.onTertiary)
        }
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            Text("Music Flow", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onTertiaryContainer)
            Text(I18n.L("Desliza hacia arriba y descubre canciones nuevas, una detrás de otra"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.85f))
        }
    }
}

/**
 * Music Flow: una canción por pantalla, deslizando hacia arriba (como TikTok).
 * Suena la que está en pantalla; al acabar, pasa sola a la siguiente.
 */
@Composable
private fun FlowPage(bottomPad: Dp, onBack: () -> Unit, onMenu: (YtMusic.Track) -> Unit) {
    val F = dev.xito.player.features.MusicFlow
    val items by F.items.collectAsState()
    val loading by F.loading.collectAsState()
    val state by Player.state.collectAsState()
    val favKeys by dev.xito.player.data.Library.favorites.collectAsState()
    var chorus by remember { mutableStateOf(F.chorus) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { if (items.isEmpty()) F.more() }
    val pager = androidx.compose.foundation.pager.rememberPagerState { items.size }
    // Lo que hay en pantalla es lo que suena (y si la canción acaba, la pantalla pasa a la siguiente).
    LaunchedEffect(pager.settledPage, items.size) {
        val t = items.getOrNull(pager.settledPage) ?: return@LaunchedEffect
        if (state.current?.remoteId != t.id) {
            val queueIds = Player.state.value.queue.map { it.remoteId }
            val idx = queueIds.indexOf(t.id)
            if (idx >= 0 && queueIds.size >= items.size && queueIds.take(items.size) == items.map { it.id }) Player.jumpTo(idx)
            else Player.playQueue(items.map { it.entry() }, pager.settledPage)
        }
        if (pager.settledPage >= items.size - 3) F.more()
    }
    // Canciones nuevas al final de la lista: también a la cola.
    LaunchedEffect(items.size) {
        val q = Player.state.value.queue.map { it.remoteId }
        if (q.isNotEmpty() && q.size < items.size && q == items.take(q.size).map { it.id }) Player.appendQueue(items.drop(q.size).map { it.entry() })
    }
    val curId = state.current?.remoteId
    LaunchedEffect(curId) {
        val i = items.indexOfFirst { it.id == curId }
        if (i >= 0 && i != pager.currentPage) pager.animateScrollToPage(i)
    }
    // Empezar por el estribillo (más o menos un tercio de la canción).
    LaunchedEffect(curId, chorus) {
        if (!chorus || curId == null || items.none { it.id == curId }) return@LaunchedEffect
        val s = androidx.compose.runtime.snapshotFlow { Player.state.value }.first { it.current?.remoteId == curId && it.duration > 0 && it.playing }
        if (Player.position.value < 5_000 && s.duration > 90_000) Player.seekTo((s.duration * 0.33).toLong().coerceAtMost(75_000))
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (items.isEmpty()) {
            Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                if (loading) LoadingBlob() else Text(I18n.L("No se han podido cargar canciones. ¿Hay conexión?"), color = Color.White)
            }
        }
        androidx.compose.foundation.pager.VerticalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1, key = { items.getOrNull(it)?.id ?: it }) { page ->
            val t = items.getOrNull(page) ?: return@VerticalPager
            val here = state.current?.remoteId == t.id
            val e = remember(t) { t.entry() }
            val fav = dev.xito.player.features.Favorites.isFavorite(e, favKeys)
            Box(Modifier.fillMaxSize()) {
                coil3.compose.AsyncImage(t.thumb ?: e.thumb, null, Modifier.fillMaxSize().blur(40.dp).graphicsLayer { alpha = 0.55f }, contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.35f), Color.Transparent, Color.Black.copy(alpha = 0.85f)))))
                Column(Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 24.dp).padding(top = 72.dp, bottom = bottomPad + 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        val scale by androidx.compose.animation.core.animateFloatAsState(if (here && state.playing) 1f else 0.9f, label = "flowArt")
                        Artwork(t.thumb ?: e.thumb, Modifier.fillMaxWidth().aspectRatio(1f).graphicsLayer { scaleX = scale; scaleY = scale }.clickable { if (here) Player.toggle() }, RoundedCornerShape(32.dp), iconSize = 64.dp)
                        if (here && state.loading) LoadingBlob(size = 64.dp, color = Color.White)
                    }
                    Row(Modifier.fillMaxWidth().padding(top = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(t.title, style = MaterialTheme.typography.headlineSmall, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(t.artists, style = MaterialTheme.typography.titleMedium, color = Color.White.copy(alpha = 0.75f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        IconButton({ dev.xito.player.features.Favorites.toggle(e); if (!fav) F.like(t) }) {
                            Icon(if (fav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, I18n.L("Me gusta"), tint = if (fav) Color(0xFFFF4D6D) else Color.White, modifier = Modifier.size(30.dp))
                        }
                        IconButton({
                            F.lessLike(t, page)
                            Player.notices.tryEmit(I18n.L("Saldrá menos {0}", dev.xito.player.features.ArtistBlock.main(t.artists)))
                            scope.launch { if (page + 1 < F.items.value.size) pager.animateScrollToPage(page + 1) }
                        }) { Icon(Icons.Rounded.ThumbDown, I18n.L("Menos como esto"), tint = Color.White, modifier = Modifier.size(26.dp)) }
                        IconButton({ onMenu(t) }) { Icon(Icons.Rounded.MoreVert, I18n.L("Más opciones"), tint = Color.White) }
                    }
                    if (here) {
                        val pos by Player.position.collectAsState()
                        androidx.compose.material3.LinearProgressIndicator({ if (state.duration > 0) (pos.toFloat() / state.duration).coerceIn(0f, 1f) else 0f },
                            Modifier.fillMaxWidth().padding(top = 14.dp).height(4.dp).clip(CircleShape), color = Color.White, trackColor = Color.White.copy(alpha = 0.25f))
                    }
                    if (page == 0) Text(I18n.L("Desliza hacia arriba para la siguiente"), Modifier.padding(top = 14.dp), style = MaterialTheme.typography.labelLarge, color = Color.White.copy(alpha = 0.6f))
                }
            }
        }
        // Arriba: atrás, nombre y "empezar por el estribillo".
        Row(Modifier.statusBarsPadding().padding(horizontal = 8.dp, vertical = 6.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, I18n.L("Atrás"), tint = Color.White) }
            Text("Music Flow", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, color = Color.White)
            androidx.compose.material3.FilterChip(chorus, { chorus = !chorus; F.chorus = chorus }, label = { Text(I18n.L("Estribillo")) },
                colors = androidx.compose.material3.FilterChipDefaults.filterChipColors(labelColor = Color.White, selectedContainerColor = Color.White.copy(alpha = 0.25f), selectedLabelColor = Color.White))
        }
    }
}
