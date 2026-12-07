package dev.xito.player.tv

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.IconButton
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import dev.xito.player.data.I18n
import dev.xito.player.data.Prefs
import dev.xito.player.data.Updater
import dev.xito.player.features.AudioViz
import dev.xito.player.features.MusicHistory
import dev.xito.player.features.MusicLists
import dev.xito.player.playback.Player
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.sin

// ================================================================== Carátula al ritmo de la música (opcional)

object TvBeat {
    private val on = kotlinx.coroutines.flow.MutableStateFlow(Prefs.getString("tvBeat") == "1")
    val enabled: kotlinx.coroutines.flow.StateFlow<Boolean> = on
    fun set(v: Boolean) { on.value = v; Prefs.putString("tvBeat", if (v) "1" else "0") }
}

/**
 * Cuánto crece la carátula ahora mismo (1 = nada): da un pequeño salto con cada golpe de los graves.
 * Escucha el sonido que sale de ZeroPlayer (Android pide el permiso de micrófono para eso, aunque no graba nada).
 */
@Composable
fun rememberBeat(enabled: Boolean): Float {
    val scale = remember { Animatable(1f) }
    if (enabled) {
        DisposableEffect(Unit) { AudioViz.acquire(); onDispose { AudioViz.release() } }
        LaunchedEffect(Unit) {
            var avg = 0f
            var last = 0L
            AudioViz.bands.collect { b ->
                if (!Player.state.value.playing || b.size < 8) return@collect
                var bass = 0f
                for (i in 0 until 8) bass += b[i]
                bass /= 8f
                val now = android.os.SystemClock.uptimeMillis()
                if (bass > 0.28f && bass > avg * 1.16f && now - last > 260) {
                    last = now
                    val kick = ((bass - avg).coerceIn(0.03f, 0.25f) * 0.35f).coerceIn(0.025f, 0.075f)
                    launch {
                        scale.animateTo(1f + kick, tween(70, easing = FastOutSlowInEasing))
                        scale.animateTo(1f, spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessLow))
                    }
                }
                avg = avg * 0.92f + bass * 0.08f
            }
        }
    } else LaunchedEffect(Unit) { scale.snapTo(1f) }
    return scale.value
}

// ================================================================== Barrita de lo que suena

/** Abajo de todas las pantallas, como en el móvil: lo que suena, con pausa y siguiente. OK abre el reproductor. */
@Composable
fun TvMiniBar(onOpen: () -> Unit) {
    val state by Player.state.collectAsState()
    val pos by Player.position.collectAsState()
    val beatOn by TvBeat.enabled.collectAsState()
    val cur = state.current ?: return
    val beat = rememberBeat(beatOn && (!cur.isVideo || state.asAudio))
    Row(
        Modifier.fillMaxWidth().padding(start = 40.dp, end = 40.dp, bottom = 14.dp, top = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            onClick = onOpen,
            modifier = Modifier.weight(1f).height(76.dp),
            shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(22.dp)),
            colors = ClickableSurfaceDefaults.colors(containerColor = Color(0xFF16201D), focusedContainerColor = Color(0xFF22332D)),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.02f),
            border = ClickableSurfaceDefaults.border(focusedBorder = androidx.tv.material3.Border(androidx.compose.foundation.BorderStroke(2.dp, TvGreen), shape = RoundedCornerShape(22.dp))),
        ) {
            Box(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(52.dp).graphicsLayer { scaleX = beat; scaleY = beat }.clip(RoundedCornerShape(12.dp)).background(Color(0xFF1B2421)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.MusicNote, null, Modifier.size(24.dp), tint = Color(0x55FFFFFF))
                        AsyncImage(cur.art, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    }
                    Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                        Text(cur.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium, color = Color.White)
                        Text(
                            listOf(cur.artist, if (state.playing) "" else I18n.L("En pausa")).filter { it.isNotBlank() }.joinToString(" · "),
                            maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, color = Color(0xB3FFFFFF),
                        )
                    }
                    Text(I18n.L("OK: abrir"), style = MaterialTheme.typography.bodySmall, color = Color(0x80FFFFFF))
                }
                if (state.duration > 0 && !cur.live) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).background(Color(0x33FFFFFF))) {
                    Box(Modifier.fillMaxWidth((pos.toFloat() / state.duration).coerceIn(0f, 1f)).height(3.dp).background(TvGreen))
                }
            }
        }
        Spacer(Modifier.width(12.dp))
        IconButton(onClick = { Player.previous() }) { Icon(Icons.Rounded.SkipPrevious, I18n.L("Anterior")) }
        IconButton(onClick = { Player.toggle() }, modifier = Modifier.size(56.dp)) {
            Icon(if (state.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, I18n.L("Reproducir o pausar"), Modifier.size(30.dp))
        }
        IconButton(onClick = { Player.next() }) { Icon(Icons.Rounded.SkipNext, I18n.L("Siguiente")) }
    }
}

