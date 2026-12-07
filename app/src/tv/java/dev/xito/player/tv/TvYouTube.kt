package dev.xito.player.tv

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import dev.xito.player.data.I18n
import dev.xito.player.data.formatTime
import dev.xito.player.features.Resolver
import dev.xito.player.features.YouTubeHistory
import dev.xito.player.features.YtMusic
import dev.xito.player.playback.Player
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/** Abrir algo de YouTube Music desde otra sección (p. ej. un álbum que sale en «Buscar»). */
object TvNav {
    val ytm = MutableStateFlow<YtMusic.Collection?>(null)
}

/** Lo ya cargado en esta sesión: al volver atrás se ve al momento y por donde ibas. */
private object TvMem {
    var home: List<YtMusic.Shelf>? = null
    var homeAt = 0L
    val pages = java.util.concurrent.ConcurrentHashMap<String, Pair<YtMusic.Page, List<YtMusic.Collection>>>()
    val feeds = java.util.concurrent.ConcurrentHashMap<YtMusic.Nav, Pair<String, List<YtMusic.Shelf>>>()
    val searches = java.util.concurrent.ConcurrentHashMap<String, YtMusic.Results>()
    val videos = java.util.concurrent.ConcurrentHashMap<String, List<Resolver.YtVideo>>()
    var channels: List<Pair<String, List<Resolver.YtVideo>>>? = null
    var channelsAt = 0L
    fun fresh(at: Long) = System.currentTimeMillis() - at < 20 * 60_000
}

/** Una canción de YouTube Music y, detrás, canciones parecidas (como en la app de YouTube Music). */
fun tvPlaySong(scope: kotlinx.coroutines.CoroutineScope, t: YtMusic.Track) {
    tvPlay(listOf(t.entry()), 0)
    scope.launch {
        val more = runCatching { YtMusic.radio(t.id) }.getOrDefault(emptyList()).filter { it.id != t.id }.take(30)
        if (more.isNotEmpty() && Player.state.value.current?.remoteId == t.id) Player.appendQueue(more.map { it.entry() })
    }
}

private fun tvPlayVideos(list: List<Resolver.YtVideo>, index: Int) {
    list.getOrNull(index)?.let { YouTubeHistory.add(it) }
    tvPlay(list.map { it.entry() }, index)
}

/** Cuadro de búsqueda para el mando (el teclado de la tele aparece al pulsarlo). */
@Composable
private fun TvSearchBox(query: String, onQuery: (String) -> Unit, hint: String, onSearch: () -> Unit) {
    Row(Modifier.padding(horizontal = 48.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.material3.OutlinedTextField(
            query, onQuery, Modifier.width(620.dp), singleLine = true,
            placeholder = { androidx.compose.material3.Text(hint) },
            leadingIcon = { androidx.compose.material3.Icon(Icons.Rounded.Search, null) },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSearch() }),
        )
        Spacer(Modifier.width(16.dp))
        TvButton(I18n.L("Buscar"), Icons.Rounded.Search) { onSearch() }
    }
}

// ================================================================== YouTube

private sealed interface YtTv {
    data class Search(val q: String) : YtTv
    data class Channel(val id: String, val name: String) : YtTv
}

/**
 * YouTube en la tele: lo que has visto, lo nuevo de los canales que ves, ideas para buscar y la búsqueda.
 * Atrás vuelve a donde estabas (no al principio).
 */
@Composable
fun TvYouTube(onOpenPlayer: () -> Unit) {
    val stack = remember { mutableStateListOf<Pair<Int, YtTv>>() }
    var nextId by rememberSaveable { mutableStateOf(1) }
    val holder = rememberSaveableStateHolder()
    fun push(d: YtTv) { stack.add(nextId to d); nextId++ }
    BackHandler(stack.isNotEmpty()) { holder.removeState("y" + stack.removeAt(stack.lastIndex).first) }
    val top = stack.lastOrNull()
    holder.SaveableStateProvider(top?.let { "y" + it.first } ?: "home") {
        when (val d = top?.second) {
            null -> YtHome(onOpenPlayer, onSearch = { push(YtTv.Search(it)) }, onChannel = { id, name -> push(YtTv.Channel(id, name)) })
            is YtTv.Search -> YtVideos(d.q, I18n.L("Resultados: {0}", d.q), onOpenPlayer, { id, name -> push(YtTv.Channel(id, name)) }) {
                Resolver.ytSearch(it, d.q, 40)
            }
            is YtTv.Channel -> YtVideos("ch:" + d.id, d.name, onOpenPlayer, null) {
                Resolver.ytList(it, "https://www.youtube.com/channel/${d.id}", 60)
            }
        }
    }
}

