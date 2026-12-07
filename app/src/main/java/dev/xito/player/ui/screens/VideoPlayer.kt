package dev.xito.player.ui.screens

import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyColumn
import android.content.Context
import android.media.AudioManager
import android.view.View
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import dev.xito.player.data.AppSettings
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.BrightnessMedium
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Forward30
import androidx.compose.material.icons.rounded.Forward5
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import dev.xito.player.features.CastSheet
import dev.xito.player.ui.components.LoadingBlob
import dev.xito.player.ui.components.MenuRow
import androidx.compose.material.icons.rounded.PictureInPicture
import dev.xito.player.data.I18n
import dev.xito.player.features.SongCard
import dev.xito.player.features.SongId
import dev.xito.player.features.SongIdCard
import dev.xito.player.features.VoiceAssistantEffect
import dev.xito.player.features.VoiceIndicator
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Replay30
import androidx.compose.material.icons.rounded.Replay5
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import dev.xito.player.data.Prefs
import dev.xito.player.data.formatTime
import dev.xito.player.playback.Player
import dev.xito.player.ui.components.ChaptersSheet
import dev.xito.player.ui.components.EqualizerSheet
import dev.xito.player.ui.components.ExpressiveButton
import dev.xito.player.ui.components.ExpressiveIconButton
import dev.xito.player.ui.components.ExpressiveTextButton
import dev.xito.player.ui.components.Gap
import dev.xito.player.ui.components.InfoSheet
import dev.xito.player.ui.components.JumpSheet
import dev.xito.player.ui.components.MoreSheet
import dev.xito.player.ui.components.QueueSheet
import dev.xito.player.ui.components.SleepSheet
import dev.xito.player.ui.components.SpeedSheet
import dev.xito.player.ui.components.TracksSheet
import dev.xito.player.ui.components.TransportControls
import dev.xito.player.ui.components.WavySlider
import dev.xito.player.ui.components.scallopShape
import dev.xito.player.ui.theme.MonoDigits
import kotlinx.coroutines.delay
import org.videolan.libvlc.MediaPlayer
import kotlin.math.abs
import kotlin.math.roundToInt

private data class Hud(val icon: ImageVector?, val text: String, val fraction: Float? = null)
private data class TapFx(val forward: Boolean, val id: Int, val count: Int)

private val ScaleModes = listOf(
    MediaPlayer.ScaleType.SURFACE_BEST_FIT to I18n.L("Ajustar"),
    MediaPlayer.ScaleType.SURFACE_FIT_SCREEN to I18n.L("Recortar"),
    MediaPlayer.ScaleType.SURFACE_FILL to I18n.L("Estirar"),
    MediaPlayer.ScaleType.SURFACE_16_9 to "16:9",
    MediaPlayer.ScaleType.SURFACE_4_3 to "4:3",
    MediaPlayer.ScaleType.SURFACE_ORIGINAL to I18n.L("Original"),
)

private val Glass = Color.White.copy(alpha = 0.16f)

