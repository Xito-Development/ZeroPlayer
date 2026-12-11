package dev.xito.player.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material3.AssistChip
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.core.content.ContextCompat
import dev.xito.player.data.I18n
import dev.xito.player.data.Prefs
import dev.xito.player.features.AudioVisualizer
import dev.xito.player.features.LyricsView
import dev.xito.player.features.VoiceAssistantEffect
import dev.xito.player.features.VoiceIndicator
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.rememberInfiniteTransition
import dev.xito.player.ui.components.ExpressiveLoader
import dev.xito.player.ui.components.liquidGlass
import dev.xito.player.ui.components.glassSurface
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideInHorizontally
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.palette.graphics.Palette
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import dev.xito.player.data.Library
import dev.xito.player.data.MediaEntry
import dev.xito.player.data.formatTime
import dev.xito.player.playback.Player
import dev.xito.player.ui.components.Artwork
import dev.xito.player.ui.components.ChaptersSheet
import dev.xito.player.ui.components.EqualizerSheet
import dev.xito.player.ui.components.InfoSheet
import dev.xito.player.ui.components.JumpSheet
import dev.xito.player.ui.components.LocalActions
import dev.xito.player.ui.components.MoreSheet
import dev.xito.player.ui.components.ExpressiveButton
import dev.xito.player.ui.components.ExpressiveIconButton
import dev.xito.player.ui.components.Gap
import dev.xito.player.ui.components.PlayPauseIcon
import dev.xito.player.ui.components.QueueSheet
import dev.xito.player.ui.components.SleepSheet
import dev.xito.player.ui.components.SpeedSheet
import dev.xito.player.ui.components.TransportControls
import dev.xito.player.ui.components.WavyProgress
import dev.xito.player.ui.components.WavySlider
import dev.xito.player.ui.theme.MonoDigits
import dev.xito.player.ui.theme.XitoTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

val MiniPlayerHeight = 70.dp

/** Color principal de una carátula, para teñir el reproductor con él. */
@Composable
fun rememberArtSeed(model: Any?): Color? {
    val context = LocalContext.current
    val seed by produceState<Color?>(null, model) {
        value = if (model == null) null else withContext(Dispatchers.Default) {
            runCatching {
                val result = context.imageLoader.execute(ImageRequest.Builder(context).data(model).size(96).allowHardware(false).build())
                val bitmap = (result as? SuccessResult)?.image?.toBitmap() ?: return@runCatching null
                val p = Palette.from(bitmap).maximumColorCount(12).generate()
                (p.vibrantSwatch ?: p.lightVibrantSwatch ?: p.darkVibrantSwatch ?: p.dominantSwatch)?.rgb?.let { Color(it) }
            }.getOrNull()
        }
    }
    return seed
}

/**
 * Reproductor de música: una barra flotante que se arrastra hacia arriba y se
 * convierte en la pantalla completa. [progress] va de 0 (barra) a 1 (pantalla).
 */
