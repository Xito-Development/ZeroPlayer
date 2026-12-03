package dev.xito.player.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.xito.player.VideoPlayerActivity
import dev.xito.player.data.I18n
import dev.xito.player.playback.Player
import dev.xito.player.ui.screens.MiniPlayerHeight
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** ¿Hay que enseñar la barra del vídeo? (un vídeo en pausa fuera de su pantalla, con música guardada). */
@Composable
fun videoBarVisible(): Boolean {
    val state by Player.state.collectAsState()
    val parked by Player.parked.collectAsState()
    val videoOpen by VideoPlayerActivity.visible.collectAsState()
    val mini by Player.mini.collectAsState()
    val cur = state.current
    return cur != null && cur.isVideo && !state.asAudio && !videoOpen && !mini && parked != null
}

/**
 * Barra de abajo para un vídeo (igual que la de música): miniatura, título y botones.
 * Tocarla abre el vídeo a pantalla completa; la X lo cierra y vuelve la música.
 */
@Composable
fun BoxScope.VideoSessionBar(bottom: Dp, start: Dp, onOpen: () -> Unit) {
    val state by Player.state.collectAsState()
    val position by Player.position.collectAsState()
    val visible = videoBarVisible()
    AnimatedVisibility(
        visible, Modifier.align(Alignment.BottomCenter).padding(start = start + 12.dp, end = 12.dp, bottom = bottom),
        enter = slideInVertically(spring(0.8f, 380f)) { it } + fadeIn(),
        exit = slideOutVertically(spring(0.9f, 420f)) { it } + fadeOut(),
    ) {
        val cur = state.current ?: return@AnimatedVisibility
        Box(
            Modifier.fillMaxWidth().height(MiniPlayerHeight).shadow(6.dp, RoundedCornerShape(35.dp))
                .then(if (glassOn()) Modifier.liquidGlass(RoundedCornerShape(35.dp), MaterialTheme.colorScheme.secondaryContainer) else Modifier.clip(RoundedCornerShape(35.dp)).background(MaterialTheme.colorScheme.secondaryContainer))
                .clickable(remember { MutableInteractionSource() }, null, onClick = onOpen),
        ) {
            Row(Modifier.fillMaxSize().padding(start = 8.dp, end = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(88.dp).height(52.dp).clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surface)) {
                    Artwork(cur.art, Modifier.fillMaxSize(), RoundedCornerShape(16.dp), iconSize = 24.dp, container = MaterialTheme.colorScheme.surface)
                    Icon(Icons.Rounded.PlayArrow, null, Modifier.align(Alignment.Center).size(26.dp).clip(CircleShape).background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.45f)).padding(3.dp), tint = MaterialTheme.colorScheme.surface)
                }
                AnimatedContent(cur, Modifier.weight(1f).padding(horizontal = 12.dp), transitionSpec = { (slideInVertically { it / 2 } + fadeIn()) togetherWith (slideOutVertically { -it / 2 } + fadeOut()) }, contentKey = { it.key }, label = "vbTitle") { e ->
                    Column {
                        Text(e.title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSecondaryContainer, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(if (e.live) I18n.L("En directo · toca para verlo") else I18n.L("Vídeo en pausa · toca para seguir"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.72f), maxLines = 1)
                    }
                }
                ExpressiveIconButton(Icons.Rounded.OpenInFull, onOpen, size = 40.dp, iconSize = 20.dp, description = I18n.L("Ver el vídeo"), container = MaterialTheme.colorScheme.surface.copy(alpha = 0.45f), contentColor = MaterialTheme.colorScheme.onSecondaryContainer)
                androidx.compose.foundation.layout.Spacer(Modifier.width(6.dp))
                ExpressiveIconButton(Icons.Rounded.Close, { Player.closeCurrent() }, size = 40.dp, iconSize = 20.dp, description = I18n.L("Cerrar el vídeo"), container = MaterialTheme.colorScheme.surface.copy(alpha = 0.45f), contentColor = MaterialTheme.colorScheme.onSecondaryContainer)
            }
            if (state.duration > 0) Box(Modifier.align(Alignment.BottomStart).padding(start = 30.dp, end = 30.dp, bottom = 4.dp).fillMaxWidth((position / state.duration.toFloat()).coerceIn(0f, 1f)).height(3.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary))
        }
    }
}

/**
 * Pestaña en el borde derecho con lo que quedó guardado (la música mientras ves vídeo, o el vídeo mientras escuchas música).
 * Tocarla o arrastrarla hacia dentro cambia entre los dos.
 */
@Composable
fun BoxScope.ParkedSessionTab(bottom: Dp, show: Boolean) {
    val parked by Player.parked.collectAsState()
    val scope = rememberCoroutineScope()
    val drag = remember { Animatable(0f) }
    val p = parked
    AnimatedVisibility(
        show && p != null, Modifier.align(Alignment.BottomEnd).padding(bottom = bottom),
        enter = slideInHorizontally(spring(0.75f, 300f)) { it } + fadeIn(),
        exit = slideOutHorizontally(spring(0.9f, 420f)) { it } + fadeOut(),
    ) {
        val cur = p?.current ?: return@AnimatedVisibility
        // Cada lado de la animación dibuja SU sesión (antes la que se iba ya mostraba la nueva).
        AnimatedContent(p, contentKey = { it?.current?.key }, transitionSpec = { (scaleIn(initialScale = 0.7f) + fadeIn()) togetherWith fadeOut() }, label = "tab") { shown ->
            @Suppress("NAME_SHADOWING") val p = shown ?: return@AnimatedContent
            @Suppress("NAME_SHADOWING") val cur = p.current ?: return@AnimatedContent
            Row(
                Modifier.offset { IntOffset(drag.value.roundToInt(), 0) }
                    .graphicsLayer { val k = (-drag.value / 300f).coerceIn(0f, 0.12f); scaleX = 1f + k; scaleY = 1f + k }
                    .shadow(8.dp, RoundedCornerShape(topStart = 28.dp, bottomStart = 28.dp))
                    .clip(RoundedCornerShape(topStart = 28.dp, bottomStart = 28.dp))
                    .background(if (p.video) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.primaryContainer)
                    .pointerInput(cur.key) {
                        detectHorizontalDragGestures(
                            onDragEnd = {
                                val swap = drag.value < -60.dp.toPx()
                                scope.launch { drag.animateTo(0f, spring(0.6f, 400f)) }
                                if (swap) Player.swapSession()
                            },
                        ) { change, dx -> change.consume(); scope.launch { drag.snapTo((drag.value + dx).coerceIn(-140.dp.toPx(), 0f)) } }
                    }
                    .clickable { Player.swapSession() }
                    .padding(start = 8.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box {
                    Artwork(cur.art, Modifier.size(44.dp), if (p.video) RoundedCornerShape(12.dp) else CircleShape, iconSize = 20.dp, container = MaterialTheme.colorScheme.surface)
                    Icon(if (p.video) Icons.Rounded.Movie else Icons.Rounded.MusicNote, null,
                        Modifier.align(Alignment.BottomEnd).offset(4.dp, 4.dp).size(20.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary).padding(3.dp),
                        tint = MaterialTheme.colorScheme.onPrimary)
                }
                Column(Modifier.width(78.dp)) {
                    Text(if (p.video) I18n.L("Vídeo") else I18n.L("Música"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface)
                    Text(cur.title, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