@Composable
fun VideoPlayerScreen(
    inPip: Boolean,
    makeLayout: (Context) -> View,
    onBack: () -> Unit,
    onPip: (() -> Unit)?,
    onAsAudio: () -> Unit,
    onMinimize: () -> Unit,
    onRotate: () -> Unit,
    onPickSubtitle: () -> Unit,
    onVideoSize: (Int, Int) -> Unit,
    onPlaybackChanged: () -> Unit,
    getBrightness: () -> Float,
    setBrightness: (Float) -> Unit,
) {
    val state by Player.state.collectAsState()
    val settings by Prefs.settings.collectAsState()
    val context = LocalContext.current
    val audio = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }

    var controls by remember { mutableStateOf(true) }
    var locked by remember { mutableStateOf(false) }
    var scaleIndex by remember { mutableIntStateOf(settings.defaultScale.coerceIn(0, ScaleModes.lastIndex)) }
    val cfg by rememberUpdatedState(settings)
    var swipeTo by remember { mutableIntStateOf(0) }
    var sheet by remember { mutableStateOf<String?>(null) }
    // En pantallas estrechas (vídeo en vertical) los botones secundarios pasan al menú ⋮.
    val compact = LocalConfiguration.current.screenWidthDp < 600
    var hud by remember { mutableStateOf<Hud?>(null) }
    var flash by remember { mutableStateOf<Hud?>(null) }
    var tapFx by remember { mutableStateOf<TapFx?>(null) }
    var bump by remember { mutableIntStateOf(0) }
    // Con la pantalla bloqueada, atrás no cierra el vídeo: enseña el botón de desbloquear.
    androidx.activity.compose.BackHandler(enabled = locked) { controls = true; bump++ }
    var scrubbing by remember { mutableStateOf(false) }
    var holding by remember { mutableStateOf(false) }
    var showRemaining by remember { mutableStateOf(settings.showRemaining) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    LaunchedEffect(state.current?.key) { zoom = 1f; pan = Offset.Zero }
    // Avisos del motor (SponsorBlock…).
    LaunchedEffect(Unit) { Player.notices.collect { flash = Hud(Icons.Rounded.SkipNext, it) } }
    // Enlaces que resultan ser solo audio (p. ej. SoundCloud): pasan al reproductor de música.
    LaunchedEffect(state.audioOnlyStream) { if (state.audioOnlyStream) onAsAudio() }
    val step by rememberUpdatedState(settings.seekStep)
    val duration by rememberUpdatedState(state.duration)
    val canHold by rememberUpdatedState(settings.holdSpeed && state.playing)

    // Asistente de voz mientras el vídeo está abierto.
    val micOk = remember { androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED }
    VoiceAssistantEffect(settings.voice && micOk && !inPip)

    // Reconocer la canción que suena: a mano desde el menú, o sola cada cierto tiempo.
    var songCard by remember { mutableStateOf<SongCard?>(null) }
    var recognizeNow by remember { mutableIntStateOf(0) }
    suspend fun recognize(manual: Boolean) {
        val e = Player.state.value.current ?: return
        if (manual) songCard = SongCard.Listening
        when (val r = SongId.identify(context, e, Player.position.value, settings.auddToken, retry = manual)) {
            is SongId.Outcome.Found -> { songCard = SongCard.Found(r.match); delay(9000) }
            SongId.Outcome.NoMatch -> if (manual) { songCard = SongCard.Message(I18n.L("No se ha reconocido ninguna canción")); delay(3500) }
            is SongId.Outcome.Failed -> if (manual) { songCard = SongCard.Message(I18n.L(r.reason)); delay(4500) }
        }
        songCard = null
    }
    LaunchedEffect(recognizeNow) { if (recognizeNow > 0) recognize(manual = true) }
    LaunchedEffect(state.current?.key, settings.recognize, state.playing) {
        if (settings.recognize != 2 || !state.playing || state.current?.isNetwork == true) return@LaunchedEffect
        delay(12_000)
        while (true) { recognize(manual = false); delay(150_000) }
    }

    // Oculta los controles a los pocos segundos de reproducción.
    LaunchedEffect(controls, state.playing, bump, sheet, scrubbing) {
        if (controls && state.playing && sheet == null && !scrubbing) { delay(listOf(4000L, 6000L, 10000L).getOrElse(settings.controlsTimeout) { 4000L }); controls = false }
    }
    LaunchedEffect(flash) { if (flash != null) { delay(1100); flash = null } }
    LaunchedEffect(tapFx) { if (tapFx != null) { delay(650); tapFx = null } }
    LaunchedEffect(state.videoWidth, state.videoHeight) { onVideoSize(state.videoWidth, state.videoHeight) }
    LaunchedEffect(state.playing, state.videoWidth, state.videoHeight, settings.onLeave) { onPlaybackChanged() }
    LaunchedEffect(state.ended) { if (state.ended) onBack() }
    // Aplica el modo de imagen elegido en Ajustes cuando aparece la imagen.
    LaunchedEffect(state.vout, state.current?.key) { if (state.vout > 0 && scaleIndex != 0) Player.setScale(ScaleModes[scaleIndex].first) }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = makeLayout,
            modifier = Modifier.fillMaxSize().graphicsLayer { scaleX = zoom; scaleY = zoom; translationX = pan.x; translationY = pan.y },
        )

        // Capa de gestos: toque, doble toque, mantener pulsado y deslizamientos.
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(locked, settings.pinchZoom) {
                    if (locked || !settings.pinchZoom) return@pointerInput
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        do {
                            val event = awaitPointerEvent()
                            if (event.changes.count { it.pressed } >= 2) {
                                val z = event.calculateZoom()
                                val p = event.calculatePan()
                                zoom = (zoom * z).coerceIn(1f, 4f)
                                val maxX = size.width * (zoom - 1) / 2
                                val maxY = size.height * (zoom - 1) / 2
                                pan = Offset((pan.x + p.x).coerceIn(-maxX, maxX), (pan.y + p.y).coerceIn(-maxY, maxY))
                                if (zoom <= 1.01f) pan = Offset.Zero
                                hud = Hud(Icons.Rounded.ZoomIn, I18n.L("Zoom %.1f×").format(zoom))
                                event.changes.forEach { it.consume() }
                            }
                        } while (event.changes.any { it.pressed })
                        if (hud?.icon == Icons.Rounded.ZoomIn) hud = null
                    }
                }
                .pointerInput(locked) {
                    detectTapGestures(
                        onPress = {
                            tryAwaitRelease()
                            if (holding) { holding = false; Player.holdSpeed(false) }
                        },
                        onLongPress = { if (!locked && canHold) { holding = true; Player.holdSpeed(true) } },
                        onTap = { controls = !controls; bump++ },
                        onDoubleTap = { o ->
                            if (locked) return@detectTapGestures
                            val third = size.width / 3f
                            val forward = o.x > third * 2
                            if (cfg.doubleTapSeek && (o.x < third || forward)) {
                                Player.seekBy((if (forward) 1 else -1) * step * 1000L)
                                val prev = tapFx
                                tapFx = TapFx(forward, (prev?.id ?: 0) + 1, if (prev?.forward == forward) prev.count + 1 else 1)
                            } else {
                                Player.toggle()
                            }
                        },
                    )
                }
                .pointerInput(locked) {
                    if (locked) return@pointerInput
                    var mode = 0
                    var startValue = 0f
                    var accum = 0f
                    var startPos = 0L
                    var target = 0L
                    val edge = 44.dp.toPx()
                    val maxVol = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                    detectDragGestures(
                        // Los bordes superior e inferior se dejan para los gestos del sistema.
                        onDragStart = { o -> mode = if (o.y < edge || o.y > size.height - edge) -1 else 0; accum = 0f },
                        onDragEnd = {
                            if (mode == 1) Player.seekTo(target)
                            if (mode == 4) { if (swipeTo > 0) Player.next() else if (swipeTo < 0) Player.previous() }
                            swipeTo = 0
                            hud = null
                        },
                        onDragCancel = { hud = null },
                    ) { change, drag ->
                        if (mode == 0) {
                            mode = when {
                                abs(drag.x) > abs(drag.y) -> when (cfg.swipeAction) {
                                    0 -> if (duration > 0) 1 else -1
                                    1 -> 4
                                    else -> -1
                                }
                                change.position.x < size.width / 2f -> if (cfg.gestureBrightness) 2 else -1
                                else -> if (cfg.gestureVolume) 3 else -1
                            }
                            startPos = Player.position.value
                            startValue = when (mode) {
                                2 -> getBrightness()
                                3 -> audio.getStreamVolume(AudioManager.STREAM_MUSIC) / maxVol.toFloat()
                                else -> 0f
                            }
                        }
                        when (mode) {
                            1 -> {
                                accum += drag.x
                                val span = duration.coerceIn(30_000L, 150_000L)
                                val delta = (accum / size.width * span).toLong()
                                target = (startPos + delta).coerceIn(0L, duration)
                                val d = target - startPos
                                hud = Hud(if (d >= 0) Icons.Rounded.FastForward else Icons.Rounded.FastRewind, "${formatTime(target)}  (${if (d >= 0) "+" else "−"}${formatTime(abs(d))})")
                            }
                            4 -> {
                                // Deslizar de lado cambia de vídeo: hace falta arrastrar un cuarto de pantalla.
                                accum += drag.x
                                swipeTo = if (accum < -size.width / 4f) 1 else if (accum > size.width / 4f) -1 else 0
                                val isLive = Player.state.value.current?.live == true
                                hud = when (swipeTo) {
                                    1 -> Hud(Icons.Rounded.SkipNext, if (isLive) I18n.L("Canal siguiente") else I18n.L("Vídeo siguiente"))
                                    -1 -> Hud(Icons.Rounded.SkipPrevious, if (isLive) I18n.L("Canal anterior") else I18n.L("Vídeo anterior"))
                                    else -> Hud(null, if (isLive) I18n.L("Sigue deslizando para cambiar de canal") else I18n.L("Sigue deslizando para cambiar de vídeo"))
                                }
                            }
                            2 -> {
                                accum -= drag.y
                                val v = (startValue + accum / (size.height * 0.7f)).coerceIn(0.01f, 1f)
                                setBrightness(v)
                                hud = Hud(Icons.Rounded.BrightnessMedium, "${(v * 100).roundToInt()} %", v)
                            }
                            3 -> {
                                accum -= drag.y
                                val v = (startValue + accum / (size.height * 0.7f)).coerceIn(0f, 1f)
                                runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, (v * maxVol).roundToInt(), 0) }
                                hud = Hud(Icons.AutoMirrored.Rounded.VolumeUp, "${(v * 100).roundToInt()} %", v)
                            }
                        }
                        if (mode > 0) change.consume()
                    }
                },
        )

        // Subtítulos automáticos (hechos en el móvil).
        dev.xito.player.ui.components.AutoSubsOverlay(lifted = controls && !locked && !inPip, small = inPip, modifier = Modifier.align(Alignment.BottomCenter))

        if (inPip) return@Box

        // Indicador de doble toque.
        listOf(false, true).forEach { forward ->
            AnimatedVisibility(
                tapFx?.forward == forward,
                Modifier.align(if (forward) Alignment.CenterEnd else Alignment.CenterStart).padding(horizontal = 56.dp),
                enter = scaleIn(spring(0.5f, 500f)) + fadeIn(), exit = fadeOut(tween(250)) + scaleOut(targetScale = 1.2f),
            ) {
                val count = remember { mutableIntStateOf(1) }
                tapFx?.takeIf { it.forward == forward }?.let { count.intValue = it.count }
                Column(
                    Modifier.size(104.dp).clip(remember { scallopShape(9, 0.07f) }).background(Color.White.copy(alpha = 0.22f)),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                ) {
                    Icon(if (forward) Icons.Rounded.FastForward else Icons.Rounded.FastRewind, null, tint = Color.White, modifier = Modifier.size(30.dp))
                    Text("${settings.seekStep * count.intValue} s", color = Color.White, style = MaterialTheme.typography.labelLarge)
                }
            }
        }

        if (state.resolving) {
            Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                LoadingBlob(size = 64.dp)
                Gap(14.dp)
                androidx.compose.animation.AnimatedContent(state.resolveStage ?: I18n.L("Preparando el enlace…"), label = "stage") { t ->
                    Text(t, color = Color.White, style = MaterialTheme.typography.titleSmall, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                }
            }
        } else if (state.casting != null) {
            // En la tele: la miniatura desenfocada de fondo y ondas saliendo del icono. Fondo negro debajo para tapar el
            // último fotograma del vídeo en el móvil (salía una franja gris).
            Box(Modifier.fillMaxSize().background(Color.Black))
            state.current?.art?.let { art ->
                coil3.compose.AsyncImage(art, null, Modifier.fillMaxSize().blur(28.dp).graphicsLayer { alpha = 0.45f }, contentScale = androidx.compose.ui.layout.ContentScale.Crop)
            }
            Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                dev.xito.player.features.CastWaves(Modifier.size(120.dp), MaterialTheme.colorScheme.primary)
                Gap(8.dp)
                Text(I18n.L("Reproduciendo en {0}", state.casting.orEmpty()), color = Color.White, style = MaterialTheme.typography.titleLarge)
                Text(state.current?.title.orEmpty(), color = Color.White.copy(alpha = 0.75f), style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                Gap(4.dp)
                Text(I18n.L("Usa los botones de volumen del móvil para la tele"), color = Color.White.copy(alpha = 0.55f), style = MaterialTheme.typography.labelMedium)
            }
        }
        if (state.buffering && !state.playing && !state.error && !state.resolving) {
            LoadingBlob(Modifier.align(Alignment.Center), size = 64.dp)
        }

        if (state.error) {
            Column(Modifier.align(Alignment.Center).padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Rounded.ErrorOutline, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.error)
                Gap(12.dp)
                Text(I18n.L("No se puede reproducir"), color = Color.White, style = MaterialTheme.typography.headlineSmall)
                Text(state.errorText ?: I18n.L("El archivo o el enlace no está disponible o no es compatible."), color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.bodyMedium, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                Gap(20.dp)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ExpressiveTextButton(I18n.L("Volver"), Icons.AutoMirrored.Rounded.ArrowBack, onBack, primary = false)
                    ExpressiveTextButton(I18n.L("Reintentar"), Icons.Rounded.Refresh, { Player.retry() })
                }
            }
        }

        val show = controls && !locked
    val live = state.current?.live == true
        val insets = Modifier.windowInsetsPadding(WindowInsets.safeDrawing)

        // Barra superior
        AnimatedVisibility(show, Modifier.align(Alignment.TopCenter), enter = slideInVertically { -it } + fadeIn(), exit = slideOutVertically { -it } + fadeOut()) {
            Box(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.75f), Color.Transparent)))) {
                Row(insets.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 36.dp), verticalAlignment = Alignment.CenterVertically) {
                    ExpressiveIconButton(Icons.AutoMirrored.Rounded.ArrowBack, onBack, container = Glass, contentColor = Color.White, description = I18n.L("Atrás"))
                    if (live) LiveTitle(state, Modifier.weight(1f).padding(horizontal = 14.dp))
                    else Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                        Text(state.current?.title.orEmpty(), color = Color.White, style = MaterialTheme.typography.titleMedium, maxLines = 1, modifier = Modifier.basicMarquee())
                        if (state.queue.size > 1) Text("${state.index + 1} de ${state.queue.size}", color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.bodySmall)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!compact) {
                            ExpressiveIconButton(Icons.Rounded.PictureInPicture, onMinimize, container = Glass, contentColor = Color.White, description = I18n.L("Ventana dentro de la app"))
                            ExpressiveIconButton(Icons.Rounded.Headphones, onAsAudio, container = Glass, contentColor = Color.White, description = I18n.L("Seguir solo con el sonido"))
                        }
                        ExpressiveIconButton(if (state.casting != null) Icons.Rounded.CastConnected else Icons.Rounded.Cast, { sheet = "cast" }, selected = state.casting != null, container = Glass, contentColor = Color.White, description = I18n.L("Enviar a TV o altavoz"))
                        ExpressiveIconButton(Icons.Rounded.Subtitles, { sheet = "tracks" }, container = Glass, contentColor = Color.White, description = I18n.L("Audio y subtítulos"))
                        if (onPip != null && !compact) ExpressiveIconButton(Icons.Rounded.PictureInPictureAlt, onPip, container = Glass, contentColor = Color.White, description = I18n.L("Ventana flotante"))
                    }
                }
            }
        }

        // Controles centrales: retroceder · reproducir/pausar · avanzar
        AnimatedVisibility(show && !state.error, Modifier.align(Alignment.Center), enter = scaleIn(spring(0.6f, 400f), initialScale = 0.8f) + fadeIn(), exit = scaleOut(targetScale = 0.9f) + fadeOut()) {
            val (back, forward) = when (settings.seekStep) {
                5 -> Icons.Rounded.Replay5 to Icons.Rounded.Forward5
                10 -> Icons.Rounded.Replay10 to Icons.Rounded.Forward10
                30 -> Icons.Rounded.Replay30 to Icons.Rounded.Forward30
                else -> Icons.Rounded.FastRewind to Icons.Rounded.FastForward
            }
            // En directo, los botones de los lados cambian de canal (como el mando de la tele).
            if (live) TransportControls(
                state.playing, { Player.previous(); bump++ }, { Player.toggle(); bump++ }, { Player.next(); bump++ },
                Modifier.width(300.dp), height = 72.dp, sideContainer = Glass, sideContent = Color.White,
                previousIcon = Icons.Rounded.KeyboardArrowDown, nextIcon = Icons.Rounded.KeyboardArrowUp, previousLabel = I18n.L("Canal anterior"), nextLabel = I18n.L("Canal siguiente"),
            ) else TransportControls(
                state.playing, { Player.seekBy(-settings.seekStep * 1000L); bump++ }, { Player.toggle(); bump++ }, { Player.seekBy(settings.seekStep * 1000L); bump++ },
                Modifier.width(300.dp), height = 72.dp, sideContainer = Glass, sideContent = Color.White,
                previousIcon = back, nextIcon = forward, previousLabel = I18n.L("Retroceder"), nextLabel = I18n.L("Avanzar"),
            )
        }

        // Barra inferior
        AnimatedVisibility(show, Modifier.align(Alignment.BottomCenter), enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut()) {
            Box(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.8f))))) {
                Column(insets.padding(start = 16.dp, end = 16.dp, top = 40.dp, bottom = 18.dp)) {
                    if (live) LiveProgramBar(state)
                    else VideoSeekBar(state, settings.wavy, showRemaining, { showRemaining = !showRemaining; bump++ }) { scrubbing = it; bump++ }
                    Gap(6.dp)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ExpressiveIconButton(Icons.Rounded.Lock, { locked = true; controls = false }, container = Glass, contentColor = Color.White, description = I18n.L("Bloquear"))
                        ExpressiveIconButton(Icons.Rounded.AspectRatio, {
                            scaleIndex = (scaleIndex + 1) % ScaleModes.size
                            Player.setScale(ScaleModes[scaleIndex].first)
                            flash = Hud(Icons.Rounded.AspectRatio, ScaleModes[scaleIndex].second)
                            bump++
                        }, selected = scaleIndex != 0, container = Glass, contentColor = Color.White, description = I18n.L("Relación de aspecto"))
                        ExpressiveIconButton(Icons.Rounded.ScreenRotation, { onRotate(); bump++ }, container = Glass, contentColor = Color.White, description = I18n.L("Girar"))
                        if (zoom > 1.01f) ExpressiveButton({ zoom = 1f; pan = Offset.Zero; bump++ }, Modifier.height(48.dp), container = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary) {
                            Text("%.1f× ✕".format(zoom), Modifier.padding(horizontal = 12.dp), style = MonoDigits)
                        }
                        Box(Modifier.weight(1f))
                        if (live) {
                            // Directo: volver al directo (si se ha retrasado), lista de canales y programación.
                            val behind = state.duration > 60_000 && state.duration - Player.position.collectAsState().value > 30_000
                            if (behind) ExpressiveTextButton(I18n.L("Ir al directo"), Icons.Rounded.FiberManualRecord, { Player.seekTo(state.duration); bump++ })
                            if (state.queue.size > 1) ExpressiveIconButton(Icons.AutoMirrored.Rounded.List, { sheet = "channels" }, container = Glass, contentColor = Color.White, description = I18n.L("Canales"))
                            if (state.current?.epg != null) ExpressiveIconButton(Icons.Rounded.CalendarMonth, { sheet = "guide" }, container = Glass, contentColor = Color.White, description = I18n.L("Programación"))
                        } else if (state.queue.size > 1 && !compact) {
                            ExpressiveIconButton(Icons.Rounded.SkipPrevious, { Player.previous(); bump++ }, container = Glass, contentColor = Color.White, description = I18n.L("Vídeo anterior"))
                            ExpressiveIconButton(Icons.Rounded.SkipNext, { Player.next(); bump++ }, container = Glass, contentColor = Color.White, description = I18n.L("Vídeo siguiente"))
                        }
                        if (!live) ExpressiveButton(
                            { sheet = "speed" }, Modifier.height(48.dp).widthIn(min = 72.dp),
                            container = if (state.speed != 1f) MaterialTheme.colorScheme.primary else Glass,
                            contentColor = if (state.speed != 1f) MaterialTheme.colorScheme.onPrimary else Color.White,
                        ) { Text("%.2f×".format(state.speed).replace(",", "."), Modifier.padding(horizontal = 14.dp), style = MonoDigits) }
                        ExpressiveIconButton(Icons.Rounded.MoreVert, { sheet = "more" }, selected = state.abStart >= 0 || state.boost > 100, container = Glass, contentColor = Color.White, description = I18n.L("Más opciones"))
                    }
                }
            }
        }

        if (!locked && !state.error) SkipOverlay(state, settings)
        SongIdCard(songCard, Modifier.align(Alignment.TopEnd).padding(top = if (controls && !locked) 104.dp else 24.dp, end = 20.dp))
        VoiceIndicator(Modifier.align(Alignment.TopEnd).padding(top = if (controls && !locked) 104.dp else 20.dp, end = 20.dp))

        // Pantalla bloqueada
        AnimatedVisibility(controls && locked, Modifier.align(Alignment.BottomCenter).padding(bottom = 40.dp), enter = scaleIn(spring(0.6f, 400f)) + fadeIn(), exit = fadeOut()) {
            ExpressiveTextButton(I18n.L("Desbloquear"), Icons.Rounded.LockOpen, { locked = false; bump++ })
        }

        // Aviso de gesto (brillo, volumen, salto, 2×) o de cambio de modo
        val shownHud = hud ?: (if (holding) Hud(Icons.Rounded.FastForward, I18n.L("Velocidad {0}×", listOf("1,5", "2", "3").getOrElse(settings.holdRate) { "2" })) else flash)
        val lastHud = remember { mutableStateOf<Hud?>(null) }
        if (shownHud != null) lastHud.value = shownHud
        AnimatedVisibility(shownHud != null, Modifier.align(Alignment.TopCenter).padding(top = 84.dp), enter = scaleIn(spring(0.6f, 500f), initialScale = 0.7f) + fadeIn(), exit = fadeOut(tween(200))) {
            lastHud.value?.let { h ->
                Row(
                    Modifier.clip(CircleShape).background(Color.Black.copy(alpha = 0.72f)).padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (h.icon != null) Icon(h.icon, null, tint = MaterialTheme.colorScheme.primary)
                    if (h.fraction != null) LinearProgressIndicator({ h.fraction }, Modifier.width(120.dp).height(6.dp).clip(CircleShape), drawStopIndicator = {})
                    Text(h.text, color = Color.White, style = MonoDigits)
                }
            }
        }
    }

    when (sheet) {
        "tracks" -> TracksSheet({ sheet = null }, onPickSubtitle)
        "speed" -> SpeedSheet { sheet = null }
        "more" -> MoreSheet(video = true, { sheet = null }, { sheet = it }) {
            if (compact) {
                if (state.queue.size > 1) {
                    MenuRow(Icons.Rounded.SkipNext, I18n.L("Vídeo siguiente")) { Player.next(); sheet = null }
                    MenuRow(Icons.Rounded.SkipPrevious, I18n.L("Vídeo anterior")) { Player.previous(); sheet = null }
                }
                MenuRow(Icons.Rounded.PictureInPicture, I18n.L("Ventana dentro de la app")) { sheet = null; onMinimize() }
                if (onPip != null) MenuRow(Icons.Rounded.PictureInPictureAlt, I18n.L("Ventana flotante")) { sheet = null; onPip() }
                MenuRow(Icons.Rounded.Headphones, I18n.L("Seguir solo con el sonido")) { sheet = null; onAsAudio() }
            }
            // Vídeos de YouTube y otras webs: descargarlos sin salir del reproductor.
            val link = state.current?.uri?.takeIf { dev.xito.player.features.Resolver.needsResolve(it) }?.toString()
            if (link != null) {
                val ctx = androidx.compose.ui.platform.LocalContext.current
                MenuRow(Icons.Rounded.Download, I18n.L("Descargar vídeo")) { sheet = null; dev.xito.player.ui.components.startDownload(ctx, link, false) }
                MenuRow(Icons.Rounded.LibraryMusic, I18n.L("Descargar audio (MP3)")) { sheet = null; dev.xito.player.ui.components.startDownload(ctx, link, true) }
            }
        }
        "cast" -> CastSheet { sheet = null }
        "sleep" -> SleepSheet { sheet = null }
        "eq" -> EqualizerSheet { sheet = null }
        "jump" -> JumpSheet { sheet = null }
        "chapters" -> ChaptersSheet { sheet = null }
        "queue" -> QueueSheet { sheet = null }
        "info" -> InfoSheet(I18n.L("Información"), remember { Player.mediaInfo() }, { sheet = null })
        "songid" -> { sheet = null; recognizeNow++ }
        "detected" -> dev.xito.player.features.DetectedSheet { sheet = null }
        "channels" -> ChannelsSheet(state) { sheet = null }
        "guide" -> GuideNowSheet(state) { sheet = null }
    }
}