@Composable
fun PlayerSheet(progress: Animatable<Float, *>, collapsedBottom: Dp) {
    val state by Player.state.collectAsState()
    val current = state.current?.takeIf { state.audioMode } ?: return
    val settings by Prefs.settings.collectAsState()
    val scope = rememberCoroutineScope()
    val seed = if (settings.artColors) rememberArtSeed(current.art) else null
    val settle = spring<Float>(dampingRatio = 0.82f, stiffness = 320f)
    // Red de seguridad: si por lo que sea el reproductor se queda a medio abrir (sin que lo estés moviendo),
    // termina de abrirse o de cerrarse solo.
    var holding by remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        androidx.compose.runtime.snapshotFlow { Triple(progress.value, progress.isRunning, holding) }.collectLatest { (v, running, held) ->
            if (running || held || v <= 0.001f || v >= 0.999f) return@collectLatest
            kotlinx.coroutines.delay(400)
            progress.animateTo(if (progress.value > 0.5f) 1f else 0f, settle)
        }
    }

    // Gesto de atrás predictivo: el reproductor se va encogiendo mientras deslizas, y si lo sueltas vuelve.
    androidx.activity.compose.PredictiveBackHandler(enabled = progress.targetValue > 0.5f) { events ->
        holding = true
        try {
            events.collect { e -> progress.snapTo(1f - 0.18f * e.progress) }
            holding = false
            scope.launch { progress.animateTo(0f, settle) }
        } catch (c: kotlin.coroutines.cancellation.CancellationException) {
            holding = false
            scope.launch { progress.animateTo(1f, settle) }
            throw c
        }
    }

    XitoTheme(seedOverride = seed) {
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val full = maxHeight
            val fullPx = with(LocalDensity.current) { full.toPx() }
            // El rebote de la animación puede pasarse de 0..1; sin este límite el margen salía negativo y la app se cerraba.
            val p = progress.value.coerceIn(0f, 1f)
            val shape = RoundedCornerShape(lerp(35.dp, 0.dp, ((p - 0.5f) / 0.5f).coerceIn(0f, 1f)))
            val color = lerp(lerp(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.primary, 0.14f), MaterialTheme.colorScheme.surface, (p * 1.6f).coerceIn(0f, 1f))
            val side = lerp(12.dp, 0.dp, (p * 2.5f).coerceIn(0f, 1f))
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(start = side, end = side, bottom = lerp(collapsedBottom, 0.dp, p))
                    .fillMaxWidth()
                    .height(lerp(MiniPlayerHeight, full, p))
                    .shadow(lerp(6.dp, 0.dp, p), shape)
                    // Liquid Glass: la barra es de cristal y se vuelve opaca al abrirse.
                    .then(if (dev.xito.player.ui.components.glassOn() && p < 0.9f) Modifier.liquidGlass(shape, tint = color, opacity = (p * 2.2f).coerceIn(0f, 1f)) else Modifier.clip(shape).background(color))
                    .draggable(
                        orientation = Orientation.Vertical,
                        state = rememberDraggableState { delta -> scope.launch { progress.snapTo((progress.value - delta / fullPx).coerceIn(0f, 1f)) } },
                        onDragStarted = { holding = true },
                        onDragStopped = { velocity ->
                            holding = false
                            val target = when {
                                velocity < -900f -> 1f
                                velocity > 900f -> 0f
                                progress.value > 0.5f -> 1f
                                else -> 0f
                            }
                            scope.launch { progress.animateTo(target, settle, initialVelocity = -velocity / fullPx) }
                        },
                    ),
            ) {
                if (p > 0.02f) {
                    Box(
                        Modifier
                            .wrapContentHeight(Alignment.Top, unbounded = true)
                            .requiredHeight(full)
                            .graphicsLayer { alpha = ((progress.value - 0.25f) / 0.6f).coerceIn(0f, 1f) },
                    ) { FullPlayer(state, current, settings.wavy) { scope.launch { progress.animateTo(0f, settle) } } }
                }
                if (p < 0.6f) {
                    MiniPlayer(
                        state, current, settings.wavy,
                        Modifier
                            .height(MiniPlayerHeight)
                            .graphicsLayer { alpha = (1f - progress.value * 3f).coerceIn(0f, 1f) }
                            .clickable(remember { MutableInteractionSource() }, null, enabled = p < 0.1f) { scope.launch { progress.animateTo(1f, settle) } },
                    )
                }
            }
        }
        }
    }
}