@Composable
private fun YtHome(onOpenPlayer: () -> Unit, onSearch: (String) -> Unit, onChannel: (String, String) -> Unit) {
    val context = LocalContext.current
    val history by YouTubeHistory.items.collectAsState()
    var query by rememberSaveable { mutableStateOf("") }
    var channels by remember { mutableStateOf(TvMem.channels?.takeIf { TvMem.fresh(TvMem.channelsAt) }) }
    LaunchedEffect(Unit) { YouTubeHistory.load() }
    // Lo nuevo de los canales que más ves (sacados de lo que has visto).
    LaunchedEffect(history.size) {
        if (channels != null) return@LaunchedEffect
        val top = history.filter { it.channelId.startsWith("UC") }.groupBy { it.channelId }.entries
            .sortedByDescending { it.value.size }.take(4).map { it.key to it.value.first().channel }
        if (top.isEmpty()) return@LaunchedEffect
        val out = ArrayList<Pair<String, List<Resolver.YtVideo>>>()
        for ((id, name) in top) {
            val l = runCatching { Resolver.ytList(context, "https://www.youtube.com/channel/$id", 10) }.getOrDefault(emptyList())
            if (l.isNotEmpty()) { out += (name.ifBlank { l.first().channel } + "|" + id) to l; channels = out.toList() }
        }
        TvMem.channels = out; TvMem.channelsAt = System.currentTimeMillis()
    }
    val ideas = listOf("Música", "Noticias", "Deportes", "Videojuegos", "Recetas", "Documentales", "Humor", "Películas tráiler")
    LazyColumn(contentPadding = PaddingValues(bottom = 48.dp)) {
        item { TvHeader("YouTube", I18n.L("Sin anuncios. Atrás vuelve a donde estabas")) }
        item { TvSearchBox(query, { query = it }, I18n.L("¿Qué quieres ver?")) { if (query.isNotBlank()) onSearch(query.trim()) } }
        item {
            LazyRow(contentPadding = PaddingValues(horizontal = 48.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(ideas) { t -> TvButton(I18n.L(t)) { onSearch(I18n.L(t)) } }
            }
        }
        item {
            TvRow(I18n.L("Visto hace poco"), history.take(20), { it.id }) { v ->
                val p = dev.xito.player.data.Prefs.resumePosition(YouTubeHistory.keyOf(v.id))
                TvCard(v.title, v.channel, v.thumb, progress = if (v.durationSec > 0 && p > 0) p / (v.durationSec * 1000f) else 0f) {
                    tvPlayVideos(history, history.indexOf(v)); onOpenPlayer()
                }
            }
        }
        channels.orEmpty().forEach { (key, list) ->
            item(key = key) {
                val name = key.substringBefore('|'); val id = key.substringAfter('|')
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TvTitle(I18n.L("Nuevo en {0}", name))
                        TvButton(I18n.L("Ver canal"), modifier = Modifier.padding(top = 10.dp)) { onChannel(id, name) }
                    }
                    LazyRow(contentPadding = PaddingValues(horizontal = 48.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                        itemsIndexed(list) { i, v ->
                            TvCard(v.title, v.durationSec.takeIf { it > 0 }?.let { formatTime(it * 1000) }, v.thumb) { tvPlayVideos(list, i); onOpenPlayer() }
                        }
                    }
                }
            }
        }
        if (history.isEmpty()) item {
            Text(I18n.L("Busca algo o elige una idea. Lo que veas aparecerá aquí, con lo nuevo de tus canales."), Modifier.padding(48.dp),
                style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Una cuadrícula de vídeos (resultados de búsqueda o los de un canal). */
@Composable
private fun YtVideos(key: String, title: String, onOpenPlayer: () -> Unit, onChannel: ((String, String) -> Unit)?, load: suspend (android.content.Context) -> List<Resolver.YtVideo>) {
    val context = LocalContext.current
    var list by remember(key) { mutableStateOf(TvMem.videos[key]) }
    var failed by remember(key) { mutableStateOf(false) }
    LaunchedEffect(key) {
        if (list != null) return@LaunchedEffect
        runCatching { load(context) }.onSuccess { list = it; TvMem.videos[key] = it }.onFailure { failed = true }
    }
    val l = list
    Column(Modifier.fillMaxSize()) {
        TvHeader(title, I18n.L("Atrás: volver"))
        when {
            failed -> TvEmpty(I18n.L("No se pudo cargar. ¿Hay internet?"))
            l == null -> TvEmpty(I18n.L("Cargando…"))
            l.isEmpty() -> TvEmpty(I18n.L("No hay vídeos"))
            else -> LazyColumn(contentPadding = PaddingValues(bottom = 48.dp)) {
                items(l.chunked(4)) { row ->
                    Row(Modifier.padding(horizontal = 48.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                        row.forEach { v ->
                            val sub = listOfNotNull(v.channel.ifBlank { null }, if (v.live) I18n.L("En directo") else v.durationSec.takeIf { it > 0 }?.let { formatTime(it * 1000) }).joinToString(" · ")
                            TvCard(v.title, sub, v.thumb, width = 300.dp) { tvPlayVideos(l, l.indexOf(v)); onOpenPlayer() }
                        }
                    }
                }
                // Los canales que salen en los resultados, para ver todos sus vídeos.
                if (onChannel != null) {
                    val chans = l.filter { it.channelId.startsWith("UC") }.distinctBy { it.channelId }.take(10)
                    if (chans.isNotEmpty()) item {
                        TvTitle(I18n.L("Canales"))
                        LazyRow(contentPadding = PaddingValues(horizontal = 48.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(chans) { c -> TvButton(c.channel, Icons.Rounded.SmartDisplay) { onChannel(c.channelId, c.channel) } }
                        }
                    }
                }
            }
        }
    }
}

// ================================================================== YouTube Music

private sealed interface YtmTv {
    data class Search(val q: String) : YtmTv
    data class Open(val c: YtMusic.Collection) : YtmTv
    data class Feed(val nav: YtMusic.Nav) : YtmTv
}

/** YouTube Music en la tele: inicio, búsqueda, álbumes, listas y artistas, con radio. Atrás vuelve a donde estabas. */
@Composable
fun TvYtMusic(onOpenPlayer: () -> Unit) {
    val scope = rememberCoroutineScope()
    val stack = remember { mutableStateListOf<Pair<Int, YtmTv>>() }
    var nextId by rememberSaveable { mutableStateOf(1) }
    val holder = rememberSaveableStateHolder()
    fun push(d: YtmTv) { stack.add(nextId to d); nextId++ }
    BackHandler(stack.isNotEmpty()) { holder.removeState("m" + stack.removeAt(stack.lastIndex).first) }
    val nav by TvNav.ytm.collectAsState()
    LaunchedEffect(nav) { nav?.let { push(YtmTv.Open(it)); TvNav.ytm.value = null } }
    val play: (YtMusic.Track) -> Unit = { tvPlaySong(scope, it); onOpenPlayer() }
    val top = stack.lastOrNull()
    holder.SaveableStateProvider(top?.let { "m" + it.first } ?: "home") {
        when (val d = top?.second) {
            null -> YtmHome(play, onOpenPlayer, onSearch = { push(YtmTv.Search(it)) }, onOpen = { push(YtmTv.Open(it)) }, onFeed = { push(YtmTv.Feed(it)) })
            is YtmTv.Search -> YtmSearch(d.q, play) { push(YtmTv.Open(it)) }
            is YtmTv.Open -> YtmPage(d.c, onOpenPlayer, play) { push(YtmTv.Open(it)) }
            is YtmTv.Feed -> YtmFeed(d.nav, play, onOpen = { push(YtmTv.Open(it)) }, onFeed = { push(YtmTv.Feed(it)) })
        }
    }
}

@Composable
fun SongCard(t: YtMusic.Track, onClick: () -> Unit) =
    TvCard(t.title, t.artists, t.thumb ?: "https://i.ytimg.com/vi/${t.id}/hqdefault.jpg", width = 200.dp, ratio = 1f, placeholder = Icons.Rounded.MusicNote, onClick = onClick)

@Composable
fun CollectionCard(c: YtMusic.Collection, onClick: () -> Unit) =
    TvCard(c.title, c.subtitle, c.thumb, width = 200.dp, ratio = 1f, placeholder = if (c.kind == YtMusic.Kind.ARTIST) Icons.Rounded.Person else Icons.Rounded.Album, onClick = onClick)

/** Las estanterías de YouTube Music: canciones, álbumes y listas, y botones de estados de ánimo o géneros. */
private fun androidx.compose.foundation.lazy.LazyListScope.shelves(list: List<YtMusic.Shelf>, play: (YtMusic.Track) -> Unit, onOpen: (YtMusic.Collection) -> Unit, onFeed: (YtMusic.Nav) -> Unit) {
    list.forEachIndexed { i, sh ->
        item(key = "sh$i" + sh.title) {
            Column {
                if (sh.title.isNotBlank()) Row(verticalAlignment = Alignment.CenterVertically) {
                    TvTitle(sh.title)
                    sh.more?.let { m -> TvButton(I18n.L("Ver más"), modifier = Modifier.padding(top = 10.dp)) { onFeed(m) } }
                }
                if (sh.buttons.isNotEmpty()) LazyRow(contentPadding = PaddingValues(horizontal = 48.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(sh.buttons) { b -> TvButton(b.title) { onFeed(b) } }
                }
                if (sh.tracks.isNotEmpty() || sh.collections.isNotEmpty()) LazyRow(contentPadding = PaddingValues(horizontal = 48.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                    items(sh.tracks) { t -> SongCard(t) { play(t) } }
                    items(sh.collections) { c -> CollectionCard(c) { onOpen(c) } }
                }
            }
        }
    }
}

@Composable
private fun YtmHome(play: (YtMusic.Track) -> Unit, onOpenPlayer: () -> Unit, onSearch: (String) -> Unit, onOpen: (YtMusic.Collection) -> Unit, onFeed: (YtMusic.Nav) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var home by remember { mutableStateOf(TvMem.home?.takeIf { TvMem.fresh(TvMem.homeAt) }) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (home == null) runCatching { YtMusic.home() }.onSuccess { home = it; TvMem.home = it; TvMem.homeAt = System.currentTimeMillis() }.onFailure { failed = true }
    }
    LazyColumn(contentPadding = PaddingValues(bottom = 48.dp)) {
        item { TvHeader("YouTube Music", I18n.L("Canciones, álbumes, artistas y radio, sin anuncios")) }
        item { TvSearchBox(query, { query = it }, I18n.L("Canciones, artistas o álbumes")) { if (query.isNotBlank()) onSearch(query.trim()) } }
        item {
            Row(Modifier.padding(horizontal = 48.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TvButton(I18n.L("Novedades")) { onFeed(YtMusic.Nav(I18n.L("Novedades"), "FEmusic_new_releases")) }
                TvButton(I18n.L("Listas de éxitos")) { onFeed(YtMusic.Nav(I18n.L("Listas de éxitos"), "FEmusic_charts")) }
                TvButton(I18n.L("Estados de ánimo y géneros")) { onFeed(YtMusic.Nav(I18n.L("Estados de ánimo y géneros"), "FEmusic_moods_and_genres")) }
            }
        }
        // Lo tuyo primero: tu mezcla, lo escuchado hace poco, favoritas olvidadas, tus artistas y tus listas.
        item { TvForYou(onOpenPlayer) }
        val h = home
        when {
            h != null -> shelves(h, play, onOpen, onFeed)
            failed -> item { Text(I18n.L("No se pudo cargar el inicio de YouTube Music. Prueba a buscar."), Modifier.padding(48.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            else -> item { Text(I18n.L("Cargando…"), Modifier.padding(48.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

@Composable
private fun YtmFeed(nav: YtMusic.Nav, play: (YtMusic.Track) -> Unit, onOpen: (YtMusic.Collection) -> Unit, onFeed: (YtMusic.Nav) -> Unit) {
    var data by remember(nav) { mutableStateOf(TvMem.feeds[nav]) }
    var failed by remember(nav) { mutableStateOf(false) }
    LaunchedEffect(nav) { if (data == null) runCatching { YtMusic.feed(nav) }.onSuccess { data = it; TvMem.feeds[nav] = it }.onFailure { failed = true } }
    val d = data
    LazyColumn(contentPadding = PaddingValues(bottom = 48.dp)) {
        item { TvHeader(d?.first?.ifBlank { null } ?: nav.title, I18n.L("Atrás: volver")) }
        when {
            d != null -> shelves(d.second, play, onOpen, onFeed)
            failed -> item { TvEmpty(I18n.L("No se pudo cargar. ¿Hay internet?")) }
            else -> item { Text(I18n.L("Cargando…"), Modifier.padding(48.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

@Composable
private fun YtmSearch(q: String, play: (YtMusic.Track) -> Unit, onOpen: (YtMusic.Collection) -> Unit) {
    var r by remember(q) { mutableStateOf(TvMem.searches[q]) }
    var failed by remember(q) { mutableStateOf(false) }
    LaunchedEffect(q) { if (r == null) runCatching { YtMusic.search(q) }.onSuccess { r = it; TvMem.searches[q] = it }.onFailure { failed = true } }
    val res = r
    LazyColumn(contentPadding = PaddingValues(bottom = 48.dp)) {
        item { TvHeader(I18n.L("Resultados: {0}", q), I18n.L("Atrás: volver")) }
        when {
            failed -> item { TvEmpty(I18n.L("No se pudo buscar. ¿Hay internet?")) }
            res == null -> item { Text(I18n.L("Buscando…"), Modifier.padding(48.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            else -> {
                val artists = res.collections.filter { it.kind == YtMusic.Kind.ARTIST }.distinctBy { it.browseId }
                val others = res.collections.filter { it.kind != YtMusic.Kind.ARTIST }.distinctBy { it.browseId }
                item { TvRow(I18n.L("Artistas"), artists, { "a" + it.browseId }) { c -> CollectionCard(c) { onOpen(c) } } }
                item { TvRow(I18n.L("Álbumes y listas"), others, { "o" + it.browseId }) { c -> CollectionCard(c) { onOpen(c) } } }
                if (res.tracks.isNotEmpty()) item { TvTitle(I18n.L("Canciones")) }
                items(res.tracks.filter { !it.video }) { t -> TrackItem(t, Modifier.padding(horizontal = 48.dp)) { play(t) } }
                if (res.tracks.isEmpty() && res.collections.isEmpty()) item { TvEmpty(I18n.L("Sin resultados")) }
            }
        }
    }
}

@Composable
private fun TrackItem(t: YtMusic.Track, modifier: Modifier = Modifier, number: Int? = null, onClick: () -> Unit) {
    val playing = Player.state.collectAsState().value.current?.remoteId == t.id
    ListItem(
        selected = playing, onClick = onClick, modifier = modifier.width(900.dp),
        headlineContent = { Text(t.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = { Text(listOf(t.artists, t.album).filter { it.isNotBlank() }.joinToString(" · "), maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingContent = {
            if (number != null) Text("$number", Modifier.width(32.dp), style = MaterialTheme.typography.titleMedium)
            else Box(Modifier.size(48.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFF1B2421))) {
                AsyncImage(t.thumb ?: "https://i.ytimg.com/vi/${t.id}/default.jpg", null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
        },
        trailingContent = { if (t.durationSec > 0) Text(formatTime(t.durationSec * 1000)) },
    )
}

/** Álbum, lista o artista: carátula y botones a la izquierda, canciones (y sus álbumes) a la derecha. */
@Composable
private fun YtmPage(c: YtMusic.Collection, onOpenPlayer: () -> Unit, play: (YtMusic.Track) -> Unit, onOpen: (YtMusic.Collection) -> Unit) {
    val scope = rememberCoroutineScope()
    val artist = c.kind == YtMusic.Kind.ARTIST || c.browseId.startsWith("UC")
    var data by remember(c.browseId) { mutableStateOf(TvMem.pages[c.browseId]) }
    var failed by remember(c.browseId) { mutableStateOf(false) }
    var all by remember(c.browseId) { mutableStateOf<List<YtMusic.Track>?>(null) }
    LaunchedEffect(c.browseId) {
        if (data == null) runCatching {
            if (artist) YtMusic.artist(c.browseId) else YtMusic.page(c.browseId, 600) to emptyList()
        }.onSuccess { data = it; TvMem.pages[c.browseId] = it }.onFailure { failed = true }
        val p = data?.first ?: return@LaunchedEffect
        if (artist) {
            val name = p.title.ifBlank { c.title }
            val l = runCatching { YtMusic.artistSongs(c.browseId, name, p.tracks) }.getOrDefault(p.tracks)
            all = l; Player.artistSongsLoaded(name, l.map { it.entry() })
        }
    }
    val first = remember { FocusRequester() }
    val page = data?.first
    val title = page?.title?.ifBlank { null } ?: c.title
    val tracks = all ?: page?.tracks.orEmpty()
    fun playAll(i: Int, shuffle: Boolean) {
        if (tracks.isEmpty()) return
        val entries = tracks.map { it.entry() }
        Player.externalQueue = false; Player.remoteRoute = null; TvReceiver.sender.value = null
        if (artist) Player.playArtist(title, entries, i, shuffle, id = c.browseId) else tvPlay(entries, i, shuffle = shuffle)
        onOpenPlayer()
    }
    Row(Modifier.fillMaxSize().padding(start = 48.dp, top = 36.dp, end = 24.dp)) {
        Column(Modifier.width(320.dp)) {
            Box(Modifier.size(300.dp).clip(if (artist) CircleShape else RoundedCornerShape(24.dp)).background(Color(0xFF1B2421)), contentAlignment = Alignment.Center) {
                Icon(if (artist) Icons.Rounded.Person else Icons.Rounded.Album, null, Modifier.size(80.dp), tint = Color(0x55FFFFFF))
                AsyncImage(page?.thumb ?: c.thumb, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
            Text(title, Modifier.padding(top = 18.dp), style = MaterialTheme.typography.headlineSmall, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val sub = page?.subtitle?.ifBlank { null } ?: c.subtitle
            if (sub.isNotBlank()) Text(sub, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (tracks.isNotEmpty()) Text(I18n.L("{0} canciones", tracks.size), Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Column(Modifier.padding(top = 18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                TvButton(I18n.L("Reproducir"), Icons.Rounded.PlayArrow, Modifier.focusRequester(first)) { playAll(0, false) }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TvButton(I18n.L("Aleatorio"), Icons.Rounded.Shuffle) { playAll(0, true) }
                    tracks.firstOrNull()?.let { f -> TvButton(I18n.L("Radio"), Icons.Rounded.Radio) { play(f) } }
                }
            }
        }
        LazyColumn(Modifier.padding(start = 32.dp), contentPadding = PaddingValues(bottom = 48.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            when {
                failed -> item { Text(I18n.L("No se pudo cargar. ¿Hay internet?"), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                page == null -> item { Text(I18n.L("Cargando…"), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                else -> {
                    if (artist && all == null) item { Text(I18n.L("Buscando todas sus canciones…"), color = TvGreen, style = MaterialTheme.typography.bodyMedium) }
                    itemsIndexed(if (artist) tracks.take(40) else tracks, key = { i, t -> "$i" + t.id }) { i, t ->
                        TrackItem(t, number = if (c.kind == YtMusic.Kind.ALBUM) i + 1 else null) { playAll(i, false) }
                    }
                    val cols = data?.second.orEmpty()
                    if (cols.isNotEmpty()) {
                        val groups = cols.groupBy { it.kind }
                        listOf(YtMusic.Kind.ALBUM to I18n.L("Álbumes y sencillos"), YtMusic.Kind.PLAYLIST to I18n.L("Listas"), YtMusic.Kind.ARTIST to I18n.L("A los fans también les gusta")).forEach { (k, t) ->
                            val l = groups[k].orEmpty()
                            if (l.isNotEmpty()) item(key = "g$k") {
                                Column {
                                    Text(t, Modifier.padding(top = 20.dp, bottom = 8.dp), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(18.dp), contentPadding = PaddingValues(vertical = 8.dp, horizontal = 4.dp)) {
                                        items(l) { x -> CollectionCard(x) { onOpen(x) } }
                                    }
                                }
                            }
                        }
                    }
                    if (tracks.isEmpty()) item { Text(I18n.L("Esta lista está vacía."), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
        }
    }
    LaunchedEffect(c.browseId) { kotlinx.coroutines.delay(100); runCatching { first.requestFocus() } }
}
