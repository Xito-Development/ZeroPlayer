package dev.xito.player.tv

import dev.xito.player.features.rememberBeat
import androidx.compose.ui.graphics.graphicsLayer
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.tv.material3.Icon
import androidx.tv.material3.IconButton
import androidx.tv.material3.IconButtonDefaults
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import dev.xito.player.data.I18n
import dev.xito.player.data.formatTime
import dev.xito.player.playback.Player
import kotlinx.coroutines.delay
import org.videolan.libvlc.util.VLCVideoLayout

/**
 * Reproductor a pantalla completa para el mando:
 *  · OK: pausa/sigue (y enseña los controles) · izquierda/derecha: −10 s / +10 s (mantener: más rápido)
 *  · arriba/abajo con los controles ocultos: cambia de canal en la TV en directo; si no, enseña los controles
 *  · Atrás: oculta los controles; con ellos ocultos, sale (un vídeo se pausa; la música sigue sonando)
 */
@Composable
fun TvPlayer(onClose: () -> Unit) {
    val context = LocalContext.current
    val state by Player.state.collectAsState()
    val position by Player.position.collectAsState()
    val sender by TvReceiver.sender.collectAsState()
    val cur = state.current
    var controls by remember { mutableStateOf(true) }
    var tracks by remember { mutableStateOf(false) }
    var poke by remember { mutableIntStateOf(0) }
    var seekPreview by remember { mutableLongStateOf(-1L) }
    val root = remember { FocusRequester() }
    val playButton = remember { FocusRequester() }
    val video = cur != null && cur.isVideo && !state.asAudio

    // Mientras suena un vídeo, la pantalla no se apaga.
    DisposableEffect(state.playing, video) {
        (context as? TvActivity)?.keepScreenOn(state.playing && video)
        onDispose { (context as? TvActivity)?.keepScreenOn(false) }
    }
    // Los controles se esconden solos a los 5 s (si está sonando).
    LaunchedEffect(controls, poke, state.playing) {
        if (controls && state.playing && !tracks) { delay(5000); controls = false; runCatching { root.requestFocus() } }
    }
    LaunchedEffect(controls) { if (controls) runCatching { playButton.requestFocus() } else runCatching { root.requestFocus() } }
    LaunchedEffect(seekPreview) { if (seekPreview >= 0) { delay(700); Player.seekTo(seekPreview); seekPreview = -1 } }
    if (cur == null) { LaunchedEffect(Unit) { onClose() }; return }

    fun close() {
        if (video) Player.pause()
        onClose()
    }
    BackHandler {
        when {
            tracks -> tracks = false
            controls && state.playing -> controls = false
            else -> close()
        }
    }

    fun seekStep(forward: Boolean, repeat: Int) {
        if (cur.live || !state.seekable) return
        val step = when { repeat > 20 -> 60_000L; repeat > 6 -> 30_000L; else -> 10_000L }
        val base = if (seekPreview >= 0) seekPreview else position
        val max = if (state.duration > 0) state.duration - 1000 else Long.MAX_VALUE
        seekPreview = (base + if (forward) step else -step).coerceIn(0, max)
    }

    Box(
        Modifier.fillMaxSize().background(Color.Black).focusRequester(root).focusable()
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val code = e.key.nativeKeyCode
                val repeat = e.nativeKeyEvent.repeatCount
                // Teclas multimedia (mando de Fire TV, de Android TV o un teclado): siempre.
                when (code) {
                    KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK -> { Player.toggle(); controls = true; poke++; return@onPreviewKeyEvent true }
                    KeyEvent.KEYCODE_MEDIA_PLAY -> { Player.play(); return@onPreviewKeyEvent true }
                    KeyEvent.KEYCODE_MEDIA_PAUSE -> { Player.pause(); controls = true; return@onPreviewKeyEvent true }
                    KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { seekStep(true, repeat); controls = true; poke++; return@onPreviewKeyEvent true }
                    KeyEvent.KEYCODE_MEDIA_REWIND -> { seekStep(false, repeat); controls = true; poke++; return@onPreviewKeyEvent true }
                    KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_CHANNEL_UP -> { Player.next(); return@onPreviewKeyEvent true }
                    KeyEvent.KEYCODE_MEDIA_PREVIOUS, KeyEvent.KEYCODE_CHANNEL_DOWN -> { Player.previous(); return@onPreviewKeyEvent true }
                    KeyEvent.KEYCODE_CAPTIONS, KeyEvent.KEYCODE_MENU -> { tracks = !tracks; controls = true; return@onPreviewKeyEvent true }
                }
                if (controls || tracks) { poke++; return@onPreviewKeyEvent false } // con controles, las flechas mueven el foco
                when (code) {
                    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> { Player.toggle(); controls = true; true }
                    KeyEvent.KEYCODE_DPAD_LEFT -> { seekStep(false, repeat); true }
                    KeyEvent.KEYCODE_DPAD_RIGHT -> { seekStep(true, repeat); true }
                    KeyEvent.KEYCODE_DPAD_UP -> { if (cur.live) Player.previous() else controls = true; true }
                    KeyEvent.KEYCODE_DPAD_DOWN -> { if (cur.live) Player.next() else controls = true; true }
                    else -> false
                }
            },
    ) {
        if (video) {
            AndroidView(
                factory = { c -> VLCVideoLayout(c).also { Player.attach(it, textureView = false) } },
                modifier = Modifier.fillMaxSize(),
                onRelease = { Player.detach(it) },
            )
        } else {
            // Música: carátula grande sobre su propia imagen desenfocada.
            AsyncImage(cur.art, null, Modifier.fillMaxSize().blur(60.dp), contentScale = ContentScale.Crop, alpha = 0.45f)
            // Arriba, para que los controles de abajo no tapen la carátula.
            Row(Modifier.fillMaxSize().padding(start = 80.dp, end = 80.dp, top = 40.dp, bottom = if (controls) 250.dp else 40.dp), verticalAlignment = Alignment.CenterVertically) {
                val beatOn by TvBeat.enabled.collectAsState()
                val beat = rememberBeat(beatOn)
                Box(Modifier.size(if (controls) 230.dp else 340.dp).graphicsLayer { scaleX = beat; scaleY = beat }.clip(RoundedCornerShape(28.dp)).background(Color(0xFF1B2421)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.MusicNote, null, Modifier.size(120.dp), tint = Color(0x55FFFFFF))
                    AsyncImage(cur.art, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                }
                Column(Modifier.padding(start = 56.dp)) {
                    Text(cur.title, style = MaterialTheme.typography.displaySmall, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(cur.artist, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.headlineSmall, color = Color(0xCCFFFFFF), maxLines = 1)
                    state.nowPlaying?.let { Text(it, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleMedium, color = TvGreen, maxLines = 1) }
                }
            }
        }

        // Cargando / error
        if (state.loading) Box(Modifier.align(Alignment.Center)) {
            androidx.compose.material3.CircularProgressIndicator(Modifier.size(64.dp), color = TvGreen, strokeWidth = 5.dp)
        }
        if (state.error) Column(Modifier.align(Alignment.Center).clip(RoundedCornerShape(24.dp)).background(Color(0xCC000000)).padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(state.errorText ?: I18n.L("No se puede reproducir"), style = MaterialTheme.typography.titleLarge, color = Color.White)
            Spacer(Modifier.height(16.dp))
            TvButton(I18n.L("Reintentar"), Icons.Rounded.Refresh) { Player.retry() }
        }
        // Al saltar con las flechas, se ve adónde se va.
        if (seekPreview >= 0) Text(
            formatTime(seekPreview) + " / " + formatTime(state.duration),
            Modifier.align(Alignment.TopCenter).padding(top = 48.dp).clip(RoundedCornerShape(50)).background(Color(0xCC000000)).padding(horizontal = 28.dp, vertical = 12.dp),
            style = MaterialTheme.typography.headlineSmall, color = Color.White,
        )

        AnimatedVisibility(controls, Modifier.align(Alignment.BottomCenter), enter = fadeIn(), exit = fadeOut()) {
            Column(
                Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xE6000000)))).padding(start = 64.dp, end = 64.dp, top = 80.dp, bottom = 40.dp),
            ) {
                sender?.let { who ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 10.dp)) {
                        Icon(Icons.Rounded.Cast, null, Modifier.size(20.dp), tint = TvGreen)
                        Text(I18n.L("Enviado desde {0}", who), Modifier.padding(start = 8.dp), style = MaterialTheme.typography.bodyMedium, color = TvGreen)
                    }
                }
                if (video) {
                    Text(cur.title, style = MaterialTheme.typography.headlineMedium, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (cur.artist.isNotBlank() || state.nowPlaying != null) Text(state.nowPlaying ?: cur.artist, style = MaterialTheme.typography.titleMedium, color = Color(0xCCFFFFFF), maxLines = 1)
                }
                if (!cur.live && state.duration > 0) {
                    val shown = if (seekPreview >= 0) seekPreview else position
                    // Barra «Mar» (como la de la notificación de One UI): ola mientras suena, lisa en pausa.
                    dev.xito.player.ui.components.SeaBar((shown / state.duration.toFloat()).coerceIn(0f, 1f), state.playing && seekPreview < 0,
                        Modifier.padding(top = 12.dp), color = TvGreen, track = Color(0x44FFFFFF), stroke = 6.dp)
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                        Text(formatTime(shown), color = Color.White, style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.weight(1f))
                        Text(formatTime(state.duration), color = Color.White, style = MaterialTheme.typography.bodyMedium)
                    }
                } else if (cur.live) {
                    Text("● " + I18n.L("En directo"), Modifier.padding(top = 12.dp), color = Color(0xFFFF5A5A), style = MaterialTheme.typography.titleSmall)
                }
                Row(Modifier.padding(top = 18.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
                    TvRound(Icons.Rounded.SkipPrevious, I18n.L("Anterior")) { Player.previous(); poke++ }
                    if (!cur.live) TvRound(Icons.Rounded.Replay10, I18n.L("Atrás 10 s")) { Player.seekBy(-10_000); poke++ }
                    TvRound(if (state.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, I18n.L("Reproducir o pausar"), big = true, modifier = Modifier.focusRequester(playButton)) { Player.toggle(); poke++ }
                    if (!cur.live) TvRound(Icons.Rounded.Forward10, I18n.L("Adelante 10 s")) { Player.seekBy(10_000); poke++ }
                    TvRound(Icons.Rounded.SkipNext, I18n.L("Siguiente")) { Player.next(); poke++ }
                    if (video && (state.subTracks.isNotEmpty() || state.audioTracks.size > 1)) TvRound(Icons.Rounded.Subtitles, I18n.L("Audio y subtítulos")) { tracks = true }
                }
            }
        }
        if (tracks) TvTracks(Modifier.align(Alignment.CenterEnd)) { tracks = false }
    }
    LaunchedEffect(Unit) { runCatching { playButton.requestFocus() } }
}