@Composable
private fun MiniPlayer(state: Player.State, current: MediaEntry, wavy: Boolean, modifier: Modifier = Modifier) {
    val position by Player.position.collectAsState()
    // Deslizar de lado sobre la barra cambia de pista.
    val swipe = Modifier.pointerInput(Unit) {
        var total = 0f
        detectHorizontalDragGestures(
            onDragStart = { total = 0f },
            onDragEnd = {
                val limit = 64.dp.toPx()
                if (total < -limit) Player.next() else if (total > limit) Player.previous()
            },
        ) { change, dx -> total += dx; change.consume() }
    }
    Box(modifier.fillMaxWidth().then(swipe)) {
        Row(Modifier.fillMaxSize().padding(start = 10.dp, end = 10.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            // Cargando: la carátula late y un anillo gira a su alrededor.
            LoadingArt(state.loading) { Artwork(current.art, Modifier.size(48.dp), CircleShape, iconSize = 22.dp, container = MaterialTheme.colorScheme.surface) }
            AnimatedContent(
                current, Modifier.weight(1f).padding(horizontal = 12.dp),
                transitionSpec = { (slideInVertically { it / 2 } + fadeIn()) togetherWith (slideOutVertically { -it / 2 } + fadeOut()) },
                contentKey = { it.key }, label = "miniTitle",
            ) { e ->
                Column {
                    Text(e.title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onPrimaryContainer, maxLines = 1, modifier = Modifier.basicMarquee())
                    Text(if (state.loading && state.current?.key == e.key) I18n.L("Cargando…") else e.artist.ifBlank { if (e.isVideo) I18n.L("Vídeo · solo sonido") else I18n.L("Artista desconocido") }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.72f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            val dim = MaterialTheme.colorScheme.surface.copy(alpha = 0.45f)
            ExpressiveIconButton(Icons.Rounded.SkipPrevious, { Player.previous() }, size = 40.dp, iconSize = 22.dp, description = I18n.L("Anterior"), container = dim, contentColor = MaterialTheme.colorScheme.onPrimaryContainer)
            Gap(w = 6.dp)
            ExpressiveButton(
                { Player.toggle() }, Modifier.size(46.dp),
                container = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary,
                cornerPercent = if (state.playing) 32 else 50,
            ) {
                AnimatedContent(state.loading, transitionSpec = { (scaleIn(initialScale = 0.6f) + fadeIn()) togetherWith (scaleOut(targetScale = 0.6f) + fadeOut()) }, label = "miniLoad") { l ->
                    if (l) ExpressiveLoader(Modifier.size(24.dp), MaterialTheme.colorScheme.onPrimary) else PlayPauseIcon(state.playing, Modifier.size(26.dp))
                }
            }
            Gap(w = 6.dp)
            ExpressiveIconButton(Icons.Rounded.SkipNext, { Player.next() }, size = 40.dp, iconSize = 22.dp, description = I18n.L("Siguiente"), container = dim, contentColor = MaterialTheme.colorScheme.onPrimaryContainer)
        }
        WavyProgress(
            if (state.duration > 0) position / state.duration.toFloat() else 0f,
            Modifier.align(Alignment.BottomCenter).padding(start = 40.dp, end = 40.dp, bottom = 3.dp),
            playing = state.playing, wavy = wavy, seed = current.title.hashCode(),
            inactiveColor = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.16f),
        )
    }
}

@Composable
private fun FullPlayer(state: Player.State, current: MediaEntry, wavy: Boolean, onCollapse: () -> Unit) {
    var sheet by remember { mutableStateOf<String?>(null) }
    val actions = LocalActions.current
    val favorites by Library.favorites.collectAsState()
    val settings by Prefs.settings.collectAsState()
    var showLyrics by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    var micGranted by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) }
    val micLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { micGranted = it }
    VoiceAssistantEffect(settings.voice && micGranted)
    val artScale by animateFloatAsState(if (state.playing) 1f else 0.84f, spring(0.6f, Spring.StiffnessLow), label = "art")
    val artCorner by animateFloatAsState(if (state.playing) 40f else 64f, spring(0.6f, Spring.StiffnessLow), label = "artCorner")

    // Fondo "carátula viva" (como Echo Music / Apple Music): la carátula enorme, difuminada y girando despacio.
    val living = settings.playerBg == 1 && !current.isVideo && android.os.Build.VERSION.SDK_INT >= 31
    Box(
        Modifier
            .fillMaxSize()
            .background(if (living) Brush.verticalGradient(listOf(MaterialTheme.colorScheme.surface, MaterialTheme.colorScheme.surface)) else Brush.verticalGradient(listOf(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f), MaterialTheme.colorScheme.surface, MaterialTheme.colorScheme.surface))),
    ) {
        if (living) LivingArt(current.art, state.playing, Modifier.matchParentSize())
        // El aviso del asistente de voz no tapa la cabecera de la letra.
        if (!showLyrics) VoiceIndicator(Modifier.align(Alignment.TopEnd).systemBarsPadding().padding(top = 64.dp, end = 16.dp))
        BoxWithConstraints(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 24.dp, vertical = 8.dp)) {
            val landscape = maxWidth > maxHeight
            val art: @Composable (Modifier) -> Unit = { m ->
                AnimatedContent(
                    (showLyrics || settings.hideArt) && !current.isVideo, m,
                    transitionSpec = { (fadeIn(tween(320)) + scaleIn(tween(320), initialScale = 0.94f)) togetherWith (fadeOut(tween(200)) + scaleOut(tween(200), targetScale = 1.04f)) },
                    label = "artOrLyrics",
                ) { lyrics ->
                    if (lyrics) LyricsView(current, state.duration, Modifier.fillMaxSize())
                    else Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Box(Modifier.weight(1f, fill = false), contentAlignment = Alignment.Center) {
                            AnimatedContent(current, transitionSpec = { fadeIn(tween(350)) togetherWith fadeOut(tween(350)) }, contentKey = { it.key }, label = "art") { e ->
                                // Carátula al ritmo (opcional): un saltito con cada golpe de los graves.
                                val beat = dev.xito.player.features.rememberBeat(settings.coverBeat && micGranted && state.playing)
                                Artwork(
                                    e.art,
                                    Modifier.aspectRatio(1f).graphicsLayer { scaleX = artScale * beat; scaleY = artScale * beat },
                                    RoundedCornerShape(artCorner.dp), iconSize = 96.dp,
                                    container = MaterialTheme.colorScheme.primaryContainer,
                                )
                            }
                        }
                        if (settings.visualizer > 0) {
                            Gap(10.dp)
                            if (micGranted) {
                                AudioVisualizer(
                                    settings.visualizer,
                                    Modifier.fillMaxWidth().height(56.dp).clickable(remember { MutableInteractionSource() }, null) {
                                        Prefs.update { it.copy(visualizer = if (it.visualizer == 1) 2 else 1) }
                                    },
                                )
                            } else {
                                AssistChip(onClick = { micLauncher.launch(Manifest.permission.RECORD_AUDIO) }, label = { Text(I18n.L("Activar analizador de espectro")) }, leadingIcon = { Icon(Icons.Rounded.GraphicEq, null) })
                            }
                        }
                    }
                }
            }
            val header: @Composable () -> Unit = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ExpressiveIconButton(Icons.Rounded.KeyboardArrowDown, onCollapse, description = I18n.L("Minimizar"), iconSize = 28.dp)
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        // Conectado al coche: el rótulo lo dice (con un pequeño coche que entra deslizándose).
                        val car by dev.xito.player.features.CarLink.car.collectAsState()
                        AnimatedContent(car?.name, transitionSpec = { (slideInHorizontally { -it / 2 } + fadeIn()) togetherWith (slideOutHorizontally { it / 2 } + fadeOut()) }, label = "car") { name ->
                            if (name == null) Text(I18n.L("REPRODUCIENDO"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            else Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.DirectionsCar, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
                                Text(" " + I18n.L("EN {0}", name.uppercase()), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        // Toca el álbum para ir a su página (canciones de YouTube Music).
                        // Canciones de YouTube Music sin álbum (p. ej. desde la página de un artista): se busca su álbum.
                        val fetchedAlbum by androidx.compose.runtime.produceState<String?>(null, current.remoteId, current.album) {
                            value = null
                            val id = current.remoteId
                            if (current.album.isBlank() && !current.isVideo && !current.live && dev.xito.player.features.SongShare.canLink(current) && id != null)
                                value = runCatching { dev.xito.player.features.YtMusic.songLinks(id).second?.title }.getOrNull()
                        }
                        val albumName = current.album.ifBlank { fetchedAlbum.orEmpty() }
                        val albumLink = albumName.isNotBlank() && dev.xito.player.features.SongShare.canLink(current) && !current.live
                        Text(albumName.ifBlank { I18n.L("ZeroPlayer") }, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = if (albumLink) Modifier.clip(RoundedCornerShape(8.dp)).clickable { dev.xito.player.features.YtNav.open(current, album = true) } else Modifier)
                    }
                    if (current.isVideo) {
                        ExpressiveIconButton(Icons.Rounded.Videocam, { actions.showVideo() }, description = I18n.L("Ver el vídeo"), selected = true)
                        Gap(w = 8.dp)
                    }
                    if (!current.isVideo) {
                        ExpressiveIconButton(Icons.Rounded.Lyrics, { showLyrics = !showLyrics }, description = I18n.L("Letra"), selected = showLyrics)
                        Gap(w = 8.dp)
                    }
                    ExpressiveIconButton(Icons.AutoMirrored.Rounded.QueueMusic, { sheet = "queue" }, description = I18n.L("Cola"))
                }
            }
            val controls: @Composable () -> Unit = {
                AnimatedContent(
                    current, transitionSpec = { (slideInVertically { it / 3 } + fadeIn()) togetherWith (slideOutVertically { -it / 3 } + fadeOut()) },
                    contentKey = { it.key }, label = "title",
                ) { e ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            // Radio y TV en directo: la canción o el programa de ahora.
                            val live = if (e.live) dev.xito.player.playback.NowInfo.of(e, state.nowPlaying) else null
                            // Título largo: se desliza despacio, con hueco entre vueltas y los bordes difuminados.
                            // Los bordes difuminados solo si el título no cabe (si cabe, se cortaba la última letra).
                            val titleText = live?.title ?: e.title
                            val titleStyle = MaterialTheme.typography.headlineMedium
                            BoxWithConstraints(Modifier.fillMaxWidth()) {
                                val measurer = androidx.compose.ui.text.rememberTextMeasurer()
                                val fits = remember(titleText, titleStyle, constraints.maxWidth) { measurer.measure(titleText, titleStyle, maxLines = 1, softWrap = false).size.width <= constraints.maxWidth }
                                Text(titleText, style = titleStyle, maxLines = 1,
                                    modifier = if (fits) Modifier else Modifier.fadedEdges().basicMarquee(iterations = Int.MAX_VALUE, initialDelayMillis = 2200, repeatDelayMillis = 2200,
                                        spacing = androidx.compose.foundation.MarqueeSpacing.fractionOfContainer(0.33f), velocity = 34.dp))
                            }
                            // Toca el artista (o el canal) para ir a su página.
                            val artistLink = live == null && e.artist.isNotBlank() && (dev.xito.player.features.SongShare.canLink(e) || dev.xito.player.features.FastYouTube.videoId(e.uri.toString()) != null)
                            Text(live?.artist ?: e.artist.ifBlank { if (e.isVideo) I18n.L("Vídeo · solo sonido") else I18n.L("Artista desconocido") }, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = if (artistLink) Modifier.clip(RoundedCornerShape(8.dp)).clickable { dev.xito.player.features.YtNav.open(e, album = false) } else Modifier)
                        }
                        if (dev.xito.player.features.Favorites.supported(e)) {
                            val musicLists by dev.xito.player.features.MusicLists.lists.collectAsState()
                            val fav = dev.xito.player.features.Favorites.isFavorite(e, favorites, musicLists)
                            Gap(w = 12.dp)
                            ExpressiveIconButton(
                                if (fav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, { dev.xito.player.features.Favorites.toggle(e) },
                                description = if (fav) I18n.L("Quitar de favoritas") else I18n.L("Añadir a favoritas"), selected = fav,
                                selectedContainer = MaterialTheme.colorScheme.tertiary, selectedContent = MaterialTheme.colorScheme.onTertiary,
                            )
                        }
                    }
                }
                Gap(10.dp)
                SeekSection(state, wavy)
                Gap(10.dp)
                TransportControls(state.playing || (state.resolving && !state.holdPaused), { Player.previous() }, { Player.toggle() }, { Player.next() }, Modifier.fillMaxWidth(), loading = state.loading)
                Gap(16.dp)
                Row(
                    Modifier.fillMaxWidth().glassSurface(RoundedCornerShape(32.dp), if (living) MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.7f) else MaterialTheme.colorScheme.surfaceContainer).padding(8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    val quiet = if (settings.liquidGlass) Color.White.copy(alpha = 0.10f) else MaterialTheme.colorScheme.surfaceContainerHighest
                    ExpressiveIconButton(Icons.Rounded.Shuffle, { Player.toggleShuffle() }, selected = state.shuffle, container = quiet, description = I18n.L("Aleatorio"))
                    ExpressiveIconButton(if (state.repeat == 2) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat, { Player.cycleRepeat() }, selected = state.repeat != 0, container = quiet, description = I18n.L("Repetir"))
                    ExpressiveIconButton(Icons.Rounded.Speed, { sheet = "speed" }, selected = state.speed != 1f, container = quiet, description = I18n.L("Velocidad"))
                    ExpressiveIconButton(Icons.Rounded.Bedtime, { sheet = "sleep" }, selected = state.sleepUntil > 0 || state.sleepEndOfTrack, container = quiet, description = I18n.L("Temporizador"))
                    ExpressiveIconButton(Icons.Rounded.MoreHoriz, { sheet = "more" }, selected = state.abStart >= 0 || state.boost > 100, container = quiet, description = I18n.L("Más opciones"))
                }
            }
            if (landscape) {
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(28.dp), verticalAlignment = Alignment.CenterVertically) {
                    art(Modifier.fillMaxHeight().weight(0.8f))
                    Column(Modifier.weight(1.2f), verticalArrangement = Arrangement.Center) { header(); Gap(10.dp); controls() }
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    header()
                    art(Modifier.weight(1f).fillMaxWidth().padding(vertical = 12.dp))
                    controls()
                    Gap(8.dp)
                }
            }
        }
    }

    when (sheet) {
        "queue" -> QueueSheet { sheet = null }
        "speed" -> SpeedSheet { sheet = null }
        "sleep" -> SleepSheet { sheet = null }
        "eq" -> EqualizerSheet { sheet = null }
        "more" -> MoreSheet(video = false, { sheet = null }, { sheet = it })
        "jump" -> JumpSheet { sheet = null }
        "chapters" -> ChaptersSheet { sheet = null }
        "info" -> InfoSheet(I18n.L("Información"), remember { Player.mediaInfo() }, { sheet = null })
        "cast" -> dev.xito.player.features.CastSheet { sheet = null }
    }
}

