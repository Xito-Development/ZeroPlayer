package dev.xito.player.desktop

import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.togetherWith
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Barra inferior de música, como la de Apple Music. */
@Composable
fun MiniPlayer(onExpand: () -> Unit, modifier: Modifier = Modifier, onPip: () -> Unit = {}) {
    val s by Engine.state.collectAsState()
    val glass = glassOn()
    Row(
        modifier.padding(16.dp).fillMaxWidth().height(76.dp).shadow(24.dp, RoundedCornerShape(22.dp))
            .then(if (glass) Modifier.liquidGlass(RoundedCornerShape(22.dp)) else Modifier.clip(RoundedCornerShape(22.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh).border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(22.dp)))
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.weight(1f).pointerHoverIcon(Hand).clickable(onClick = onExpand), verticalAlignment = Alignment.CenterVertically) {
            // Al cambiar de canción, la carátula se funde y el título sube con la nueva.
            val artScale by animateFloatAsState(if (s.playing) 1f else 0.92f, spring(dampingRatio = 0.55f, stiffness = 300f))
            Crossfade(s.current?.key to s.art, Modifier.size(52.dp).scale(artScale), animationSpec = tween(320)) { (_, art) -> ItemArt(s.current, Modifier.size(52.dp), 12.dp, url = art) }
            androidx.compose.animation.AnimatedContent(
                Triple(s.current?.key, s.title, s.artist), Modifier.padding(horizontal = 12.dp),
                transitionSpec = { (androidx.compose.animation.slideInVertically(tween(280)) { it / 2 } + androidx.compose.animation.fadeIn(tween(240))) togetherWith (androidx.compose.animation.slideOutVertically(tween(200)) { -it / 2 } + androidx.compose.animation.fadeOut(tween(160))) },
            ) { (_, title, artist) ->
              Column {
                Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(artist ?: if (s.current?.video == true) s.current?.folder?.ifBlank { null } ?: t("Vídeo", "Video") else t("Artista desconocido", "Unknown artist"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
              }
            }
        }
        Column(Modifier.weight(1.4f), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                RoundIcon(Icons.Rounded.Shuffle, null, Engine::toggleShuffle, size = 34.dp, active = s.shuffle)
                RoundIcon(Icons.Rounded.SkipPrevious, null, Engine::previous, size = 38.dp)
                MorphPlayButton(s.playing, Engine::toggle, 44.dp)
                RoundIcon(Icons.Rounded.SkipNext, null, Engine::next, size = 38.dp)
                RoundIcon(if (s.repeat == 2) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat, null, Engine::cycleRepeat, size = 34.dp, active = s.repeat > 0)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(formatTime(s.time), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                WavyBar(Engine::smoothProgress, s.playing, { Engine.seekTo((it * s.length).toLong()) }, Modifier.weight(1f).padding(horizontal = 10.dp).height(18.dp))
                Text(formatTime(s.length), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            VolumeControl(s)
            JamButtons(size = 36.dp)
            RoundIcon(Icons.Rounded.PictureInPictureAlt, t("Mini ventana flotante (I)", "Floating mini window (I)"), onPip, size = 36.dp)
            RoundIcon(Icons.Rounded.QueueMusic, t("Cola", "Queue"), onExpand, size = 36.dp)
        }
    }
}

@Composable
fun VolumeControl(s: Engine.State, tint: Color = MaterialTheme.colorScheme.onSurface) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        RoundIcon(if (s.muted || s.volume == 0) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp, null, Engine::toggleMute, size = 34.dp, tint = tint)
        VolumeSlider(if (s.muted) 0 else s.volume, { Engine.setVolume(it) }, Modifier.width(112.dp), tint)
    }
}

/** Reproductor de música a pantalla completa con la carátula desenfocada de fondo. */
@Composable
fun NowPlaying(onClose: () -> Unit) {
    val s by Engine.state.collectAsState()
    val queue by Engine.queue.collectAsState()
    val art = rememberArt(s.art) ?: s.current?.let { rememberThumb(it) }
    val tint = tintFor(s.current?.key ?: "")
    Box(Modifier.fillMaxSize().background(Color(0xFF0E0E10)).pointerInput(Unit) { detectTapGestures { } }) {
        if (art != null) LivingArtDesk(art, s.playing)
        else Box(Modifier.fillMaxSize().background(Brush.radialGradient(listOf(tint.copy(alpha = 0.55f), Color.Transparent), radius = 1400f)))
        Box(Modifier.fillMaxSize().background(Color(0x66000000)))
        Row(Modifier.fillMaxSize().padding(start = 64.dp, end = 40.dp, top = 56.dp, bottom = 28.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1.1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                val scale by animateFloatAsState(if (s.playing) 1f else 0.9f, spring(dampingRatio = 0.6f, stiffness = 200f))
                // La carátula se encoge si la ventana es baja: los controles siempre caben.
                Box(Modifier.weight(1f, fill = false).fillMaxWidth(0.72f), contentAlignment = Alignment.Center) {
                    ItemArt(s.current, Modifier.graphicsScale(scale).aspectRatio(1f, matchHeightConstraintsFirst = true).shadow(40.dp, RoundedCornerShape(28.dp)), 28.dp, 96.dp, url = s.art)
                }
                Spacer(Modifier.height(28.dp))
                Column(Modifier.fillMaxWidth(0.72f)) {
                    Text(s.title, style = MaterialTheme.typography.headlineMedium, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(s.artist ?: t("Artista desconocido", "Unknown artist"), style = MaterialTheme.typography.titleMedium, color = Color.White.copy(alpha = 0.7f), maxLines = 1)
                    Spacer(Modifier.height(16.dp))
                    WavyBar(Engine::smoothProgress, s.playing, { Engine.seekTo((it * s.length).toLong()) }, color = Color.White, track = Color.White.copy(alpha = 0.25f))
                    Row { Text(formatTime(s.time), color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.labelMedium); Spacer(Modifier.weight(1f)); Text("-" + formatTime(s.length - s.time), color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.labelMedium) }
                    Spacer(Modifier.height(14.dp))
                    Row(Modifier.fillMaxWidth().glassSurface(RoundedCornerShape(50), Color.Transparent).padding(vertical = 6.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                        RoundIcon(Icons.Rounded.Shuffle, null, Engine::toggleShuffle, size = 44.dp, tint = Color.White, active = s.shuffle)
                        RoundIcon(Icons.Rounded.SkipPrevious, null, Engine::previous, size = 56.dp, tint = Color.White)
                        MorphPlayButton(s.playing, Engine::toggle, 76.dp, Color.White, Color.Black)
                        RoundIcon(Icons.Rounded.SkipNext, null, Engine::next, size = 56.dp, tint = Color.White)
                        RoundIcon(if (s.repeat == 2) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat, null, Engine::cycleRepeat, size = 44.dp, tint = Color.White, active = s.repeat > 0)
                    }
                    Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) { VolumeControl(s, Color.White); EqButton(Color.White); SleepButton(Color.White); JamButtons(Color.White) }
                }
            }
            Column(Modifier.weight(0.9f).fillMaxHeight().padding(start = 40.dp)) {
                var tab by remember { mutableStateOf(0) }
                Row(Modifier.padding(bottom = 12.dp, start = 8.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                    listOf(t("A continuación", "Up next"), t("Letra", "Lyrics"), t("Tu resumen", "Your stats")).forEachIndexed { i, label ->
                        Text(label, Modifier.pointerHoverIcon(Hand).clickable { tab = i }, style = MaterialTheme.typography.titleLarge, color = Color.White.copy(alpha = if (tab == i) 1f else 0.45f))
                    }
                }
                if (tab == 1) { LyricsPanel(s); return@Column }
                if (tab == 2) { StatsPanel(); return@Column }
                QueueEditor(queue, s)
            }
        }
        RoundIcon(Icons.Rounded.KeyboardArrowDown, t("Cerrar", "Close"), onClose, Modifier.align(Alignment.TopStart).padding(16.dp), size = 40.dp, tint = Color.White)
    }
}

private fun Modifier.graphicsScale(s: Float) = this.graphicsLayer { scaleX = s; scaleY = s }

/** Letra de la canción: la línea que suena se ilumina y se centra sola; al hacer clic en una, salta ahí. */
@Composable
private fun LyricsPanel(s: Engine.State) {
    val item = s.current
    var result by remember(item?.key) { mutableStateOf<Lyrics.Result?>(null) }
    var loading by remember(item?.key) { mutableStateOf(true) }
    LaunchedEffect(item?.key, s.title, s.length > 0) {
        if (item == null || s.length <= 0 && item.remote) return@LaunchedEffect
        loading = true; result = runCatching { Lyrics.load(item, s.title, s.artist, s.length) }.getOrNull(); loading = false
    }
    val r = result
    Box(Modifier.fillMaxSize().glassSurface(RoundedCornerShape(20.dp))) {
        when {
            r == null && loading -> {}
            r == null -> Text(t("No hay letra para esta canción.", "No lyrics for this song."), Modifier.align(Alignment.Center).padding(24.dp), color = Color.White.copy(alpha = 0.7f))
            else -> {
                val list = androidx.compose.foundation.lazy.rememberLazyListState()
                val cur = if (r.synced) r.lines.indexOfLast { it.time <= s.time + 250 } else -1
                LaunchedEffect(cur) { if (cur >= 0) list.animateScrollToItem(cur, -220) }
                LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(vertical = 120.dp, horizontal = 24.dp)) {
                    itemsIndexed(r.lines) { i, l ->
                        val on = i == cur
                        val a by animateFloatAsState(if (!r.synced) 0.9f else if (on) 1f else if (i < cur) 0.35f else 0.5f, tween(250))
                        val sc by animateFloatAsState(if (on) 1.04f else 1f, spring(dampingRatio = 0.7f))
                        // La línea que suena se va encendiendo palabra a palabra (repartiendo el tiempo hasta la siguiente).
                        val text = if (on && l.text.isNotBlank()) karaokeLine(l.text, l.time, r.lines.getOrNull(i + 1)?.time ?: (l.time + 4000), s.time) else androidx.compose.ui.text.AnnotatedString(l.text.ifBlank { "♪" })
                        Text(text, Modifier.fillMaxWidth().graphicsScale(sc).graphicsLayer { alpha = a }
                            .then(if (r.synced) Modifier.pointerHoverIcon(Hand).clickable { Engine.seekTo(l.time) } else Modifier).padding(vertical = 8.dp),
                            color = Color.White, style = if (r.synced) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleMedium, fontWeight = if (on) FontWeight.Bold else FontWeight.SemiBold)
                    }
                    item { Text(t("Letra: ", "Lyrics: ") + r.source, Modifier.padding(top = 24.dp), color = Color.White.copy(alpha = 0.45f), style = MaterialTheme.typography.labelMedium) }
                }
            }
        }
        if (r == null && loading) Box(Modifier.align(Alignment.Center)) { SpinningCookie(40.dp, Color.White) }
    }
}

/** Cursor invisible para cuando se esconden los controles (se crea una sola vez). */
private val HiddenCursor by lazy { PointerIcon(java.awt.Toolkit.getDefaultToolkit().createCustomCursor(java.awt.image.BufferedImage(1, 1, java.awt.image.BufferedImage.TYPE_INT_ARGB), java.awt.Point(), "none")) }

/** Vista de vídeo: el fotograma se dibuja en Compose y los controles se esconden solos. */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun VideoView(fullscreen: Boolean, onToggleFullscreen: () -> Unit, onBack: () -> Unit, lights: @Composable () -> Unit, captions: @Composable (Color) -> Unit = {}, pip: Boolean = false, onPip: () -> Unit = {}, onHelp: () -> Unit = {}) {
    val s by Engine.state.collectAsState()
    val hasFrame by Engine.hasFrame
    val live = s.current?.live == true
    var controls by remember { mutableStateOf(true) }
    var lastMove by remember { mutableStateOf(System.currentTimeMillis()) }
    var menu by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(lastMove, s.playing, menu) { controls = true; delay(2800); if (s.playing && menu == null) controls = false }
    Box(
        Modifier.fillMaxSize().background(Color.Black)
            .onPointerEvent(PointerEventType.Move) { lastMove = System.currentTimeMillis() }
            .pointerHoverIcon(if (controls) PointerIcon.Default else HiddenCursor)
            .pointerInput(Unit) { detectTapGestures(onDoubleTap = { onToggleFullscreen() }, onTap = { Engine.toggle() }) },
    ) {
        if (hasFrame && !pip) VideoFrame(Modifier.fillMaxSize())
        if (pip) Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Rounded.PictureInPictureAlt, null, Modifier.size(48.dp), tint = Color.White.copy(alpha = 0.6f))
            Text(t("Se está viendo en la mini ventana", "Playing in the mini window"), Modifier.padding(top = 10.dp), color = Color.White.copy(alpha = 0.8f))
        }
        if (s.resolving || (s.buffering && !hasFrame)) Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
            SpinningCookie(56.dp)
            val stage by Resolver.stage.collectAsState()
            Text(if (s.resolving) stage ?: t("Preparando el enlace…", "Preparing the link…") else t("Cargando…", "Loading…"), Modifier.padding(top = 14.dp), color = Color.White)
        }
        s.error?.let { err ->
            Column(Modifier.align(Alignment.Center).padding(40.dp).widthIn(max = 560.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Rounded.ErrorOutline, null, Modifier.size(52.dp), tint = MaterialTheme.colorScheme.error)
                Text(err, Modifier.padding(top = 12.dp), color = Color.White, style = MaterialTheme.typography.titleMedium, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                Row(Modifier.padding(top = 18.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PillButton(t("Volver", "Back"), Icons.Rounded.ArrowBack, onBack, primary = false)
                    PillButton(t("Reintentar", "Retry"), Icons.Rounded.Refresh, { Engine.retry() })
                }
            }
        }
        if (!s.isVideo && !s.resolving && s.error == null && !hasFrame && s.current != null && s.length > 0) {
            Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                ItemArt(s.current, Modifier.size(220.dp), 28.dp, 80.dp, url = s.art)
                Text(t("Solo audio", "Audio only"), Modifier.padding(top = 12.dp), color = Color.White.copy(alpha = 0.7f))
            }
        }
        AnimatedVisibility(controls, Modifier.fillMaxSize(), enter = fadeIn(tween(180)), exit = fadeOut(tween(400))) {
            Box(Modifier.fillMaxSize()) {
                Scrim(true); Scrim(false)
                if (!fullscreen) Box(Modifier.align(Alignment.TopEnd)) { captions(Color.White) }
                // Directo: lista de canales o programación, en un panel a la derecha.
                if (live && (menu == "channels" || menu == "guide")) Box(Modifier.align(Alignment.CenterEnd).padding(end = 20.dp, top = 70.dp, bottom = 130.dp).width(360.dp).fillMaxHeight()) {
                    if (menu == "channels") ChannelsPanel { menu = null } else GuidePanel(s)
                }
                Row(Modifier.align(Alignment.TopStart).fillMaxWidth().padding(start = 16.dp, end = 150.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (!fullscreen) { lights(); Spacer(Modifier.width(12.dp)) }
                    RoundIcon(Icons.Rounded.ArrowBack, t("Volver", "Back"), onBack, tint = Color.White)
                    if (live) LiveTitle(s, Modifier.weight(1f).padding(horizontal = 12.dp))
                    else Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(s.title, color = Color.White, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        s.artist?.let { Text(it, color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.bodySmall, maxLines = 1) }
                    }
                }
                Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 28.dp, vertical = 18.dp)) {
                    // En directo: el programa de ahora en vez de la barra de tiempo.
                    if (live) LiveProgramBar(s)
                    else WavyBar(Engine::smoothProgress, s.playing, { Engine.seekTo((it * s.length).toLong()) }, color = MaterialTheme.colorScheme.primary, track = Color.White.copy(alpha = 0.3f))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Row(Modifier.width(220.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (live) {
                                val behind = s.length > 60_000 && s.length - s.time > 30_000
                                if (behind) PillButton(t("Ir al directo", "Go live"), Icons.Rounded.FiberManualRecord, { Engine.seekTo(s.length) })
                            } else Text("${formatTime(s.time)} / ${formatTime(s.length)}", color = Color.White, style = MaterialTheme.typography.labelLarge)
                            RoundIcon(Icons.Rounded.Keyboard, t("Atajos de teclado (?)", "Keyboard shortcuts (?)"), onHelp, Modifier.padding(start = 6.dp), size = 34.dp, tint = Color.White.copy(alpha = 0.7f))
                        }
                        Spacer(Modifier.weight(1f))
                        if (live) {
                            // Como el mando de la tele: canal anterior / siguiente.
                            RoundIcon(Icons.Rounded.KeyboardArrowDown, t("Canal anterior (P)", "Previous channel (P)"), Engine::previous, size = 48.dp, tint = Color.White)
                            Spacer(Modifier.width(8.dp))
                            MorphPlayButton(s.playing, Engine::toggle, 58.dp)
                            Spacer(Modifier.width(8.dp))
                            RoundIcon(Icons.Rounded.KeyboardArrowUp, t("Canal siguiente (N)", "Next channel (N)"), Engine::next, size = 48.dp, tint = Color.White)
                        } else {
                        RoundIcon(Icons.Rounded.SkipPrevious, null, Engine::previous, size = 44.dp, tint = Color.White)
                        RoundIcon(Icons.Rounded.Replay10, null, { Engine.seekBy(-10_000) }, size = 44.dp, tint = Color.White)
                        Spacer(Modifier.width(8.dp))
                        MorphPlayButton(s.playing, Engine::toggle, 58.dp)
                        Spacer(Modifier.width(8.dp))
                        RoundIcon(Icons.Rounded.Forward10, null, { Engine.seekBy(10_000) }, size = 44.dp, tint = Color.White)
                        RoundIcon(Icons.Rounded.SkipNext, null, Engine::next, size = 44.dp, tint = Color.White)
                        }
                        Spacer(Modifier.weight(1f))
                        Row(Modifier.width(400.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                            VolumeControl(s, Color.White)
                            EqButton(Color.White)
                            if (live) {
                                val q by Engine.queue.collectAsState()
                                if (q.size > 1) RoundIcon(Icons.AutoMirrored.Rounded.List, t("Canales", "Channels"), { menu = if (menu == "channels") null else "channels" }, size = 40.dp, tint = Color.White, active = menu == "channels")
                                if (s.current?.epg != null) RoundIcon(Icons.Rounded.CalendarMonth, t("Programación", "Schedule"), { menu = if (menu == "guide") null else "guide" }, size = 40.dp, tint = Color.White, active = menu == "guide")
                            }
                            if (!live) Box { RoundIcon(Icons.Rounded.Speed, t("Velocidad", "Speed"), { menu = "speed" }, size = 40.dp, tint = Color.White)
                                DropdownMenu(menu == "speed", { menu = null }) {
                                    listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f).forEach { r -> DropdownMenuItem({ Text(if (r == 1f) t("Normal", "Normal") else "${r}×") }, { Engine.setRate(r); menu = null }, trailingIcon = { if (s.rate == r) Icon(Icons.Rounded.Check, null) }) }
                                }
                            }
                            Box { RoundIcon(Icons.Rounded.Subtitles, t("Audio y subtítulos", "Audio and subtitles"), { menu = "tracks" }, size = 40.dp, tint = Color.White)
                                DropdownMenu(menu == "tracks", { menu = null }) {
                                    Text(t("AUDIO", "AUDIO"), Modifier.padding(horizontal = 12.dp, vertical = 6.dp), style = Label, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    val cur = Engine.audioTrack()
                                    Engine.audioTracks().forEach { tr -> DropdownMenuItem({ Text(tr.name) }, { Engine.setAudioTrack(tr.id); menu = null }, trailingIcon = { if (tr.id == cur) Icon(Icons.Rounded.Check, null) }) }
                                    HorizontalDivider()
                                    Text(t("SUBTÍTULOS", "SUBTITLES"), Modifier.padding(horizontal = 12.dp, vertical = 6.dp), style = Label, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    val sub = Engine.subtitleTrack()
                                    Engine.subtitleTracks().forEach { tr -> DropdownMenuItem({ Text(tr.name) }, { Engine.setSubtitleTrack(tr.id); menu = null }, trailingIcon = { if (tr.id == sub) Icon(Icons.Rounded.Check, null) }) }
                                    DropdownMenuItem({ Text(t("Cargar archivo de subtítulos…", "Load subtitle file…")) }, { menu = null; pickFile(NativeDialogs.SUBTITLES)?.let(Engine::addSubtitle) }, leadingIcon = { Icon(Icons.Rounded.FileOpen, null) })
                                }
                            }
                            if (s.isVideo) RoundIcon(Icons.Rounded.PhotoCamera, t("Captura (S)", "Screenshot (S)"), { Engine.snapshot() }, size = 40.dp, tint = Color.White)
                            if (s.isVideo && !fullscreen) RoundIcon(Icons.Rounded.PictureInPictureAlt, t("Mini ventana (I)", "Mini window (I)"), onPip, size = 40.dp, tint = Color.White)
                            RoundIcon(if (fullscreen) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen, t("Pantalla completa", "Full screen"), onToggleFullscreen, size = 40.dp, tint = Color.White)
                        }
                    }
                }
            }
        }
    }
}

/** El fotograma actual de VLC, ajustado al hueco sin deformarlo. */
@Composable
fun VideoFrame(modifier: Modifier) {
    Canvas(modifier) {
        Engine.frameTick.value // vuelve a pintar con cada fotograma
        val bmp = Engine.front ?: return@Canvas
        val bw = bmp.width.toFloat(); val bh = bmp.height.toFloat()
        if (bw <= 0f || bh <= 0f) return@Canvas
        val sc = minOf(size.width / bw, size.height / bh)
        val w = bw * sc; val h = bh * sc
        val left = (size.width - w) / 2; val top = (size.height - h) / 2
        drawIntoCanvas { c ->
            org.jetbrains.skia.Image.makeFromBitmap(bmp).use { img ->
                c.nativeCanvas.drawImageRect(img, org.jetbrains.skia.Rect.makeWH(bw, bh), org.jetbrains.skia.Rect.makeXYWH(left, top, w, h),
                    org.jetbrains.skia.SamplingMode.LINEAR, null, true)
            }
        }
    }
}

/** Botón del ecualizador con sus preajustes. */
@Composable
fun EqButton(tint: Color) {
    var open by remember { mutableStateOf(false) }
    val eq = Settings.values.collectAsState().value.eq
    Box {
        RoundIcon(Icons.Rounded.GraphicEq, t("Ecualizador", "Equalizer"), { open = true }, size = 40.dp, tint = tint, active = eq >= 0)
        DropdownMenu(open, { open = false }, Modifier.heightIn(max = 420.dp)) {
            DropdownMenuItem({ Text(t("Apagado", "Off")) }, { Engine.setEqualizer(-1); open = false }, trailingIcon = { if (eq < 0) Icon(Icons.Rounded.Check, null) })
            HorizontalDivider()
            Engine.equalizerPresets().forEachIndexed { i, name ->
                DropdownMenuItem({ Text(name) }, { Engine.setEqualizer(i); open = false }, trailingIcon = { if (eq == i) Icon(Icons.Rounded.Check, null) })
            }
        }
    }
}

/** Temporizador para dormir (luna): 15, 30, 45, 60 o 90 minutos, o al acabar la canción. */
@Composable
fun SleepButton(tint: Color) {
    var open by remember { mutableStateOf(false) }
    val until by SleepTimer.until.collectAsState()
    val end by SleepTimer.endOfTrack.collectAsState()
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(until) { while (until > 0) { now = System.currentTimeMillis(); kotlinx.coroutines.delay(1000) } }
    val left = if (until > 0) ((until - now) / 60_000 + 1).coerceAtLeast(1) else 0
    Box {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RoundIcon(Icons.Rounded.Bedtime, t("Temporizador", "Sleep timer"), { open = true }, size = 40.dp, tint = tint, active = until > 0 || end)
            if (until > 0) Text("$left min", color = tint.copy(alpha = 0.8f), style = MaterialTheme.typography.labelMedium)
        }
        DropdownMenu(open, { open = false }) {
            if (until > 0 || end) { DropdownMenuItem({ Text(t("Quitar el temporizador", "Cancel the timer")) }, { SleepTimer.cancel(); open = false }); HorizontalDivider() }
            listOf(15, 30, 45, 60, 90).forEach { m -> DropdownMenuItem({ Text("$m min") }, { SleepTimer.minutes(m); open = false }) }
            DropdownMenuItem({ Text(t("Al acabar la canción", "At the end of the song")) }, { SleepTimer.atEndOfTrack(); open = false }, trailingIcon = { if (end) Icon(Icons.Rounded.Check, null) })
        }
    }
}

