package dev.xito.player.features

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import dev.xito.player.data.I18n
import dev.xito.player.playback.Player
import dev.xito.player.ui.components.ExpressiveButton
import dev.xito.player.ui.components.ExpressiveIconButton
import dev.xito.player.ui.components.PlayPauseIcon
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.videolan.libvlc.util.VLCVideoLayout
import kotlin.math.roundToInt

/** Vídeo en ventana flotante dentro de la app: se arrastra y se pega a la esquina más cercana. */
@Composable
fun MiniVideoWindow(bottomInset: Dp, onExpand: () -> Unit) {
    val mini by Player.mini.collectAsState()
    val state by Player.state.collectAsState()
    val show = mini && state.current?.isVideo == true && !state.asAudio
    LaunchedEffect(state.ended) { if (state.ended && mini) Player.stop() }
    AnimatedVisibility(show, Modifier.fillMaxSize(), enter = scaleIn(spring(0.6f, 350f), initialScale = 0.6f) + fadeIn(), exit = scaleOut(targetScale = 0.6f) + fadeOut()) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val density = LocalDensity.current
            val ratio = if (state.videoWidth > 0 && state.videoHeight > 0) state.videoWidth / state.videoHeight.toFloat() else 16f / 9f
            val w = if (ratio >= 1f) 232.dp else 140.dp
            val h = w / ratio.coerceIn(0.5f, 2.4f)
            val margin = with(density) { 14.dp.toPx() }
            val maxX = with(density) { (maxWidth - w).toPx() } - margin
            val maxY = with(density) { (maxHeight - h - bottomInset).toPx() } - margin
            val pos = remember { Animatable(Offset(maxX, maxY), Offset.VectorConverter) }
            val scope = rememberCoroutineScope()
            var controls by remember { mutableStateOf(true) }
            LaunchedEffect(controls) { if (controls) { delay(3000); controls = false } }
            Box(
                Modifier
                    .offset { IntOffset(pos.value.x.roundToInt(), pos.value.y.roundToInt()) }
                    .size(w, h)
                    .shadow(12.dp, RoundedCornerShape(22.dp))
                    .clip(RoundedCornerShape(22.dp))
                    .background(Color.Black)
                    .pointerInput(maxX, maxY) {
                        detectDragGestures(
                            onDragEnd = {
                                val target = Offset(if (pos.value.x < maxX / 2) margin else maxX, if (pos.value.y < maxY / 2) margin + 40f else maxY)
                                scope.launch { pos.animateTo(target, spring(0.7f, 300f)) }
                            },
                        ) { change, drag -> change.consume(); scope.launch { pos.snapTo(pos.value + drag) } }
                    }
                    .pointerInput(Unit) { detectTapGestures(onTap = { controls = !controls }, onDoubleTap = { onExpand() }) },
            ) {
                val layout = remember { mutableStateOf<VLCVideoLayout?>(null) }
                AndroidView(factory = { ctx -> VLCVideoLayout(ctx).also { layout.value = it; Player.attach(it) } }, modifier = Modifier.fillMaxSize())
                DisposableEffect(Unit) { onDispose { layout.value?.let { Player.detach(it) } } }
                AnimatedVisibility(controls, Modifier.fillMaxSize(), enter = fadeIn(), exit = fadeOut()) {
                    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f))) {
                        ExpressiveIconButton(Icons.Rounded.Close, { Player.stop() }, Modifier.align(Alignment.TopEnd).padding(6.dp), size = 34.dp, iconSize = 18.dp, description = I18n.L("Cerrar"), container = Color.Black.copy(alpha = 0.5f), contentColor = Color.White)
                        ExpressiveIconButton(Icons.Rounded.OpenInFull, onExpand, Modifier.align(Alignment.TopStart).padding(6.dp), size = 34.dp, iconSize = 18.dp, description = I18n.L("Pantalla completa"), container = Color.Black.copy(alpha = 0.5f), contentColor = Color.White)
                        ExpressiveButton({ Player.toggle(); controls = true }, Modifier.align(Alignment.Center).size(48.dp), container = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary) {
                            PlayPauseIcon(state.playing, Modifier.size(26.dp))
                        }
                    }
                }
            }
        }
    }
}