@Composable
private fun TvRound(icon: ImageVector, label: String, big: Boolean = false, modifier: Modifier = Modifier, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = modifier.size(if (big) 76.dp else 60.dp),
        colors = IconButtonDefaults.colors(containerColor = Color(0x33FFFFFF), contentColor = Color.White, focusedContainerColor = TvGreen, focusedContentColor = Color(0xFF00301F))) {
        Icon(icon, label, Modifier.size(if (big) 40.dp else 30.dp))
    }
}

/** Panel lateral con las pistas de audio y los subtítulos. */
@Composable
private fun TvTracks(modifier: Modifier, onClose: () -> Unit) {
    val state by Player.state.collectAsState()
    val first = remember { FocusRequester() }
    Column(modifier.fillMaxHeight().width(420.dp).background(Color(0xF0101614)).padding(28.dp)) {
        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (state.audioTracks.size > 1) {
                item { Text(I18n.L("Audio"), style = MaterialTheme.typography.titleMedium, color = TvGreen, modifier = Modifier.padding(vertical = 8.dp)) }
                items(state.audioTracks, key = { "a${it.id}" }) { t ->
                    ListItem(selected = state.audioTrack == t.id, onClick = { Player.setAudioTrack(t.id) }, headlineContent = { Text(t.name) },
                        modifier = if (t == state.audioTracks.first()) Modifier.focusRequester(first) else Modifier)
                }
            }
            item { Text(I18n.L("Subtítulos"), style = MaterialTheme.typography.titleMedium, color = TvGreen, modifier = Modifier.padding(vertical = 8.dp)) }
            item {
                ListItem(selected = state.subTrack == -1, onClick = { Player.setSubTrack(-1) }, headlineContent = { Text(I18n.L("Sin subtítulos")) },
                    modifier = if (state.audioTracks.size <= 1) Modifier.focusRequester(first) else Modifier)
            }
            items(state.subTracks, key = { "s${it.id}" }) { t ->
                ListItem(selected = state.subTrack == t.id, onClick = { Player.setSubTrack(t.id) }, headlineContent = { Text(t.name) })
            }
        }
    }
    LaunchedEffect(Unit) { delay(50); runCatching { first.requestFocus() } }
}