/** Título en directo: logo, nombre del canal, "EN DIRECTO" y el número de canal. */
@Composable
private fun LiveTitle(state: Player.State, modifier: Modifier) {
    val e = state.current ?: return
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        if (e.thumb != null) coil3.compose.AsyncImage(e.thumb, null, Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).background(Color.White).padding(3.dp), contentScale = androidx.compose.ui.layout.ContentScale.Fit)
        Column(Modifier.padding(start = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(e.title, color = Color.White, style = MaterialTheme.typography.titleMedium, maxLines = 1, modifier = Modifier.weight(1f, fill = false))
                Text(I18n.L("EN DIRECTO"), Modifier.padding(start = 8.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xFFE53935)).padding(horizontal = 6.dp, vertical = 1.dp),
                    color = Color.White, style = MaterialTheme.typography.labelSmall)
            }
            if (state.queue.size > 1) Text(I18n.L("Canal {0} de {1}", state.index + 1, state.queue.size), color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** En lugar de la barra de tiempo: el programa de ahora, a qué hora empezó y acaba, y cuánto lleva. */
@Composable
private fun LiveProgramBar(state: Player.State) {
    val e = state.current ?: return
    var tick by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(20_000); tick++ } }
    val epgVersion by dev.xito.player.data.Epg.version.collectAsState()
    val now = remember(e.epg, tick, epgVersion) { dev.xito.player.data.Epg.now(e.epg) }
    val next = remember(e.epg, tick, epgVersion) { dev.xito.player.data.Epg.upcoming(e.epg, 2).getOrNull(if (now != null) 1 else 0) }
    Column(Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
        if (now != null) {
            Text(now.title, color = Color.White, style = MaterialTheme.typography.titleSmall, maxLines = 1, modifier = Modifier.basicMarquee())
            val f = ((System.currentTimeMillis() - now.start).toFloat() / (now.stop - now.start).coerceAtLeast(1)).coerceIn(0f, 1f)
            Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(dev.xito.player.data.Epg.hhmm(now.start), color = Color.White.copy(alpha = 0.75f), style = MonoDigits)
                LinearProgressIndicator({ f }, Modifier.weight(1f).padding(horizontal = 10.dp).height(5.dp).clip(CircleShape), color = Color(0xFFE53935), trackColor = Color.White.copy(alpha = 0.25f), drawStopIndicator = {})
                Text(dev.xito.player.data.Epg.hhmm(now.stop), color = Color.White.copy(alpha = 0.75f), style = MonoDigits)
            }
            if (next != null) Text(I18n.L("Después: {0}", next.title), Modifier.padding(top = 4.dp), color = Color.White.copy(alpha = 0.65f), style = MaterialTheme.typography.bodySmall, maxLines = 1)
        } else {
            Text(e.artist.ifBlank { I18n.L("En directo") }, color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.bodyMedium, maxLines = 1)
        }
    }
}