// ================================================================== Para ti (YouTube Music)

/** Tu mezcla, lo escuchado hace poco, tus favoritas olvidadas, tus artistas y tus listas (como en el móvil). */
@Composable
fun TvForYou(onOpenPlayer: () -> Unit) {
    val history by MusicHistory.items.collectAsState()
    val lists by MusicLists.lists.collectAsState()
    val scope = rememberCoroutineScope()
    var mixing by remember { mutableStateOf(false) }
    val recent = remember(history) { MusicHistory.recent(20) }
    val forgotten = remember(history) { MusicHistory.forgotten(15) }
    val artists = remember(history) { runCatching { MusicHistory.stats().topArtists.take(12) }.getOrDefault(emptyList()) }
    Column {
        if (history.isNotEmpty()) {
            TvTitle(I18n.L("Para ti"))
            Row(Modifier.padding(horizontal = 48.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                Card(
                    onClick = {
                        if (mixing) return@Card
                        mixing = true
                        scope.launch {
                            val mix = runCatching { MusicHistory.mix() }.getOrDefault(emptyList())
                            mixing = false
                            if (mix.isEmpty()) Player.notices.tryEmit(I18n.L("No se pudo hacer la mezcla ahora (¿sin conexión?)"))
                            else { tvPlay(mix.map { it.entry() }, 0); onOpenPlayer() }
                        }
                    },
                    modifier = Modifier.width(520.dp).height(140.dp),
                    shape = CardDefaults.shape(RoundedCornerShape(28.dp)),
                    scale = CardDefaults.scale(focusedScale = 1.04f),
                    border = CardDefaults.border(focusedBorder = androidx.tv.material3.Border(androidx.compose.foundation.BorderStroke(3.dp, Color.White), shape = RoundedCornerShape(28.dp))),
                    colors = CardDefaults.colors(containerColor = Color.Transparent),
                ) {
                    Row(
                        Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF19C37D), Color(0xFF0B6E8E)))).padding(20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(96.dp)) {
                            recent.take(3).forEachIndexed { i, t ->
                                AsyncImage(t.thumb ?: t.entry().thumb, null, Modifier.padding(start = (i * 14).dp, top = (i * 9).dp).size(64.dp).clip(RoundedCornerShape(14.dp)), contentScale = ContentScale.Crop)
                            }
                        }
                        Column(Modifier.weight(1f).padding(start = 18.dp)) {
                            Text(I18n.L("Tu mezcla"), style = MaterialTheme.typography.headlineSmall, color = Color.White, fontWeight = FontWeight.Bold)
                            Text(
                                if (mixing) I18n.L("Preparando canciones para ti…") else I18n.L("Canciones nuevas parecidas a lo que más escuchas, mezcladas con tus favoritas"),
                                style = MaterialTheme.typography.bodyMedium, color = Color(0xD9FFFFFF), maxLines = 2,
                            )
                        }
                        Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(34.dp), tint = Color.White)
                    }
                }
            }
            TvRow(I18n.L("Escuchado hace poco"), recent, { "h" + it.id }) { t -> SongCard(t) { tvPlaySong(scope, t); onOpenPlayer() } }
            if (forgotten.size >= 3) TvRow(I18n.L("Olvidadas favoritas"), forgotten, { "f" + it.id }) { t ->
                SongCard(t) { tvPlay(forgotten.map { it.entry() }, forgotten.indexOf(t)); onOpenPlayer() }
            }
            if (artists.size >= 3) TvRow(I18n.L("Tus artistas más escuchados"), artists, { "a" + it.name }) { a ->
                TvCard(a.name, I18n.L("{0} escuchas", a.plays.toString()), a.thumb ?: a.top.thumb, width = 200.dp, ratio = 1f, placeholder = Icons.Rounded.Person) {
                    tvPlaySong(scope, a.top); onOpenPlayer()
                }
            }
        }
        if (lists.isNotEmpty()) TvRow(I18n.L("Tus listas"), lists, { "l" + it.id }) { l ->
            TvCard(l.name, "${l.tracks.size} ${I18n.L("canciones")}", l.thumb ?: l.tracks.firstOrNull()?.thumb, width = 200.dp, ratio = 1f, placeholder = Icons.Rounded.QueueMusic) {
                if (l.tracks.isNotEmpty()) { tvPlay(l.tracks.map { it.entry() }, 0); onOpenPlayer() }
            }
        }
    }
}