/** Barra ondulada con los tiempos debajo. */
@Composable
private fun SeekSection(state: Player.State, wavy: Boolean) {
    val position by Player.position.collectAsState()
    var scrub by remember { mutableStateOf<Float?>(null) }
    val duration = state.duration
    WavySlider(
        value = if (duration > 0) position / duration.toFloat() else 0f,
        onSeek = { Player.seekTo((it * duration).toLong()) },
        playing = state.playing, wavy = wavy, enabled = duration > 0 && state.seekable,
        onScrub = { scrub = it }, seed = (state.current?.title ?: "").hashCode(),
    )
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        val shown = scrub?.let { (it * duration).toLong() } ?: position
        Text(formatTime(shown), style = MonoDigits, color = if (scrub != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
        Text(formatTime(duration), style = MonoDigits, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Difumina los bordes izquierdo y derecho (para textos que se deslizan). */
private fun Modifier.fadedEdges(width: androidx.compose.ui.unit.Dp = 18.dp): Modifier = this
    .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        val w = width.toPx()
        drawRect(Brush.horizontalGradient(listOf(Color.Transparent, Color.Black), startX = 0f, endX = w), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
        drawRect(Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), startX = size.width - w, endX = size.width), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
    }

/** Carátula que late con un anillo girando alrededor mientras se carga la canción. */
@Composable
private fun LoadingArt(loading: Boolean, content: @Composable () -> Unit) {
    val t = rememberInfiniteTransition(label = "artLoad")
    val spin by t.animateFloat(0f, 360f, infiniteRepeatable(tween(1100, easing = androidx.compose.animation.core.LinearEasing)), label = "spin")
    val pulse by t.animateFloat(0.88f, 1f, infiniteRepeatable(tween(650), androidx.compose.animation.core.RepeatMode.Reverse), label = "pulse")
    val k by androidx.compose.animation.core.animateFloatAsState(if (loading) 1f else 0f, label = "k")
    val ring = MaterialTheme.colorScheme.primary
    Box(contentAlignment = Alignment.Center, modifier = Modifier.drawWithContent {
        drawContent()
        if (k > 0.01f) drawArc(ring.copy(alpha = k), spin, 100f, false,
            topLeft = androidx.compose.ui.geometry.Offset(-3.dp.toPx(), -3.dp.toPx()),
            size = androidx.compose.ui.geometry.Size(size.width + 6.dp.toPx(), size.height + 6.dp.toPx()),
            style = androidx.compose.ui.graphics.drawscope.Stroke(2.5.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round))
    }.graphicsLayer { val sc = 1f - (1f - pulse) * k; scaleX = sc; scaleY = sc }) { content() }
}

/**
 * Fondo vivo: dos copias de la carátula muy ampliadas, difuminadas y girando en sentidos contrarios (solo
 * mientras suena), con un velo encima para que se lea bien el texto.
 */
@Composable
private fun LivingArt(model: Any?, playing: Boolean, modifier: Modifier = Modifier) {
    var angle by remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    LaunchedEffect(playing) {
        if (!playing) return@LaunchedEffect
        var last = 0L
        while (true) androidx.compose.runtime.withFrameNanos { t -> if (last != 0L) angle += (t - last) / 1e9f * 5f; last = t }
    }
    val surface = MaterialTheme.colorScheme.surface
    Box(modifier.clipToBounds()) {
        AnimatedContent(model, transitionSpec = { fadeIn(tween(900)) togetherWith fadeOut(tween(900)) }, label = "livingArt") { m ->
            Box(Modifier.fillMaxSize().blur(70.dp, BlurredEdgeTreatment.Rectangle)) {
                coil3.compose.AsyncImage(
                    m, null, Modifier.fillMaxSize().graphicsLayer { scaleX = 1.9f; scaleY = 1.9f; rotationZ = angle; translationX = size.width * 0.12f },
                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                )
                coil3.compose.AsyncImage(
                    m, null, Modifier.fillMaxSize().graphicsLayer { scaleX = 1.5f; scaleY = 1.5f; rotationZ = -angle * 1.4f + 90f; translationY = size.height * 0.18f; alpha = 0.75f },
                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                )
            }
        }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(surface.copy(alpha = 0.30f), surface.copy(alpha = 0.55f), surface.copy(alpha = 0.82f)))))
    }
}