/** Lista de canales para cambiar sin salir del reproductor, con lo que emite cada uno. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun ChannelsSheet(state: Player.State, onDismiss: () -> Unit) {
    val list = rememberLazyListState(initialFirstVisibleItemIndex = (state.index - 2).coerceAtLeast(0))
    dev.xito.player.ui.components.XitoBottomSheet(onDismiss) {
        Text(I18n.L("Canales"), Modifier.padding(start = 22.dp, bottom = 8.dp), style = MaterialTheme.typography.titleLarge)
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 520.dp), state = list, contentPadding = PaddingValues(bottom = 24.dp)) {
            items(state.queue.size) { i ->
                val e = state.queue[i]
                val sel = i == state.index
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp).clip(RoundedCornerShape(16.dp))
                    .background(if (sel) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                    .clickable { Player.jumpTo(i); onDismiss() }.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${i + 1}", Modifier.width(34.dp), style = MonoDigits, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Box(Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)).background(Color.White), contentAlignment = Alignment.Center) {
                        if (e.thumb != null) coil3.compose.AsyncImage(e.thumb, null, Modifier.fillMaxSize().padding(4.dp), contentScale = androidx.compose.ui.layout.ContentScale.Fit)
                    }
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Text(e.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, color = if (sel) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface)
                        val now = remember(e.epg) { dev.xito.player.data.Epg.now(e.epg)?.title }
                        Text(now ?: e.artist, style = MaterialTheme.typography.bodySmall, maxLines = 1, color = if (now != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

/** Programación del canal que se está viendo. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun GuideNowSheet(state: Player.State, onDismiss: () -> Unit) {
    val e = state.current ?: return
    val shows = remember(e.epg) { dev.xito.player.data.Epg.upcoming(e.epg, 16) }
    dev.xito.player.ui.components.XitoBottomSheet(onDismiss) {
        Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(horizontal = 22.dp).padding(bottom = 28.dp)) {
            Text(e.title, style = MaterialTheme.typography.headlineSmall)
            Text(I18n.L("Programación"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Gap(12.dp)
            if (shows.isEmpty()) Text(I18n.L("No hay guía para este canal ahora mismo."))
            shows.forEachIndexed { i, sh ->
                val nowOn = i == 0 && sh.start <= System.currentTimeMillis()
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (nowOn) MaterialTheme.colorScheme.primaryContainer else Color.Transparent).padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Text(dev.xito.player.data.Epg.hhmm(sh.start), Modifier.width(56.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    Text(sh.title, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 2)
                }
            }
        }
    }
}

@Composable
private fun VideoSeekBar(state: Player.State, wavy: Boolean, remaining: Boolean, onToggleRemaining: () -> Unit, onScrubbing: (Boolean) -> Unit) {
    val position by Player.position.collectAsState()
    var scrub by remember { mutableStateOf<Float?>(null) }
    val duration = state.duration
    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        val shown = scrub?.let { (it * duration).toLong() } ?: position
        Text(formatTime(shown), color = if (scrub != null) MaterialTheme.colorScheme.primary else Color.White, style = MonoDigits)
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            if (state.abStart >= 0) Text(
                if (state.abEnd > 0) I18n.L("Repitiendo {0} – {1}", formatTime(state.abStart), formatTime(state.abEnd)) else I18n.L("A en {0}", formatTime(state.abStart)),
                color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium, maxLines = 1,
            )
        }
        Text(
            when {
                duration <= 0 -> I18n.L("En directo")
                remaining -> "−" + formatTime(duration - shown)
                else -> formatTime(duration)
            },
            Modifier.clickable(remember { MutableInteractionSource() }, null, onClick = onToggleRemaining),
            color = Color.White.copy(alpha = 0.85f), style = MonoDigits, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
    WavySlider(
        value = if (duration > 0) position / duration.toFloat() else 0f,
        onSeek = { Player.seekTo((it * duration).toLong()) },
        playing = state.playing, wavy = wavy, enabled = duration > 0 && state.seekable,
        onScrub = { scrub = it; onScrubbing(it != null) },
        inactiveColor = Color.White.copy(alpha = 0.3f),
        height = 40.dp,
    )
}

private val IntroWords = listOf("intro", "opening", "apertura", "cabecera", "recap", "resumen")
private val CreditWords = listOf("credit", I18n.L("crédito"), "credito", "ending", "outro", "cierre")

/** Tramo (inicio, fin) del primer capítulo cuyo nombre contiene alguna de las palabras. */
private fun chapterRange(chapters: List<Player.ChapterInfo>, duration: Long, words: List<String>): Pair<Long, Long>? {
    val i = chapters.indexOfFirst { c -> words.any { c.name.lowercase().contains(it) } || (words === IntroWords && c.name.trim().lowercase() == "op") || (words === CreditWords && c.name.trim().lowercase() == "ed") }
    if (i < 0) return null
    val end = chapters.getOrNull(i + 1)?.time ?: duration
    return if (end > chapters[i].time) chapters[i].time to end else null
}

