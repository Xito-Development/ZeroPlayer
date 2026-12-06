package dev.xito.player.desktop

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Lo ya cargado de YouTube Music: al volver a la sección sale al momento. */
private object YtmCache {
    var home: List<YtMusic.Shelf>? = null
    var explore: List<YtMusic.Shelf>? = null
    val pages = HashMap<String, Any>()
}

/** Dónde estás dentro de YouTube Music (para el botón Atrás). */
private sealed interface YtmDest {
    data class Search(val query: String, val params: String? = null) : YtmDest
    data class Open(val c: YtMusic.Collection) : YtmDest
    data class Feed(val nav: YtMusic.Nav) : YtmDest
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun YtMusicScreen(onPlay: (List<Item>, Int) -> Unit) {
    val scope = rememberCoroutineScope()
    var tab by remember { mutableStateOf(0) }
    // Lo que has ido abriendo, en orden: «Atrás» vuelve al anterior y por donde ibas (no al principio).
    val stack = remember { mutableStateListOf<Pair<Int, YtmDest>>() }
    var nextId by remember { mutableStateOf(1) }
    val holder = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    fun push(d: YtmDest) { stack.add(nextId to d); nextId++ }
    fun pop() { if (stack.isNotEmpty()) holder.removeState("d" + stack.removeAt(stack.lastIndex).first) }
    var query by remember { mutableStateOf("") }
    var suggestions by remember { mutableStateOf<List<String>>(emptyList()) }
    var focused by remember { mutableStateOf(false) }
    var recognize by remember { mutableStateOf(false) }

    fun play(list: List<YtMusic.Track>, i: Int) {
        if (list.isEmpty()) return
        onPlay(list.map { it.item() }, i)
        // Una sola canción: detrás, canciones parecidas (como al tocar una canción en la app de YouTube Music).
        if (list.size == 1) scope.launch { runCatching { YtMusic.radio(list[0].id) }.getOrNull()?.drop(1)?.let { Engine.enqueue(it.map { t -> t.item() }) } }
    }
    fun radio(t: YtMusic.Track) = scope.launch {
        val l = runCatching { YtMusic.radio(t.id) }.getOrDefault(emptyList())
        if (l.isNotEmpty()) onPlay((listOf(t) + l.filter { it.id != t.id }).map { it.item() }, 0)
        else Engine.notices.tryEmit(t("No se pudo crear la radio", "Couldn't start the radio"))
    }
    fun search(q: String = query) { val s = q.trim(); if (s.isEmpty()) return; query = s; suggestions = emptyList(); push(YtmDest.Search(s)) }
    fun open(c: YtMusic.Collection) = push(YtmDest.Open(c))
    val actions = TrackActions(::play, ::radio, ::open)

    // Sugerencias mientras escribes.
    LaunchedEffect(query, focused) {
        if (!focused || query.isBlank()) { suggestions = emptyList(); return@LaunchedEffect }
        delay(220); suggestions = YtMusic.suggestions(query)
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 32.dp, end = 24.dp, top = 22.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (stack.isNotEmpty()) { RoundIcon(Icons.AutoMirrored.Rounded.ArrowBack, t("Atrás", "Back"), { pop() }, size = 40.dp); Spacer(Modifier.width(10.dp)) }
            Column(Modifier.weight(1f)) {
                Text("YouTube Music", style = MaterialTheme.typography.displaySmall)
                Text(t("Canciones, álbumes, artistas y radio, sin anuncios", "Songs, albums, artists and radio, ad-free"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            PillButton(t("¿Qué suena?", "What's playing?"), Icons.Rounded.GraphicEq, { recognize = true }, primary = false)
            if (stack.isEmpty()) { Spacer(Modifier.width(10.dp)); Segmented(listOf(t("Inicio", "Home"), t("Explorar", "Explore"), t("Tu música", "Your music")), tab) { tab = it } }
        }
        // Buscador
        Box(Modifier.padding(horizontal = 32.dp).widthIn(max = 980.dp)) {
            Row(Modifier.fillMaxWidth().height(50.dp).clip(RoundedCornerShape(25.dp)).background(MaterialTheme.colorScheme.surfaceContainer).border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(25.dp)).padding(start = 18.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Search, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Box(Modifier.weight(1f).padding(start = 12.dp)) {
                    if (query.isEmpty()) Text(t("Busca canciones, artistas, álbumes…", "Search songs, artists, albums…"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    BasicTextField(query, { query = it }, singleLine = true, textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface), cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        modifier = Modifier.fillMaxWidth().onFocusChanged2 { focused = it }.onPreviewKeyEvent { e -> if (e.type == KeyEventType.KeyDown && e.key == Key.Enter) { search(); true } else false })
                }
                if (query.isNotEmpty()) RoundIcon(Icons.Rounded.Close, t("Borrar", "Clear"), { query = ""; suggestions = emptyList() }, size = 34.dp)
                PillButton(t("Buscar", "Search"), null, { search() }, enabled = query.isNotBlank())
            }
        }
        if (suggestions.isNotEmpty()) FlowRow(Modifier.padding(start = 32.dp, end = 32.dp, top = 8.dp).widthIn(max = 980.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            suggestions.forEach { s -> Chip(s, Icons.Rounded.Search) { search(s) } }
        }
        Spacer(Modifier.height(8.dp))
        val top = stack.lastOrNull()
        AnimatedContent(top to tab, Modifier.weight(1f), transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) }) { (entry, tb) ->
            holder.SaveableStateProvider(entry?.let { "d" + it.first } ?: "tab$tb") {
                when (val d = entry?.second) {
                    null -> when (tb) { 0 -> HomeFeed(actions, { push(YtmDest.Feed(it)) }); 1 -> ExploreFeed(actions) { push(YtmDest.Feed(it)) }; else -> YourMusic(actions) }
                    // Otro filtro: la misma página con lo nuevo (empieza arriba).
                    is YtmDest.Search -> SearchResults(d, actions, { p -> holder.removeState("d" + entry.first); stack[stack.lastIndex] = nextId to d.copy(params = p); nextId++ })
                    is YtmDest.Open -> if (d.c.kind == YtMusic.Kind.ARTIST || d.c.browseId.startsWith("UC")) ArtistPage(d.c, actions) { push(YtmDest.Feed(it)) } else CollectionPage(d.c, actions)
                    is YtmDest.Feed -> FeedPage(d.nav, actions) { push(YtmDest.Feed(it)) }
                }
            }
        }
    }
    if (recognize) RecognizeDialog({ recognize = false }) { m ->
        recognize = false
        scope.launch {
            val best = runCatching { YtMusic.search("${m.title} ${m.artist}") }.getOrNull()?.tracks?.firstOrNull { !it.video } ?: return@launch
            play(listOf(best), 0)
        }
    }
}

/** Escucha con el micrófono y dice qué canción suena (Shazam). */
@Composable
private fun RecognizeDialog(onClose: () -> Unit, onPlay: (SongId.Match) -> Unit) {
    var attempt by remember { mutableStateOf(0) }
    var outcome by remember { mutableStateOf<SongId.Outcome?>(null) }
    LaunchedEffect(attempt) { outcome = null; outcome = SongId.listen() }
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose) {
        Column(Modifier.width(380.dp).clip(RoundedCornerShape(26.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(26.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            when (val o = outcome) {
                null -> {
                    val pulse = androidx.compose.animation.core.rememberInfiniteTransition()
                    val k by pulse.animateFloat(0.85f, 1.15f, androidx.compose.animation.core.infiniteRepeatable(tween(700), androidx.compose.animation.core.RepeatMode.Reverse))
                    Box(Modifier.size(110.dp).scale(k).clip(CircleShape).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Mic, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
                    }
                    Text(t("Escuchando…", "Listening…"), Modifier.padding(top = 18.dp), style = MaterialTheme.typography.titleLarge)
                    Text(t("Acerca el micrófono a la música", "Hold the microphone near the music"), Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                is SongId.Outcome.Found -> {
                    val img = rememberArt(o.match.art)
                    Box(Modifier.size(180.dp).clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceContainer)) { if (img != null) Image(img, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                    Text(o.match.title, Modifier.padding(top = 16.dp), style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(o.match.artist, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (o.match.album.isNotBlank()) Text(o.match.album, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(Modifier.padding(top = 18.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PillButton(t("Escuchar", "Listen"), Icons.Rounded.PlayArrow, { onPlay(o.match) })
                        PillButton(t("Otra vez", "Again"), Icons.Rounded.Refresh, { attempt++ }, primary = false)
                    }
                }
                else -> {
                    Icon(Icons.Rounded.MusicOff, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(if (o is SongId.Outcome.Failed) o.reason else t("No se ha reconocido la canción", "Couldn't recognize the song"), Modifier.padding(top = 14.dp), style = MaterialTheme.typography.titleMedium)
                    Row(Modifier.padding(top = 18.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PillButton(t("Reintentar", "Retry"), Icons.Rounded.Refresh, { attempt++ })
                        // Abre los permisos del micrófono de Windows (las apps de escritorio no pueden pedirlo con un aviso).
                        if (o is SongId.Outcome.Failed && o.mic && System.getProperty("os.name").orEmpty().startsWith("Windows")) PillButton(t("Permisos del micrófono", "Microphone permissions"), Icons.Rounded.Mic, {
                            runCatching { ProcessBuilder("cmd", "/c", "start", "", "ms-settings:privacy-microphone").start() }
                        }, primary = false)
                        PillButton(t("Cerrar", "Close"), null, onClose, primary = false)
                    }
                }
            }
        }
    }
}

private class TrackActions(val play: (List<YtMusic.Track>, Int) -> Unit, val radio: (YtMusic.Track) -> Unit, val open: (YtMusic.Collection) -> Unit)

private fun Modifier.onFocusChanged2(onFocus: (Boolean) -> Unit) = this.onFocusChanged { onFocus(it.isFocused) }

/** Carga algo una vez (y lo guarda para volver sin esperar). */
@Composable
private fun <T : Any> rememberLoad(key: String, cache: (() -> T?)? = null, store: ((T) -> Unit)? = null, load: suspend () -> T): Triple<T?, String?, () -> Unit> {
    @Suppress("UNCHECKED_CAST")
    var value by remember(key) { mutableStateOf(cache?.invoke() ?: YtmCache.pages[key] as? T) }
    var error by remember(key) { mutableStateOf<String?>(null) }
    var attempt by remember(key) { mutableStateOf(0) }
    LaunchedEffect(key, attempt) {
        if (value != null) return@LaunchedEffect
        error = null
        runCatching { load() }.onSuccess { value = it; if (store != null) store(it) else YtmCache.pages[key] = it }.onFailure { error = it.message ?: t("No se pudo cargar", "Couldn't load") }
    }
    return Triple(value, error) { value = null; attempt++ }
}

@Composable
private fun Loading(error: String?, retry: () -> Unit) {
    Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) {
        if (error == null) SpinningCookie(48.dp)
        else Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(12.dp)); PillButton(t("Reintentar", "Retry"), Icons.Rounded.Refresh, retry)
        }
    }
}

@Composable
private fun HomeFeed(a: TrackActions, onNav: (YtMusic.Nav) -> Unit) {
    val (home, err, retry) = rememberLoad("home", { YtmCache.home }, { YtmCache.home = it }) { YtMusic.home() }
    if (home == null) { Loading(err, retry); return }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 120.dp)) {
        itemsIndexed(home) { i, sh -> ShelfView(sh, a, onNav, Modifier.staggerIn(i)) }
    }
}

/**
 * 2.26 · «Tu música»: lo que has escuchado de YouTube Music en este ordenador (lo último y lo que más), y una mezcla
 * con canciones parecidas a tus favoritas.
 */
@Composable
private fun YourMusic(a: TrackActions) {
    val plays by PlayLog.plays.collectAsState()
    val scope = rememberCoroutineScope()
    var mixing by remember { mutableStateOf(false) }
    val yt = remember(plays) { plays.filter { YtMusic.idOf(Item(it.key, "", null, false)) != null } }
    fun track(p: PlayLog.Play) = YtMusic.Track(YtMusic.idOf(Item(p.key, "", null, false))!!, p.title, p.artist, thumb = p.art, durationSec = p.sec)
    val recent = remember(yt) { yt.asReversed().distinctBy { it.key }.take(30).map(::track) }
    val top = remember(yt) {
        val from = System.currentTimeMillis() - 30L * 24 * 3600 * 1000
        yt.filter { it.at >= from }.groupBy { it.key }.entries.sortedByDescending { it.value.size }.take(20).map { track(it.value.last()) }
    }
    if (recent.isEmpty()) {
        Box(Modifier.fillMaxSize().padding(40.dp), contentAlignment = Alignment.TopCenter) {
            Text(t("Aquí saldrá lo que escuches de YouTube Music en este ordenador.", "What you listen to on YouTube Music on this computer will show up here."), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 120.dp)) {
        item {
            Row(Modifier.padding(start = 32.dp, top = 10.dp, bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PillButton(if (mixing) t("Preparando…", "Preparing…") else t("Mezcla para ti", "Mix for you"), Icons.Rounded.AutoAwesome, {
                    if (mixing) return@PillButton
                    mixing = true
                    scope.launch {
                        // Canciones parecidas a 3 de tus más escuchadas, mezcladas con ellas (sin repetidas).
                        val seeds = (top.ifEmpty { recent }).shuffled().take(3)
                        val more = seeds.map { sd -> runCatching { YtMusic.radio(sd.id) }.getOrDefault(emptyList()).drop(1).take(12) }.flatten()
                        val all = (seeds + more).distinctBy { it.id }.let { l -> listOf(l.first()) + l.drop(1).shuffled() }
                        mixing = false
                        a.play(all, 0)
                    }
                })
                PillButton(t("Aleatorio", "Shuffle"), Icons.Rounded.Shuffle, { a.play(recent.shuffled(), 0) }, primary = false)
            }
        }
        if (top.size >= 3) {
            item { Text(t("Lo que más escuchas", "Your most played"), Modifier.padding(start = 32.dp, top = 14.dp, bottom = 6.dp), style = MaterialTheme.typography.titleLarge) }
            items(top.size) { i -> TrackRow(top, i, a, number = true) }
        }
        item { Text(t("Escuchado recientemente", "Recently played"), Modifier.padding(start = 32.dp, top = 18.dp, bottom = 6.dp), style = MaterialTheme.typography.titleLarge) }
        items(recent.size) { i -> TrackRow(recent, i, a) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExploreFeed(a: TrackActions, onNav: (YtMusic.Nav) -> Unit) {
    val (shelves, err, retry) = rememberLoad("explore", { YtmCache.explore }, { YtmCache.explore = it }) { YtMusic.explore() }
    if (shelves == null) { Loading(err, retry); return }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 120.dp)) {
        itemsIndexed(shelves) { i, sh -> ShelfView(sh, a, onNav, Modifier.staggerIn(i)) }
    }
}

@Composable
private fun FeedPage(nav: YtMusic.Nav, a: TrackActions, onNav: (YtMusic.Nav) -> Unit) {
    val (r, err, retry) = rememberLoad("feed:${nav.browseId}:${nav.params}") { YtMusic.feed(nav) }
    if (r == null) { Loading(err, retry); return }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 120.dp)) {
        item { Text(r.first, Modifier.padding(start = 32.dp, top = 10.dp, bottom = 4.dp), style = MaterialTheme.typography.headlineMedium) }
        itemsIndexed(r.second) { i, sh -> ShelfView(sh, a, onNav, Modifier.staggerIn(i)) }
        if (r.second.isEmpty()) item { Text(t("No hay nada aquí.", "Nothing here."), Modifier.padding(32.dp)) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ShelfView(sh: YtMusic.Shelf, a: TrackActions, onNav: (YtMusic.Nav) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.padding(top = 18.dp)) {
        if (sh.title.isNotBlank()) Row(Modifier.padding(start = 32.dp, end = 32.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(sh.title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (sh.tracks.size > 1) PillButton(t("Reproducir", "Play"), Icons.Rounded.PlayArrow, { a.play(sh.tracks, 0) }, primary = false)
            sh.more?.takeIf { sh.buttons.isEmpty() }?.let { m -> Spacer(Modifier.width(8.dp)); PillButton(t("Ver más", "More"), null, { onNav(m) }, primary = false) }
        }
        if (sh.buttons.isNotEmpty()) FlowRow(Modifier.padding(horizontal = 32.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            sh.buttons.forEach { b -> MoodChip(b) { onNav(b) } }
        }
        if (sh.tracks.isNotEmpty()) WRow(Modifier, contentPadding = PaddingValues(horizontal = 32.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            itemsIndexed(sh.tracks) { i, tr -> Card(tr.thumb, tr.title, tr.artists, if (tr.video) 16f / 9f else 1f, round = false, onClick = { a.play(sh.tracks, i) }, onRadio = { a.radio(tr) }, onNext = { Engine.playNext(tr.item()); Engine.notices.tryEmit(t("Se reproducirá a continuación", "Will play next")) }) }
        }
        if (sh.collections.isNotEmpty()) WRow(Modifier.padding(top = if (sh.tracks.isNotEmpty()) 14.dp else 0.dp), contentPadding = PaddingValues(horizontal = 32.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            itemsIndexed(sh.collections) { _, c -> Card(c.thumb, c.title, c.subtitle, 1f, round = c.kind == YtMusic.Kind.ARTIST, onClick = { a.open(c) }) }
        }
    }
}

@Composable
private fun MoodChip(b: YtMusic.Nav, onClick: () -> Unit) {
    val stripe = b.color?.let { Color(it.toInt() or 0xFF000000.toInt()) } ?: MaterialTheme.colorScheme.primary
    val source = remember { MutableInteractionSource() }
    val hover by source.collectIsHoveredAsState()
    val sc by animateFloatAsState(if (hover) 1.04f else 1f, spring(dampingRatio = 0.6f))
    Row(Modifier.scale(sc).width(196.dp).height(48.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh).hoverable(source).pointerHoverIcon(Hand).clickable(onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(6.dp).fillMaxHeight().background(stripe))
        Text(b.title, Modifier.padding(horizontal = 14.dp), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun Chip(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector?, selected: Boolean = false, onClick: () -> Unit) {
    Row(Modifier.height(34.dp).clip(CircleShape).background(if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh).pointerHoverIcon(Hand).clickable(onClick = onClick).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        icon?.let { Icon(it, null, Modifier.size(16.dp), tint = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant); Spacer(Modifier.width(6.dp)) }
        Text(text, style = MaterialTheme.typography.labelLarge, color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface, maxLines = 1)
    }
}

/** Tarjeta con carátula (canción, álbum, lista o artista redondo). Al pasar el ratón: reproducir, radio y "a continuación". */
@Composable
private fun Card(thumb: String?, title: String, subtitle: String, ratio: Float, round: Boolean, onClick: () -> Unit, onRadio: (() -> Unit)? = null, onNext: (() -> Unit)? = null) {
    val source = remember { MutableInteractionSource() }
    val hover by source.collectIsHoveredAsState()
    val sc by animateFloatAsState(if (hover) 1.04f else 1f, spring(dampingRatio = 0.6f, stiffness = 400f))
    val img = rememberArt(thumb)
    val w: Dp = if (ratio > 1.2f) 260.dp else 168.dp
    val shape = if (round) CircleShape else RoundedCornerShape(14.dp)
    Column(Modifier.width(w).hoverable(source).pointerHoverIcon(Hand).clickable(interactionSource = source, indication = null, onClick = onClick), horizontalAlignment = if (round) Alignment.CenterHorizontally else Alignment.Start) {
        Box(Modifier.scale(sc).fillMaxWidth().aspectRatio(ratio).clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
            if (img != null) Image(img, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else Icon(if (round) Icons.Rounded.Person else Icons.Rounded.MusicNote, null, Modifier.align(Alignment.Center).size(42.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            if (hover && !round) {
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0x99000000)))))
                Box(Modifier.align(Alignment.Center).size(48.dp).clip(CircleShape).background(Color(0xE6FFFFFF)), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.PlayArrow, null, tint = Color.Black) }
                Row(Modifier.align(Alignment.BottomEnd).padding(6.dp)) {
                    onNext?.let { RoundIcon(Icons.AutoMirrored.Rounded.QueueMusic, t("Reproducir a continuación", "Play next"), it, size = 32.dp, tint = Color.White) }
                    onRadio?.let { RoundIcon(Icons.Rounded.Radio, t("Radio de esta canción", "Song radio"), it, size = 32.dp, tint = Color.White) }
                }
            }
        }
        Text(title, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (subtitle.isNotBlank()) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Fila de canción en listas, álbumes y resultados. */
@Composable
private fun TrackRow(list: List<YtMusic.Track>, i: Int, a: TrackActions, number: Boolean = false) {
    val tr = list[i]
    val source = remember { MutableInteractionSource() }
    val hover by source.collectIsHoveredAsState()
    val cur = Engine.state.collectAsState().value.current?.location == tr.url
    val img = rememberArt(tr.thumb)
    Row(Modifier.padding(horizontal = 24.dp).widthIn(max = 1100.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp))
        .background(when { cur -> MaterialTheme.colorScheme.primary.copy(alpha = 0.14f); hover -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.05f); else -> Color.Transparent })
        .hoverable(source).pointerHoverIcon(Hand).clickable { a.play(list, i) }.padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (number) Text("${i + 1}", Modifier.width(32.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Box(Modifier.size(48.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
            if (img != null) Image(img, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            if (hover) Box(Modifier.fillMaxSize().background(Color(0x88000000)), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.PlayArrow, null, tint = Color.White) }
        }
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(tr.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = if (cur) FontWeight.SemiBold else FontWeight.Normal, color = if (cur) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
            Text(listOf(tr.artists, tr.album).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { if (tr.video) t("Vídeo", "Video") else t("Canción", "Song") }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (hover) {
            RoundIcon(Icons.AutoMirrored.Rounded.QueueMusic, t("Reproducir a continuación", "Play next"), { Engine.playNext(tr.item()); Engine.notices.tryEmit(t("Se reproducirá a continuación", "Will play next")) }, size = 34.dp)
            RoundIcon(Icons.Rounded.AddToQueue, t("Añadir a la cola", "Add to queue"), { Engine.enqueue(listOf(tr.item())); Engine.notices.tryEmit(t("Añadida a la cola", "Added to the queue")) }, size = 34.dp)
            if (Jam.ui.collectAsState().value != null) RoundIcon(Icons.Rounded.Groups, t("Añadir al Jam", "Add to the Jam"), { Jam.add(tr.item()) }, size = 34.dp)
            RoundIcon(Icons.Rounded.Radio, t("Radio de esta canción", "Song radio"), { a.radio(tr) }, size = 34.dp)
            RoundIcon(Icons.Rounded.Download, t("Descargar", "Download"), { kotlinx.coroutines.GlobalScope.launch { Resolver.download(tr.url, true) }; Engine.notices.tryEmit(t("Descargando en Música\\ZeroPlayer", "Downloading to Music\\ZeroPlayer")) }, size = 34.dp)
        }
        if (tr.durationSec > 0) Text(formatTime(tr.durationSec * 1000), Modifier.padding(start = 8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SearchResults(d: YtmDest.Search, a: TrackActions, onFilter: (String?) -> Unit) {
    val (r, err, retry) = rememberLoad("search:${d.query}:${d.params}") { YtMusic.search(d.query, d.params) }
    if (r == null) { Loading(err, retry); return }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 120.dp)) {
        if (r.filters.isNotEmpty()) item {
            WRow(Modifier, contentPadding = PaddingValues(horizontal = 32.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item { Chip(t("Todo", "All"), null, d.params == null) { onFilter(null) } }
                itemsIndexed(r.filters) { _, (name, p) -> Chip(name, null, d.params == p) { onFilter(p) } }
            }
        }
        if (r.collections.isNotEmpty()) item {
            WRow(Modifier.padding(top = 8.dp, bottom = 10.dp), contentPadding = PaddingValues(horizontal = 32.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                itemsIndexed(r.collections) { _, c -> Card(c.thumb, c.title, c.subtitle, 1f, round = c.kind == YtMusic.Kind.ARTIST, onClick = { a.open(c) }) }
            }
        }
        if (r.tracks.isNotEmpty()) item {
            Row(Modifier.padding(start = 32.dp, end = 32.dp, top = 10.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(t("Canciones", "Songs"), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                PillButton(t("Reproducir todo", "Play all"), Icons.Rounded.PlayArrow, { a.play(r.tracks, 0) }, primary = false)
            }
        }
        // Al tocar una canción buscada suena ella y detrás canciones parecidas (como en la app de YouTube Music);
        // antes la cola eran todos los resultados, que mezclan cosas que no tienen nada que ver.
        val one = TrackActions({ l, i -> a.play(listOf(l[i]), 0) }, a.radio, a.open)
        itemsIndexed(r.tracks) { i, _ -> TrackRow(r.tracks, i, one) }
        if (r.tracks.isEmpty() && r.collections.isEmpty()) item { Text(t("No hay resultados.", "No results."), Modifier.padding(32.dp)) }
    }
}

/** Cabecera grande de álbum, lista o artista: carátula, título y botones. */
@Composable
private fun PageHeader(thumb: String?, title: String, subtitle: String, round: Boolean, tracks: List<YtMusic.Track>, a: TrackActions) {
    val img = rememberArt(thumb)
    Box(Modifier.fillMaxWidth().height(260.dp)) {
        if (img != null) Image(img, null, Modifier.fillMaxSize().blur(60.dp), contentScale = ContentScale.Crop, alpha = 0.45f)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, MaterialTheme.colorScheme.background))))
        Row(Modifier.align(Alignment.BottomStart).padding(horizontal = 32.dp, vertical = 16.dp), verticalAlignment = Alignment.Bottom) {
            Box(Modifier.size(200.dp).clip(if (round) CircleShape else RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
                if (img != null) Image(img, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
            Column(Modifier.padding(start = 24.dp, bottom = 6.dp)) {
                Text(title, style = MaterialTheme.typography.displaySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (subtitle.isNotBlank()) Text(subtitle, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                if (tracks.isNotEmpty()) Text("${tracks.size} " + t("canciones", "songs") + tracks.sumOf { it.durationSec }.takeIf { it > 0 }?.let { " · " + formatTime(it * 1000) }.orEmpty(), Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PillButton(t("Reproducir", "Play"), Icons.Rounded.PlayArrow, { a.play(tracks, 0) }, enabled = tracks.isNotEmpty())
                    PillButton(t("Aleatorio", "Shuffle"), Icons.Rounded.Shuffle, { a.play(tracks.shuffled(), 0) }, primary = false, enabled = tracks.size > 1)
                    tracks.firstOrNull()?.let { f -> PillButton(t("Radio", "Radio"), Icons.Rounded.Radio, { a.radio(f) }, primary = false) }
                }
            }
        }
    }
}

@Composable
private fun CollectionPage(c: YtMusic.Collection, a: TrackActions) {
    val (p, err, retry) = rememberLoad("page:${c.browseId}") { YtMusic.page(c.browseId, 600) }
    if (p == null) { Loading(err, retry); return }
    val album = c.kind == YtMusic.Kind.ALBUM
    LazyColumn(Modifier.fillMaxSize(), state = rememberLazyListState(), contentPadding = PaddingValues(bottom = 120.dp)) {
        item { PageHeader(p.thumb ?: c.thumb, p.title.ifBlank { c.title }, p.subtitle.ifBlank { c.subtitle }, false, p.tracks, a) }
        itemsIndexed(p.tracks) { i, _ -> TrackRow(p.tracks, i, a, number = album) }
        if (p.tracks.isEmpty()) item { Text(t("Esta lista está vacía.", "This list is empty."), Modifier.padding(32.dp)) }
    }
}

@Composable
private fun ArtistPage(c: YtMusic.Collection, a: TrackActions, onNav: (YtMusic.Nav) -> Unit) {
    val (r, err, retry) = rememberLoad("artist:${c.browseId}") { YtMusic.artist(c.browseId) }
    if (r == null) { Loading(err, retry); return }
    val (p, cols) = r
    val name = p.title.ifBlank { c.title }
    // Todas sus canciones (no solo las más escuchadas) y, al reproducir, la cola sigue solo con canciones suyas.
    @Suppress("UNCHECKED_CAST")
    var all by remember(c.browseId) { mutableStateOf(YtmCache.pages["songs:${c.browseId}"] as? List<YtMusic.Track>) }
    LaunchedEffect(c.browseId) {
        all?.let { Engine.artistSongsLoaded(name, it); return@LaunchedEffect }
        val l = runCatching { YtMusic.artistSongs(c.browseId, name, p.tracks) }.getOrDefault(p.tracks)
        all = l; YtmCache.pages["songs:${c.browseId}"] = l; Engine.artistSongsLoaded(name, l)
    }
    val songs = all ?: p.tracks
    val mine = remember(a, name) { TrackActions({ l, i -> Engine.playArtist(name, l, i, c.browseId) }, a.radio, a.open) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 120.dp)) {
        item { PageHeader(p.thumb ?: c.thumb, name, if (all == null) t("Artista · buscando todas sus canciones…", "Artist · finding all their songs…") else t("Artista · la cola sigue solo con canciones suyas", "Artist · the queue keeps to their songs only"), true, songs, mine) }
        if (songs.isNotEmpty()) item { Text(t("Canciones", "Songs"), Modifier.padding(start = 32.dp, top = 6.dp, bottom = 6.dp), style = MaterialTheme.typography.titleLarge) }
        itemsIndexed(songs.take(30)) { i, _ -> TrackRow(songs, i, mine) }
        // Estanterías de su página tal cual (álbumes, sencillos, listas…), cada una con «Ver más» para verlas todas.
        val shelves = YtMusic.artistShelvesOf[c.browseId].orEmpty()
        if (shelves.isNotEmpty()) {
            items(shelves.size) { i -> ShelfView(shelves[i], a, onNav) }
            return@LazyColumn
        }
        val groups = cols.groupBy { it.kind }
        listOf(YtMusic.Kind.ALBUM to t("Álbumes y sencillos", "Albums & singles"), YtMusic.Kind.PLAYLIST to t("Listas", "Playlists"), YtMusic.Kind.ARTIST to t("A los fans también les gusta", "Fans also like")).forEach { (k, title) ->
            val l = groups[k].orEmpty()
            if (l.isNotEmpty()) item {
                Text(title, Modifier.padding(start = 32.dp, top = 22.dp, bottom = 10.dp), style = MaterialTheme.typography.titleLarge)
                WRow(Modifier, contentPadding = PaddingValues(horizontal = 32.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    itemsIndexed(l) { _, x -> Card(x.thumb, x.title, x.subtitle, 1f, round = x.kind == YtMusic.Kind.ARTIST, onClick = { a.open(x) }) }
                }
            }
        }
    }
}

/** Fila horizontal que también se mueve con la rueda del ratón. */
@Composable
private fun WRow(modifier: Modifier, contentPadding: PaddingValues, horizontalArrangement: Arrangement.Horizontal, content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    val st = rememberLazyListState()
    val scope = rememberCoroutineScope()
    LazyRow(modifier.wheelRow(st, scope), st, contentPadding = contentPadding, horizontalArrangement = horizontalArrangement, content = content)
}