// ================================================================== Versión nueva (con animación)

/** En el inicio, cuando hay una versión nueva: una tarjeta que brilla y se mueve para que se vea. */
@Composable
fun TvUpdateCard() {
    val context = LocalContext.current
    val u by Updater.state.collectAsState()
    val scope = rememberCoroutineScope()
    val text = when (val s = u) {
        is Updater.State.Available -> I18n.L("Versión nueva: {0}", s.version) to I18n.L("Pulsa OK para descargarla")
        is Updater.State.Downloading -> I18n.L("Descargando la versión nueva…") to I18n.L("{0} %", (s.progress * 100).toInt().toString())
        is Updater.State.Ready -> I18n.L("Versión nueva lista") to I18n.L("Pulsa OK para instalarla")
        else -> return
    }
    val t = rememberInfiniteTransition(label = "upd")
    val shine by t.animateFloat(-0.4f, 1.4f, infiniteRepeatable(tween(2600, easing = LinearEasing)), label = "shine")
    val bob by t.animateFloat(0f, 1f, infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "bob")
    Card(
        onClick = {
            when (val s = u) {
                is Updater.State.Available -> Updater.startDownload(context)
                is Updater.State.Ready -> if (Updater.canInstall(context)) Updater.install(context, s.file) else Updater.askInstallPermission(context)
                else -> scope.launch { Updater.check(manual = true, context = context) }
            }
        },
        modifier = Modifier.padding(start = 48.dp, end = 48.dp, top = 8.dp).width(640.dp).height(96.dp),
        shape = CardDefaults.shape(RoundedCornerShape(26.dp)),
        scale = CardDefaults.scale(focusedScale = 1.03f),
        border = CardDefaults.border(focusedBorder = androidx.tv.material3.Border(androidx.compose.foundation.BorderStroke(3.dp, Color.White), shape = RoundedCornerShape(26.dp))),
        colors = CardDefaults.colors(containerColor = Color.Transparent),
    ) {
        Box(Modifier.fillMaxSize()) {
            Canvas(Modifier.fillMaxSize()) {
                drawRect(Brush.linearGradient(listOf(Color(0xFF0F5C43), Color(0xFF19C37D), Color(0xFF0F5C43))))
                val x = size.width * shine
                drawRect(Brush.linearGradient(listOf(Color.Transparent, Color(0x55FFFFFF), Color.Transparent), start = Offset(x - 160f, 0f), end = Offset(x + 160f, size.height)))
            }
            Row(Modifier.fillMaxSize().padding(horizontal = 22.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(54.dp).graphicsLayer { translationY = -6f * bob; rotationZ = (bob - 0.5f) * 10f }.clip(CircleShape).background(Color.White), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.SystemUpdate, null, Modifier.size(30.dp), tint = Color(0xFF0F5C43))
                }
                Column(Modifier.padding(start = 18.dp)) {
                    Text(text.first, style = MaterialTheme.typography.titleLarge, color = Color.White, fontWeight = FontWeight.Bold)
                    Text(text.second, style = MaterialTheme.typography.bodyMedium, color = Color(0xE6FFFFFF))
                }
            }
        }
    }
}