/** Mini ventana flotante (siempre encima): el vídeo y unos controles al pasar el ratón. */
@Composable
fun PipContent(onExpand: () -> Unit, onClose: () -> Unit) {
    val s by Engine.state.collectAsState()
    val source = remember { MutableInteractionSource() }
    val hover by source.collectIsHoveredAsState()
    Box(Modifier.fillMaxSize().background(Color.Black).hoverable(source)) {
        VideoFrame(Modifier.fillMaxSize())
        AnimatedVisibility(hover || !s.playing, Modifier.fillMaxSize(), enter = fadeIn(), exit = fadeOut()) {
            Box(Modifier.fillMaxSize().background(Color(0x66000000))) {
                Row(Modifier.align(Alignment.TopEnd).padding(6.dp)) {
                    RoundIcon(Icons.Rounded.OpenInFull, t("Volver a la ventana", "Back to the window"), onExpand, size = 32.dp, tint = Color.White)
                    RoundIcon(Icons.Rounded.Close, t("Cerrar", "Close"), onClose, size = 32.dp, tint = Color.White)
                }
                Row(Modifier.align(Alignment.Center), verticalAlignment = Alignment.CenterVertically) {
                    RoundIcon(Icons.Rounded.Replay10, null, { Engine.seekBy(-10_000) }, size = 40.dp, tint = Color.White)
                    MorphPlayButton(s.playing, Engine::toggle, 48.dp)
                    RoundIcon(Icons.Rounded.Forward10, null, { Engine.seekBy(10_000) }, size = 40.dp, tint = Color.White)
                }
                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp)) {
                    WavyBar(Engine::smoothProgress, s.playing, { Engine.seekTo((it * s.length).toLong()) }, color = MaterialTheme.colorScheme.primary, track = Color.White.copy(alpha = 0.3f))
                }
            }
        }
    }
}