/**
 * Botón "Saltar intro" y aviso de "siguiente vídeo" con cuenta atrás, como en las plataformas de series.
 * La intro y los créditos salen de los capítulos del archivo o de las marcas hechas a mano para la carpeta.
 */
@Composable
private fun BoxScope.SkipOverlay(state: Player.State, settings: AppSettings) {
    val position by Player.position.collectAsState()
    val marks by Prefs.introVersion.collectAsState()
    val autoVersion by dev.xito.player.features.IntroDetector.version.collectAsState()
    val entry = state.current ?: return
    // En directo no hay intro, créditos ni "siguiente episodio" (antes, en canales con retroceso, podía cambiar de canal solo).
    if (entry.live) return
    val duration = state.duration
    // Prioridad: capítulos del archivo → marcas hechas a mano para la serie → detección automática.
    val auto = remember(entry.key, autoVersion) { if (settings.autoIntro) dev.xito.player.features.IntroDetector.marksOf(entry.key) else null }
    val intro = remember(entry.key, state.chapters, marks, duration, auto) {
        chapterRange(state.chapters, duration, IntroWords) ?: Prefs.introOf(entry.folderPath) ?: auto?.takeIf { it.hasIntro }?.let { it.introStart to it.introEnd }
    }
    val credits = remember(entry.key, state.chapters, marks, duration, auto) { Player.creditsStart() }
    var dismissed by remember { mutableStateOf<String?>(null) }
    var skipped by remember { mutableStateOf<String?>(null) }
    val introEnd = intro?.second ?: 0L
    // Solo cuando de verdad se está viendo la intro (no en el instante de cargar, antes de ir al punto donde lo dejaste).
    val inIntro = settings.skipIntro != 2 && intro != null && duration > 0 && state.playing &&
        position >= intro.first + 400 && position < intro.second - 1500

    AnimatedVisibility(
        inIntro && settings.skipIntro == 0, Modifier.align(Alignment.BottomEnd).padding(end = 24.dp, bottom = 168.dp),
        enter = slideInHorizontally(spring(0.7f, 350f)) { it } + fadeIn(), exit = slideOutHorizontally { it } + fadeOut(),
    ) { ExpressiveTextButton(I18n.L("Saltar intro"), Icons.Rounded.SkipNext, { skipped = entry.key; Player.seekTo(introEnd) }) }

    val next = remember(entry.key, state.queue.size, state.index) { Player.upcoming() }
    val threshold = settings.nextSeconds * 1000L
    val nearEnd = duration > 60_000 && position > 0 && ((threshold > 0 && duration - position <= threshold) || (credits != null && position >= credits))
    val showNext = next != null && nearEnd && dismissed != entry.key && !state.ended
    val count = remember(entry.key) { Animatable(0f) }
    LaunchedEffect(showNext, settings.autoNext, state.playing) {
        if (showNext && settings.autoNext && state.playing) {
            count.animateTo(1f, tween(((1f - count.value) * 10_000).toInt().coerceAtLeast(1), easing = LinearEasing))
            Player.next()
        }
    }
    AnimatedVisibility(
        showNext, Modifier.align(Alignment.BottomEnd).padding(end = 24.dp, bottom = 168.dp),
        enter = slideInHorizontally(spring(0.7f, 350f)) { it } + fadeIn(), exit = slideOutHorizontally { it } + fadeOut(),
    ) {
        Column(Modifier.width(280.dp).clip(RoundedCornerShape(28.dp)).background(Color.Black.copy(alpha = 0.78f)).padding(14.dp)) {
            Text(I18n.L("A CONTINUACIÓN"), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelSmall)
            Text(next?.title.orEmpty(), color = Color.White, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Gap(10.dp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // El botón se va rellenando: al completarse pasa solo al siguiente vídeo.
                Box(Modifier.weight(1.3f).height(46.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)).clickable { Player.next() }) {
                    Box(Modifier.fillMaxWidth(if (settings.autoNext) count.value else 1f).height(46.dp).background(MaterialTheme.colorScheme.primary))
                    Row(Modifier.align(Alignment.Center), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.SkipNext, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onPrimary)
                        Text(" " + I18n.L("Siguiente"), color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelLarge)
                    }
                }
                Box(Modifier.weight(1f).height(46.dp).clip(CircleShape).background(Glass).clickable { dismissed = entry.key }, contentAlignment = Alignment.Center) {
                    Text(I18n.L("Seguir viendo"), color = Color.White, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                }
            }
        }
    }
}