/**
 * Recién actualizada: pantalla de «¡Novedades!» con el logo que aparece con un salto, destellos alrededor y la
 * lista de lo nuevo apareciendo poco a poco. OK la cierra.
 */
@Composable
fun TvWhatsNew(version: String, body: String, onClose: () -> Unit) {
    val (title, items) = remember(body) { Updater.notesFor(body) }
    val pop = remember { Animatable(0f) }
    val shown = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        pop.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessLow))
        shown.animateTo(items.size.toFloat().coerceAtLeast(1f), tween(260 * items.size.coerceAtLeast(1), easing = LinearEasing))
    }
    val t = rememberInfiniteTransition(label = "wn")
    val spin by t.animateFloat(0f, 360f, infiniteRepeatable(tween(14000, easing = LinearEasing)), label = "spin")
    val glow by t.animateFloat(0.6f, 1f, infiniteRepeatable(tween(1400), RepeatMode.Reverse), label = "glow")
    val focus = remember { FocusRequester() }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Brush.radialGradient(listOf(Color(0xFF123B2D), Color(0xF2050A08)))), contentAlignment = Alignment.Center) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 96.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(300.dp), contentAlignment = Alignment.Center) {
                    // Destellos girando alrededor del logo.
                    Canvas(Modifier.fillMaxSize().graphicsLayer { rotationZ = spin; alpha = pop.value.coerceIn(0f, 1f) }) {
                        val c = Offset(size.width / 2, size.height / 2)
                        for (i in 0 until 12) {
                            val a = Math.toRadians(i * 30.0)
                            val r = size.minDimension * (if (i % 2 == 0) 0.46f else 0.38f)
                            drawCircle(if (i % 3 == 0) Color(0xFF5DF2B0) else Color(0xCCFFFFFF), radius = if (i % 2 == 0) 7f else 4.5f,
                                center = Offset(c.x + (r * cos(a)).toFloat(), c.y + (r * sin(a)).toFloat()))
                        }
                    }
                    Box(
                        Modifier.size(170.dp).graphicsLayer { scaleX = pop.value * glow.coerceAtLeast(0.94f); scaleY = pop.value * glow.coerceAtLeast(0.94f) }
                            .clip(RoundedCornerShape(44.dp)).background(Brush.linearGradient(listOf(Color(0xFF2FEFA6), Color(0xFF07805B)))),
                        contentAlignment = Alignment.Center,
                    ) {
                        AsyncImage(dev.xito.player.R.drawable.ic_logo, null, Modifier.size(120.dp))
                    }
                }
                Column(Modifier.padding(start = 64.dp).weight(1f)) {
                    Text(I18n.L("¡ZeroPlayer TV se ha actualizado!"), style = MaterialTheme.typography.displaySmall, color = Color.White, fontWeight = FontWeight.Bold)
                    Text(I18n.L("Versión {0}", version) + if (title.isNotBlank()) " · $title" else "", Modifier.padding(top = 6.dp, bottom = 18.dp),
                        style = MaterialTheme.typography.titleLarge, color = TvGreen)
                    LazyColumn(Modifier.height(320.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(items.size) { i ->
                            val a = (shown.value - i).coerceIn(0f, 1f)
                            Row(Modifier.graphicsLayer { alpha = a; translationX = (1f - a) * 60f }) {
                                Text("•", Modifier.padding(end = 10.dp), style = MaterialTheme.typography.titleMedium, color = TvGreen)
                                Text(items[i], style = MaterialTheme.typography.titleMedium, color = Color(0xE6FFFFFF))
                            }
                        }
                    }
                    Spacer(Modifier.height(18.dp))
                    TvButton(I18n.L("¡Vamos!"), Icons.Rounded.PlayArrow, Modifier.focusRequester(focus)) { onClose() }
                }
            }
        }
    }
    LaunchedEffect(Unit) { delay(300); runCatching { focus.requestFocus() } }
}