/** Lista de atajos de teclado (tecla ? o F1). */
@Composable
fun ShortcutsHelp(onClose: () -> Unit) {
    val rows = listOf(
        t("Espacio / K", "Space / K") to t("Reproducir o pausar", "Play or pause"),
        "← →  ·  J L" to t("Retroceder / avanzar 10 s", "Back / forward 10 s"),
        "↑ ↓" to t("Volumen", "Volume"),
        "M" to t("Silenciar", "Mute"),
        "N / P" to t("Siguiente / anterior", "Next / previous"),
        "[  ]" to t("Más lento / más rápido", "Slower / faster"),
        "0 … 9" to t("Ir al 0 %, 10 % … 90 %", "Jump to 0 %, 10 % … 90 %"),
        "F" to t("Pantalla completa", "Full screen"),
        "S" to t("Captura del fotograma", "Screenshot"),
        "I" to t("Mini ventana flotante", "Floating mini window"),
        "Esc" to t("Salir / volver", "Exit / back"),
        "Ctrl + O" to t("Abrir archivo", "Open file"),
        "Ctrl + V" to t("Pegar un enlace y reproducirlo", "Paste a link and play it"),
        t("Arrastrar .srt", "Drop an .srt") to t("Añadir subtítulos al vídeo", "Add subtitles to the video"),
    )
    Box(Modifier.fillMaxSize().background(Color(0x99000000)).pointerInput(Unit) { detectTapGestures { onClose() } }, contentAlignment = Alignment.Center) {
        Column(
            Modifier.width(460.dp).shadow(30.dp, RoundedCornerShape(24.dp)).clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(24.dp)).pointerInput(Unit) { detectTapGestures { } }.padding(24.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Keyboard, null, tint = MaterialTheme.colorScheme.primary)
                Text(t("Atajos de teclado", "Keyboard shortcuts"), Modifier.weight(1f).padding(start = 10.dp), style = MaterialTheme.typography.titleLarge)
                RoundIcon(Icons.Rounded.Close, t("Cerrar", "Close"), onClose, size = 36.dp)
            }
            Spacer(Modifier.height(10.dp))
            rows.forEach { (k, v) ->
                Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(k, Modifier.width(150.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(horizontal = 10.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    Text(v, Modifier.padding(start = 14.dp), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

/** Tarjeta flotante de actualización (abajo a la derecha): novedades, anillo ondulado con %, MB y velocidad, y check final con estallido. */
@Composable
fun UpdateCard(modifier: Modifier = Modifier) {
    val st by Updater.status.collectAsState()
    var dismissed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    // Si la descarga falla, la tarjeta se queda con el error (antes desaparecía sin decir nada).
    var seen by remember { mutableStateOf(false) }
    if (st is Updater.Status.Available || st is Updater.Status.Downloading || st is Updater.Status.Ready) seen = true
    val visible = !dismissed && (st is Updater.Status.Available || st is Updater.Status.Downloading || st is Updater.Status.Ready || (st is Updater.Status.Failed && seen))
    AnimatedVisibility(visible, modifier, enter = slideInHorizontally(spring(0.8f, 300f)) { it } + fadeIn(), exit = slideOutHorizontally { it } + fadeOut()) {
        Column(
            Modifier.padding(20.dp).width(360.dp).shadow(30.dp, RoundedCornerShape(26.dp)).clip(RoundedCornerShape(26.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(26.dp)).padding(20.dp),
        ) {
            val progress = (st as? Updater.Status.Downloading)?.progress ?: if (st is Updater.Status.Ready) 1f else 0f
            val shown by animateFloatAsState(progress, tween(250))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(64.dp), contentAlignment = Alignment.Center) {
                    when (st) {
                        is Updater.Status.Downloading -> {
                            LiquidCookie(shown, true, Modifier.fillMaxSize())
                            Text("${(shown * 100).toInt()}%", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Black,
                                color = if (shown > 0.5f) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onPrimaryContainer)
                        }
                        is Updater.Status.Ready -> {
                            val pop = remember { androidx.compose.animation.core.Animatable(0.3f) }
                            LaunchedEffect(Unit) { pop.animateTo(1f, spring(0.4f, 320f)) }
                            BurstDesk(Modifier.size(64.dp))
                            Box(Modifier.size(46.dp).graphicsLayer { scaleX = pop.value; scaleY = pop.value }.clip(CircleShape).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
                                Icon(Icons.Rounded.Check, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(28.dp))
                            }
                        }
                        else -> SpinningCookie(52.dp)
                    }
                }
                Column(Modifier.padding(start = 14.dp)) {
                    Text(t("Actualización", "Update"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    val v = when (val s = st) { is Updater.Status.Available -> s.version; is Updater.Status.Downloading -> s.version; is Updater.Status.Ready -> s.version; else -> "" }
                    Text("${AppInfo.version}  →  $v", style = MaterialTheme.typography.titleMedium)
                    Text(
                        when (val s = st) {
                            is Updater.Status.Downloading -> {
                                val mb = { b: Long -> String.format(java.util.Locale.getDefault(), "%.1f", b / 1_048_576f) }
                                "${mb(s.done)} / ${mb(s.total)} MB" + if (s.speed > 0) " · ${mb(s.speed)} MB/s" else ""
                            }
                            is Updater.Status.Ready -> t("Descargada. ¿Instalar ahora? ZeroPlayer se cerrará y volverá a abrirse", "Downloaded. Install now? ZeroPlayer will close and reopen")
                            is Updater.Status.Failed -> s.message
                            else -> t("Hay una versión nueva. ¿Quieres descargarla?", "A new version is available. Download it?")
                        }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            (st as? Updater.Status.Available)?.let { a ->
                val (title, items) = remember(a.notes) { Updater.notesFor(a.notes) }
                if (items.isNotEmpty()) Column(Modifier.padding(top = 14.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    if (title.isNotBlank()) Text(title, style = MaterialTheme.typography.titleSmall)
                    items.take(6).forEachIndexed { i, line ->
                        val a2 = remember { androidx.compose.animation.core.Animatable(0f) }
                        LaunchedEffect(Unit) { kotlinx.coroutines.delay(100L + i * 60L); a2.animateTo(1f, tween(320)) }
                        Row(Modifier.graphicsLayer { alpha = a2.value; translationX = (1f - a2.value) * 16f }) {
                            Box(Modifier.padding(top = 6.dp).size(6.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary))
                            Text(line, Modifier.padding(start = 10.dp), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                if (st !is Updater.Status.Downloading) PillButton(t("Luego", "Later"), null, { dismissed = true }, primary = false)
                when (st) {
                    is Updater.Status.Available -> PillButton(t("Descargar", "Download"), Icons.Rounded.Download, { Updater.startDownload() })
                    is Updater.Status.Failed -> {
                        PillButton(t("Desde la web", "From the web"), Icons.Rounded.Public, { runCatching { java.awt.Desktop.getDesktop().browse(java.net.URI(Updater.webUrl())) } }, primary = false)
                        PillButton(t("Reintentar", "Retry"), Icons.Rounded.Refresh, { scope.launch { Updater.check(manual = true); if (Updater.status.value is Updater.Status.Available) Updater.startDownload() } })
                    }
                    is Updater.Status.Ready -> PillButton(t("Instalar ahora", "Install now"), Icons.Rounded.RestartAlt, { Updater.install() })
                    else -> {}
                }
            }
        }
    }
}

/** Anillo de progreso que ondula mientras descarga. */
@Composable
private fun WavyRingDesk(progress: Float, modifier: Modifier) {
    val phase by androidx.compose.animation.core.rememberInfiniteTransition().animateFloat(0f, (2 * Math.PI).toFloat(), androidx.compose.animation.core.infiniteRepeatable(tween(1300, easing = androidx.compose.animation.core.LinearEasing)))
    val color = MaterialTheme.colorScheme.primary; val track = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
    Canvas(modifier) {
        val stroke = 5.dp.toPx(); val r = size.minDimension / 2 - stroke - 2.dp.toPx(); val c = center
        val sweep = 360f * progress.coerceIn(0f, 1f)
        drawCircle(track, r, c, style = Stroke(stroke))
        if (sweep > 0.5f) {
            val p = androidx.compose.ui.graphics.Path(); val steps = (sweep * 2).toInt().coerceAtLeast(2)
            for (i in 0..steps) {
                val rad = Math.toRadians((-90f + sweep * i / steps).toDouble()).toFloat()
                val rr = r + 2.dp.toPx() * kotlin.math.sin(rad * 10 + phase)
                val x = c.x + rr * kotlin.math.cos(rad); val y = c.y + rr * kotlin.math.sin(rad)
                if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
            }
            drawPath(p, color, style = Stroke(stroke, cap = StrokeCap.Round))
        }
    }
}

/** Puntos que salen disparados una vez. */
@Composable
private fun BurstDesk(modifier: Modifier) {
    val t = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(Unit) { t.animateTo(1f, tween(800)) }
    val cs = listOf(MaterialTheme.colorScheme.primary, Color(0xFF7C5CFF), Color(0xFFFF7A1A), Color(0xFFE0409A))
    Canvas(modifier) {
        for (i in 0 until 12) {
            val ang = i * 2 * Math.PI / 12
            val d = size.minDimension / 2 * (0.4f + 0.75f * t.value)
            drawCircle(cs[i % cs.size].copy(alpha = 1f - t.value), 3.dp.toPx(), Offset(center.x + d * kotlin.math.cos(ang).toFloat(), center.y + d * kotlin.math.sin(ang).toFloat()))
        }
    }
}

/** Título en directo: logo, nombre, "EN DIRECTO" y número de canal. */
@Composable
private fun LiveTitle(s: Engine.State, modifier: Modifier) {
    val q by Engine.queue.collectAsState()
    val i = q.indexOf(s.current)
    val logo = rememberArt(s.current?.art)
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        if (logo != null) Box(Modifier.size(42.dp).clip(RoundedCornerShape(10.dp)).background(Color.White).padding(4.dp)) { Image(logo, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
        Column(Modifier.padding(start = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(s.current?.title.orEmpty(), color = Color.White, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                Text(t("EN DIRECTO", "LIVE"), Modifier.padding(start = 8.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xFFE53935)).padding(horizontal = 6.dp, vertical = 1.dp), color = Color.White, style = Label)
            }
            if (q.size > 1 && i >= 0) Text(t("Canal {0} de {1}", "Channel {0} of {1}").replace("{0}", "${i + 1}").replace("{1}", "${q.size}"), color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** El programa de ahora (con su hora de inicio y fin) y el siguiente. */
@Composable
private fun LiveProgramBar(s: Engine.State) {
    val e = s.current ?: return
    var tick by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(20_000); tick++ } }
    val ev by Epg.version.collectAsState()
    val now = remember(e.epg, tick, ev) { Epg.now(e.epg) }
    val next = remember(e.epg, tick, ev) { Epg.upcoming(e.epg, 2).getOrNull(if (now != null) 1 else 0) }
    Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        if (now != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(now.title, Modifier.weight(1f), color = Color.White, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (next != null) Text(t("Después: {0}", "Next: {0}").replace("{0}", "${Epg.hhmm(next.start)} ${next.title}"), Modifier.padding(start = 16.dp).widthIn(max = 420.dp), color = Color.White.copy(alpha = 0.6f), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            val f = ((System.currentTimeMillis() - now.start).toFloat() / (now.stop - now.start).coerceAtLeast(1)).coerceIn(0f, 1f)
            Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(Epg.hhmm(now.start), color = Color.White.copy(alpha = 0.75f), style = MaterialTheme.typography.labelMedium)
                Box(Modifier.weight(1f).padding(horizontal = 10.dp).height(5.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.25f))) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(f).background(Color(0xFFE53935)))
                }
                Text(Epg.hhmm(now.stop), color = Color.White.copy(alpha = 0.75f), style = MaterialTheme.typography.labelMedium)
            }
        } else Text(e.artist ?: t("En directo", "Live"), color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.bodyMedium, maxLines = 1)
    }
}

/** Lista de canales con lo que emite cada uno, para cambiar sin salir. */
@Composable
private fun ChannelsPanel(onPicked: () -> Unit) {
    val q by Engine.queue.collectAsState()
    val s by Engine.state.collectAsState()
    val cur = q.indexOf(s.current)
    val list = androidx.compose.foundation.lazy.rememberLazyListState((cur - 3).coerceAtLeast(0))
    Column(Modifier.fillMaxSize().clip(RoundedCornerShape(20.dp)).background(Color(0xE6101214)).padding(vertical = 10.dp)) {
        Text(t("Canales", "Channels"), Modifier.padding(start = 18.dp, bottom = 6.dp), color = Color.White, style = MaterialTheme.typography.titleMedium)
        androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxSize(), list) {
            items(q.size) { i ->
                val e = q[i]
                val logo = rememberArt(e.art)
                val now = remember(e.epg) { Epg.now(e.epg)?.title }
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp).clip(RoundedCornerShape(12.dp))
                    .background(if (i == cur) MaterialTheme.colorScheme.primary.copy(alpha = 0.35f) else Color.Transparent)
                    .pointerHoverIcon(Hand).clickable { Engine.jumpTo(i); onPicked() }.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${i + 1}", Modifier.width(30.dp), color = Color.White.copy(alpha = 0.6f), style = MaterialTheme.typography.labelMedium)
                    Box(Modifier.size(36.dp).clip(RoundedCornerShape(8.dp)).background(Color.White).padding(3.dp)) { if (logo != null) Image(logo, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
                    Column(Modifier.weight(1f).padding(start = 10.dp)) {
                        Text(e.title, color = Color.White, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(now ?: e.artist.orEmpty(), color = if (now != null) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.55f), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

/** Programación del canal que se está viendo. */
@Composable
private fun GuidePanel(s: Engine.State) {
    val shows = remember(s.current?.epg) { Epg.upcoming(s.current?.epg, 16) }
    Column(Modifier.fillMaxSize().clip(RoundedCornerShape(20.dp)).background(Color(0xE6101214)).padding(16.dp)) {
        Text(t("Programación", "Schedule"), color = Color.White, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(8.dp))
        if (shows.isEmpty()) Text(t("No hay guía para este canal ahora mismo.", "No schedule for this channel right now."), color = Color.White.copy(alpha = 0.7f))
        shows.forEachIndexed { i, sh ->
            val nowOn = i == 0 && sh.start <= System.currentTimeMillis()
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(if (nowOn) MaterialTheme.colorScheme.primary.copy(alpha = 0.3f) else Color.Transparent).padding(horizontal = 8.dp, vertical = 5.dp)) {
                Text(Epg.hhmm(sh.start), Modifier.width(50.dp), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
                Text(sh.title, color = Color.White, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/**
 * Pestaña flotante con lo que quedó a la espera (la música mientras ves un vídeo, o al revés).
 * Un clic cambia entre los dos; cada uno sigue donde se quedó.
 */
@Composable
fun ParkedChip(modifier: Modifier = Modifier) {
    val parked by Engine.parked.collectAsState()
    val p = parked ?: return
    val cur = p.current ?: return
    val source = remember { MutableInteractionSource() }
    val hover by source.collectIsHoveredAsState()
    val scale by animateFloatAsState(if (hover) 1.05f else 1f, spring(dampingRatio = 0.5f, stiffness = 400f))
    val reach by androidx.compose.animation.core.animateDpAsState(if (hover) 0.dp else 6.dp, spring(dampingRatio = 0.6f))
    Row(
        modifier.offset(x = reach).scale(scale).shadow(18.dp, RoundedCornerShape(topStart = 26.dp, bottomStart = 26.dp)).clip(RoundedCornerShape(topStart = 26.dp, bottomStart = 26.dp))
            .background(if (p.video) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.primaryContainer)
            .hoverable(source).pointerHoverIcon(Hand).clickable(interactionSource = source, indication = null) { Engine.swapSession() }
            .padding(start = 8.dp, end = 18.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box {
            ItemArt(cur, Modifier.size(42.dp), if (p.video) 10.dp else 21.dp, url = cur.art)
            Icon(if (p.video) Icons.Rounded.Movie else Icons.Rounded.MusicNote, null,
                Modifier.align(Alignment.BottomEnd).offset(4.dp, 4.dp).size(18.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary).padding(3.dp),
                tint = MaterialTheme.colorScheme.onPrimary)
        }
        Column(Modifier.widthIn(max = 170.dp)) {
            Text(if (p.video) t("Volver al vídeo", "Back to video") else t("Volver a la música", "Back to music"), style = MaterialTheme.typography.labelMedium)
            Text(cur.title, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Mini ventana de música (siempre encima): carátula, título, controles y progreso. */
@Composable
fun MusicPipContent(onExpand: () -> Unit, onClose: () -> Unit) {
    val s by Engine.state.collectAsState()
    val source = remember { MutableInteractionSource() }
    val hover by source.collectIsHoveredAsState()
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerHigh).hoverable(source)) {
        // Fondo: la carátula muy desenfocada.
        s.art?.let { ItemArt(s.current, Modifier.fillMaxSize().blur(40.dp).graphicsLayer { alpha = 0.35f }, 0.dp, url = it) }
        Row(Modifier.fillMaxSize().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            val artScale by animateFloatAsState(if (s.playing) 1f else 0.9f, spring(dampingRatio = 0.55f, stiffness = 300f))
            Crossfade(s.current?.key to s.art, Modifier.size(100.dp).scale(artScale), animationSpec = tween(320)) { (_, art) -> ItemArt(s.current, Modifier.size(100.dp), 18.dp, url = art) }
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(s.title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(s.artist.orEmpty(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RoundIcon(Icons.Rounded.SkipPrevious, null, Engine::previous, size = 34.dp)
                    MorphPlayButton(s.playing, Engine::toggle, 40.dp)
                    RoundIcon(Icons.Rounded.SkipNext, null, Engine::next, size = 34.dp)
                }
                WavyBar(Engine::smoothProgress, s.playing, { Engine.seekTo((it * s.length).toLong()) }, color = MaterialTheme.colorScheme.primary, track = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.2f))
            }
        }
        AnimatedVisibility(hover, Modifier.align(Alignment.TopEnd), enter = fadeIn(), exit = fadeOut()) {
            Row(Modifier.padding(4.dp)) {
                RoundIcon(Icons.Rounded.OpenInFull, t("Volver a la ventana", "Back to the window"), onExpand, size = 28.dp)
                RoundIcon(Icons.Rounded.Close, t("Cerrar", "Close"), onClose, size = 28.dp)
            }
        }
    }
}

/** Texto de la línea con las palabras ya cantadas en blanco y el resto apagado. */
private fun karaokeLine(text: String, start: Long, end: Long, now: Long): androidx.compose.ui.text.AnnotatedString {
    val words = text.split(" ")
    val total = words.sumOf { it.length + 1 }.coerceAtLeast(1)
    val span = ((end - start) * 0.9).toLong().coerceAtLeast(300)
    val done = ((now - start).toFloat() / span).coerceIn(0f, 1f) * total
    return androidx.compose.ui.text.buildAnnotatedString {
        var acc = 0
        words.forEachIndexed { i, w ->
            val lit = acc + w.length * 0.5f <= done
            pushStyle(androidx.compose.ui.text.SpanStyle(color = if (lit) Color.White else Color.White.copy(alpha = 0.42f)))
            append(if (i < words.lastIndex) "$w " else w)
            pop()
            acc += w.length + 1
        }
    }
}

/** Fondo vivo: la carátula enorme, difuminada, en dos capas que giran despacio mientras suena. */
@Composable
private fun LivingArtDesk(art: androidx.compose.ui.graphics.ImageBitmap, playing: Boolean) {
    var angle by remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    LaunchedEffect(playing) {
        if (!playing) return@LaunchedEffect
        var last = 0L
        while (true) androidx.compose.runtime.withFrameNanos { t -> if (last != 0L) angle += (t - last) / 1e9f * 5f; last = t }
    }
    Box(Modifier.fillMaxSize().then(Modifier.clipToBounds()).blur(90.dp)) {
        Image(art, null, Modifier.fillMaxSize().graphicsLayer { scaleX = 1.8f; scaleY = 1.8f; rotationZ = angle; translationX = size.width * 0.1f }, contentScale = ContentScale.Crop, alpha = 0.6f)
        Image(art, null, Modifier.fillMaxSize().graphicsLayer { scaleX = 1.4f; scaleY = 1.4f; rotationZ = -angle * 1.4f + 90f; translationY = size.height * 0.15f }, contentScale = ContentScale.Crop, alpha = 0.4f)
    }
}

/** "Tu resumen": minutos, racha, canciones y artistas que más escuchas y a qué horas (de lo que suena en Windows). */
@Composable
private fun StatsPanel() {
    val plays by PlayLog.plays.collectAsState()
    var period by remember { mutableStateOf(0) }
    val from = when (period) { 0 -> System.currentTimeMillis() - 7 * 86_400_000L; 1 -> System.currentTimeMillis() - 30 * 86_400_000L; else -> 0L }
    val st = remember(plays, period) { PlayLog.stats(from) }
    Column(Modifier.fillMaxSize().glassSurface(RoundedCornerShape(20.dp)).padding(18.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(t("7 días", "7 days"), t("30 días", "30 days"), t("Siempre", "All time")).forEachIndexed { i, l ->
                Text(l, Modifier.clip(RoundedCornerShape(50)).background(if (period == i) Color.White.copy(alpha = 0.9f) else Color.White.copy(alpha = 0.12f)).pointerHoverIcon(Hand).clickable { period = i }.padding(horizontal = 14.dp, vertical = 6.dp),
                    color = if (period == i) Color.Black else Color.White, style = MaterialTheme.typography.labelLarge)
            }
        }
        if (st.plays == 0) {
            Text(t("Aún no hay nada aquí. Escucha música en ZeroPlayer y verás tu resumen.", "Nothing here yet. Listen to music in ZeroPlayer to see your stats."), Modifier.padding(top = 24.dp), color = Color.White.copy(alpha = 0.7f))
            return@Column
        }
        androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxSize().padding(top = 14.dp)) {
            item {
                Text(t("Has escuchado", "You listened to"), color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.titleSmall)
                Text("%,d".format(st.minutes) + t(" minutos", " minutes"), color = Color.White, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Black)
                Text(t("{0} escuchas · {1} canciones · {2} artistas", "{0} plays · {1} songs · {2} artists").replace("{0}", st.plays.toString()).replace("{1}", st.songs.toString()).replace("{2}", st.artists.toString())
                    + if (st.streak > 1) t(" · racha de {0} días", " · {0}-day streak").replace("{0}", st.streak.toString()) else "", color = Color.White.copy(alpha = 0.75f), style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(16.dp))
                val max = (st.hours.maxOrNull() ?: 1).coerceAtLeast(1)
                Row(Modifier.fillMaxWidth().height(64.dp), horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.Bottom) {
                    st.hours.forEach { n -> Box(Modifier.weight(1f).fillMaxHeight(0.06f + 0.94f * n / max.toFloat()).clip(RoundedCornerShape(4.dp)).background(Color.White.copy(alpha = if (n == max) 0.95f else 0.35f))) }
                }
                Row(Modifier.fillMaxWidth()) { listOf("0h", "6h", "12h", "18h", "24h").forEach { Text(it, Modifier.weight(1f), color = Color.White.copy(alpha = 0.5f), style = MaterialTheme.typography.labelSmall) } }
                Spacer(Modifier.height(16.dp))
                Text(t("Canciones", "Songs"), color = Color.White, style = MaterialTheme.typography.titleMedium)
            }
            itemsIndexed(st.topSongs) { i, x -> TopRow(i, x) }
            item { Spacer(Modifier.height(12.dp)); Text(t("Artistas", "Artists"), color = Color.White, style = MaterialTheme.typography.titleMedium) }
            itemsIndexed(st.topArtists) { i, x -> TopRow(i, x, round = true) }
        }
    }
}

@Composable
private fun TopRow(i: Int, x: PlayLog.Top, round: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("${i + 1}", Modifier.width(28.dp), color = Color.White.copy(alpha = if (i < 3) 1f else 0.55f), fontWeight = FontWeight.Black)
        val img = x.art?.let { rememberArt(it) }
        if (img != null) Image(img, null, Modifier.size(38.dp).clip(if (round) androidx.compose.foundation.shape.CircleShape else RoundedCornerShape(8.dp)), contentScale = ContentScale.Crop)
        else Box(Modifier.size(38.dp).clip(RoundedCornerShape(8.dp)).background(Color.White.copy(alpha = 0.12f)))
        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
            Text(x.title, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (x.sub.isNotBlank()) Text(x.sub, color = Color.White.copy(alpha = 0.6f), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(if (x.plays == 1) t("1 vez", "1 play") else t("{0} veces", "{0} plays").replace("{0}", x.plays.toString()), color = Color.White.copy(alpha = 0.6f), style = MaterialTheme.typography.labelMedium)
    }
}


/**
 * «A continuación» que se puede editar (2.26): arrastrar del asa para cambiar el orden, y al pasar el ratón: subir,
 * bajar, «poner la siguiente» y quitar (con «Deshacer»). Arriba: añadir canciones buscándolas y borrar lo que viene.
 */
@Composable
private fun QueueEditor(queue: List<Item>, s: Engine.State) {
    val scope = rememberCoroutineScope()
    var undo by remember { mutableStateOf<Pair<Int, Item>?>(null) }
    LaunchedEffect(undo) { if (undo != null) { delay(5000); undo = null } }
    var adding by remember { mutableStateOf(false) }
    val curIndex = queue.indexOfFirst { it.key == s.current?.key }
    val list = androidx.compose.foundation.lazy.rememberLazyListState((curIndex - 1).coerceAtLeast(0))
    Column(Modifier.fillMaxSize().glassSurface(RoundedCornerShape(20.dp)).padding(6.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 10.dp, end = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(t("{0} canciones", "{0} songs").replace("{0}", queue.size.toString()), Modifier.weight(1f), color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.labelLarge)
            RoundIcon(Icons.Rounded.Add, t("Añadir canciones", "Add songs"), { adding = !adding }, size = 34.dp, tint = Color.White, active = adding)
            if (curIndex in 0 until queue.lastIndex) RoundIcon(Icons.Rounded.ClearAll, t("Borrar lo que viene", "Clear up next"), { Engine.clearUpcoming() }, size = 34.dp, tint = Color.White)
        }
        if (adding) QueueAdd { adding = false }
        undo?.let { (i, it) ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp).clip(RoundedCornerShape(12.dp)).background(Color(0x33FFFFFF)).padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(t("Quitada: {0}", "Removed: {0}").replace("{0}", it.title), Modifier.weight(1f), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                TextButton({ Engine.restoreAt(i, it); undo = null }) { Text(t("Deshacer", "Undo"), color = Color.White, fontWeight = FontWeight.Bold) }
            }
        }
        val rowPx = with(androidx.compose.ui.platform.LocalDensity.current) { 60.dp.toPx() }
        var dragging by remember { mutableStateOf(-1) }
        var dragAcc by remember { mutableStateOf(0f) }
        // Claves que no cambian al mover una canción (si no, el arrastre se corta al primer paso).
        val keys = remember(queue) { val seen = HashMap<String, Int>(); queue.map { e -> val n = (seen[e.key] ?: 0) + 1; seen[e.key] = n; "${e.key}#$n" } }
        LazyColumn(Modifier.fillMaxSize(), list) {
            itemsIndexed(queue, key = { i, _ -> keys[i] }) { i, it ->
                val cur = i == curIndex
                val idx by rememberUpdatedState(i)
                val source = remember { MutableInteractionSource() }
                val hover by source.collectIsHoveredAsState()
                Row(Modifier.fillMaxWidth().height(60.dp).clip(RoundedCornerShape(12.dp))
                    .background(when { dragging == i -> Color(0x55FFFFFF); cur -> Color(0x33FFFFFF); hover -> Color(0x14FFFFFF); else -> Color.Transparent })
                    .hoverable(source).pointerHoverIcon(Hand).clickable { Engine.jumpTo(i) }.padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    // Asa para arrastrar.
                    Icon(Icons.Rounded.DragIndicator, t("Arrastra para mover", "Drag to move"), Modifier.size(22.dp).pointerHoverIcon(androidx.compose.ui.input.pointer.PointerIcon(java.awt.Cursor(java.awt.Cursor.MOVE_CURSOR)))
                        .pointerInput(Unit) {
                            detectDragGestures(onDragStart = { dragging = idx; dragAcc = 0f }, onDragEnd = { dragging = -1 }, onDragCancel = { dragging = -1 }) { ch, d ->
                                ch.consume()
                                dragAcc += d.y
                                val from = dragging
                                if (from < 0) return@detectDragGestures
                                val last = Engine.queue.value.lastIndex
                                if (dragAcc > rowPx / 2 && from < last) { Engine.move(from, from + 1); dragging = from + 1; dragAcc -= rowPx }
                                else if (dragAcc < -rowPx / 2 && from > 0) { Engine.move(from, from - 1); dragging = from - 1; dragAcc += rowPx }
                            }
                        }, tint = Color.White.copy(alpha = if (hover || dragging == i) 0.8f else 0.25f))
                    ItemArt(it, Modifier.padding(start = 4.dp).size(40.dp), 8.dp, 16.dp)
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(it.title, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = if (cur) FontWeight.Bold else FontWeight.Normal)
                        Text(it.artist ?: it.folder, color = Color.White.copy(alpha = 0.6f), style = MaterialTheme.typography.bodySmall, maxLines = 1)
                    }
                    if (cur) PlayingBars(s.playing, Color.White)
                    else if (hover) {
                        if (i != curIndex + 1) RoundIcon(Icons.AutoMirrored.Rounded.QueueMusic, t("Poner la siguiente", "Play next"), { Engine.moveNext(i) }, size = 32.dp, tint = Color.White)
                        RoundIcon(Icons.Rounded.KeyboardArrowUp, t("Subir", "Move up"), { Engine.move(i, i - 1) }, size = 32.dp, tint = Color.White)
                        RoundIcon(Icons.Rounded.KeyboardArrowDown, t("Bajar", "Move down"), { Engine.move(i, i + 1) }, size = 32.dp, tint = Color.White)
                        RoundIcon(Icons.Rounded.Close, t("Quitar de la cola", "Remove from queue"), { Engine.removeAt(i)?.let { r -> undo = i to r } }, size = 32.dp, tint = Color.White)
                    }
                }
            }
        }
    }
}

/** Buscar en YouTube Music y añadir a la cola (al final o como siguiente). */
@Composable
private fun QueueAdd(onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var q by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<YtMusic.Track>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var added by remember { mutableStateOf(setOf<String>()) }
    fun go() { if (q.isBlank()) return; loading = true; scope.launch { results = runCatching { YtMusic.search(q.trim()).tracks.take(10) }.getOrDefault(emptyList()); loading = false } }
    Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp).clip(RoundedCornerShape(14.dp)).background(Color(0x22FFFFFF)).padding(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).height(40.dp).clip(RoundedCornerShape(20.dp)).background(Color(0x33000000)).padding(horizontal = 14.dp), contentAlignment = Alignment.CenterStart) {
                if (q.isEmpty()) Text(t("Buscar canciones para añadir", "Search songs to add"), color = Color.White.copy(alpha = 0.5f))
                androidx.compose.foundation.text.BasicTextField(q, { q = it }, singleLine = true, textStyle = MaterialTheme.typography.bodyLarge.copy(color = Color.White),
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(Color.White),
                    modifier = Modifier.fillMaxWidth().onPreviewKeyEvent { e -> if (e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown && e.key == androidx.compose.ui.input.key.Key.Enter) { go(); true } else false })
            }
            if (loading) CircularProgressIndicator(Modifier.padding(horizontal = 8.dp).size(20.dp), strokeWidth = 2.dp, color = Color.White)
            else RoundIcon(Icons.Rounded.Search, t("Buscar", "Search"), { go() }, size = 36.dp, tint = Color.White)
            RoundIcon(Icons.Rounded.Close, t("Cerrar", "Close"), onClose, size = 36.dp, tint = Color.White)
        }
        results.forEach { tr ->
            val done = tr.id in added
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                ArtBox(tr.thumb ?: "https://i.ytimg.com/vi/${tr.id}/hqdefault.jpg", tr.id, Modifier.size(36.dp), 8.dp, 16.dp)
                Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                    Text(tr.title, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                    Text(tr.artists, color = Color.White.copy(alpha = 0.6f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                }
                RoundIcon(Icons.AutoMirrored.Rounded.QueueMusic, t("Poner la siguiente", "Play next"), { Engine.playNext(tr.item()); added = added + tr.id }, size = 32.dp, tint = Color.White)
                RoundIcon(if (done) Icons.Rounded.Check else Icons.Rounded.Add, t("Añadir al final", "Add to the end"), { if (!done) { Engine.enqueue(listOf(tr.item())); added = added + tr.id } }, size = 32.dp, tint = Color.White, active = done)
            }
        }
    }
}
