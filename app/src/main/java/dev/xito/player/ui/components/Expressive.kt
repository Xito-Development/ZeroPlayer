package dev.xito.player.ui.components

import dev.xito.player.data.I18n

import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.composed
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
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
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private val Bouncy = spring<Float>(dampingRatio = 0.5f, stiffness = 500f)

/**
 * Botón "expresivo": al pulsarlo se encoge un poco y cambia de forma
 * (de píldora a cuadrado redondeado) con un rebote.
 */
@Composable
fun ExpressiveButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    container: Color = MaterialTheme.colorScheme.secondaryContainer,
    contentColor: Color = MaterialTheme.colorScheme.onSecondaryContainer,
    cornerPercent: Int = 50,
    pressedCornerPercent: Int = 24,
    enabled: Boolean = true,
    interactionSource: MutableInteractionSource = remember { MutableInteractionSource() },
    content: @Composable BoxScope.() -> Unit,
) {
    val view = LocalView.current
    val pressed by interactionSource.collectIsPressedAsState()
    val corner by animateFloatAsState(if (pressed) pressedCornerPercent.toFloat() else cornerPercent.toFloat(), Bouncy, label = "corner")
    val scale by animateFloatAsState(if (pressed) 0.92f else 1f, Bouncy, label = "scale")
    val bg by animateColorAsState(container, tween(300), label = "bg")
    val fg by animateColorAsState(contentColor, tween(300), label = "fg")
    Box(
        modifier
            .graphicsLayer { scaleX = scale; scaleY = scale; alpha = if (enabled) 1f else 0.4f }
            .clip(RoundedCornerShape(percent = corner.roundToInt().coerceIn(0, 50)))
            .background(bg)
            .clickable(interactionSource, ripple(), enabled) {
                view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                onClick()
            },
        contentAlignment = Alignment.Center,
    ) {
        CompositionLocalProvider(LocalContentColor provides fg) { content() }
    }
}

/** Hace que cualquier tarjeta se encoja con un rebote al pulsarla. */
@OptIn(ExperimentalFoundationApi::class)
fun Modifier.bouncyClick(onLongClick: (() -> Unit)? = null, onClick: () -> Unit): Modifier = composed {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.96f else 1f, spring(0.5f, 600f), label = "press")
    this
        .graphicsLayer { scaleX = scale; scaleY = scale }
        .combinedClickable(interaction, ripple(), onLongClick = onLongClick, onClick = onClick)
}

/** Botón redondo con icono; si está [selected] se vuelve cuadrado redondeado y toma el color principal. */
@Composable
fun ExpressiveIconButton(
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    description: String? = null,
    selected: Boolean = false,
    size: Dp = 48.dp,
    iconSize: Dp = 24.dp,
    container: Color = MaterialTheme.colorScheme.secondaryContainer,
    contentColor: Color = MaterialTheme.colorScheme.onSecondaryContainer,
    selectedContainer: Color = MaterialTheme.colorScheme.primary,
    selectedContent: Color = MaterialTheme.colorScheme.onPrimary,
    enabled: Boolean = true,
) {
    ExpressiveButton(
        onClick, modifier.size(size),
        container = if (selected) selectedContainer else container,
        contentColor = if (selected) selectedContent else contentColor,
        cornerPercent = if (selected) 30 else 50,
        pressedCornerPercent = if (selected) 50 else 26,
        enabled = enabled,
    ) { Icon(icon, description, Modifier.size(iconSize)) }
}

/** Botón ancho con icono y texto. */
@Composable
fun ExpressiveTextButton(
    text: String,
    icon: ImageVector?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = true,
    height: Dp = 56.dp,
) {
    ExpressiveButton(
        onClick, modifier.height(height),
        container = if (primary) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondaryContainer,
        contentColor = if (primary) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSecondaryContainer,
        pressedCornerPercent = 28,
    ) {
        Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (icon != null) Icon(icon, null, Modifier.size(22.dp))
            Text(text, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/**
 * Fila anterior · reproducir/pausar · siguiente. El botón que se pulsa crece y
 * empuja a los de al lado; el central cambia de forma según esté sonando o no.
 */
@Composable
fun TransportControls(
    playing: Boolean,
    onPrevious: () -> Unit,
    onToggle: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 80.dp,
    playContainer: Color = MaterialTheme.colorScheme.primary,
    playContent: Color = MaterialTheme.colorScheme.onPrimary,
    sideContainer: Color = MaterialTheme.colorScheme.secondaryContainer,
    sideContent: Color = MaterialTheme.colorScheme.onSecondaryContainer,
    previousIcon: ImageVector = Icons.Rounded.SkipPrevious,
    nextIcon: ImageVector = Icons.Rounded.SkipNext,
    previousLabel: String = I18n.L("Anterior"),
    nextLabel: String = I18n.L("Siguiente"),
    loading: Boolean = false,
) {
    val i0 = remember { MutableInteractionSource() }
    val i1 = remember { MutableInteractionSource() }
    val i2 = remember { MutableInteractionSource() }
    val p0 by i0.collectIsPressedAsState()
    val p1 by i1.collectIsPressedAsState()
    val p2 by i2.collectIsPressedAsState()
    val soft = spring<Float>(dampingRatio = 0.6f, stiffness = Spring.StiffnessMediumLow)
    val w0 by animateFloatAsState(if (p0) 1.3f else if (p1) 0.85f else 1f, soft, label = "w0")
    val w1 by animateFloatAsState(if (p1) 2.0f else if (p0 || p2) 1.45f else 1.7f, soft, label = "w1")
    val w2 by animateFloatAsState(if (p2) 1.3f else if (p1) 0.85f else 1f, soft, label = "w2")
    Row(modifier.height(height), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ExpressiveButton(onPrevious, Modifier.weight(w0).fillMaxHeight(), sideContainer, sideContent, pressedCornerPercent = 30, interactionSource = i0) {
            Icon(previousIcon, previousLabel, Modifier.size(32.dp))
        }
        ExpressiveButton(
            onToggle, Modifier.weight(w1).fillMaxHeight(), playContainer, playContent,
            cornerPercent = if (playing) 34 else 50, pressedCornerPercent = 26, interactionSource = i1,
        ) {
            // Cargando: la forma que gira sustituye al icono (al tocarla se elige si empezará sola o en pausa).
            AnimatedContent(loading, transitionSpec = { (scaleIn(initialScale = 0.6f) + fadeIn()) togetherWith (scaleOut(targetScale = 0.6f) + fadeOut()) }, label = "playLoad") { l ->
                if (l) ExpressiveLoader(Modifier.size(38.dp), playContent) else PlayPauseIcon(playing, Modifier.size(40.dp))
            }
        }
        ExpressiveButton(onNext, Modifier.weight(w2).fillMaxHeight(), sideContainer, sideContent, pressedCornerPercent = 30, interactionSource = i2) {
            Icon(nextIcon, nextLabel, Modifier.size(32.dp))
        }
    }
}

@Composable
fun PlayPauseIcon(playing: Boolean, modifier: Modifier = Modifier) {
    AnimatedContent(
        playing,
        transitionSpec = {
            (scaleIn(spring(0.5f, 500f), initialScale = 0.4f) + fadeIn(tween(120))) togetherWith (scaleOut(tween(120), targetScale = 0.4f) + fadeOut(tween(120)))
        },
        label = "playPause",
    ) { p -> Icon(if (p) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (p) I18n.L("Pausar") else I18n.L("Reproducir"), modifier) }
}

/**
 * Grupo de botones conectados (selector de pestañas): el elegido se redondea del todo.
 * Con [scrollable] cada botón mide lo que su texto y la fila se desliza de lado.
 */
@Composable
fun ConnectedButtons(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier, scrollable: Boolean = false) {
    val rowModifier = if (scrollable) modifier.height(44.dp).horizontalScroll(rememberScrollState()) else modifier.height(44.dp)
    Row(rowModifier, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        options.forEachIndexed { i, label ->
            val isSel = i == selected
            val interaction = remember { MutableInteractionSource() }
            val pressed by interaction.collectIsPressedAsState()
            val inner by animateDpAsState(if (isSel) 22.dp else if (pressed) 14.dp else 7.dp, spring(0.55f, 450f), label = "inner")
            val start = if (i == 0) 22.dp else inner
            val end = if (i == options.lastIndex) 22.dp else inner
            val bg by animateColorAsState(if (isSel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh, tween(250), label = "bg")
            val fg by animateColorAsState(if (isSel) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant, tween(250), label = "fg")
            val weight by animateFloatAsState(if (isSel) 1.25f else 1f, spring(0.6f, 400f), label = "w")
            val pad by animateDpAsState(if (isSel) 24.dp else 18.dp, spring(0.6f, 400f), label = "pad")
            Box(
                (if (scrollable) Modifier else Modifier.weight(weight))
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(topStart = start, bottomStart = start, topEnd = end, bottomEnd = end))
                    .background(bg)
                    .clickable(interaction, ripple()) { onSelect(i) },
                contentAlignment = Alignment.Center,
            ) {
                Text(label, color = fg, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = if (scrollable) pad else 6.dp))
            }
        }
    }
}

/** Pestañas en píldoras con texto en mayúsculas; la fila se desliza de lado si no cabe. */
@Composable
fun PillTabs(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEachIndexed { i, label ->
            val isSel = i == selected
            val interaction = remember { MutableInteractionSource() }
            val pressed by interaction.collectIsPressedAsState()
            val bg by animateColorAsState(if (isSel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh, tween(260), label = "tabBg")
            val fg by animateColorAsState(if (isSel) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface, tween(260), label = "tabFg")
            val pad by animateDpAsState(if (isSel) 22.dp else 16.dp, spring(0.7f, 400f), label = "tabPad")
            val scale by animateFloatAsState(if (pressed) 0.93f else 1f, spring(0.5f, 500f), label = "tabScale")
            Box(
                Modifier.height(46.dp).graphicsLayer { scaleX = scale; scaleY = scale }.clip(RoundedCornerShape(23.dp)).background(bg)
                    .clickable(interaction, ripple()) { onSelect(i) }.padding(horizontal = pad.coerceAtLeast(0.dp)),
                contentAlignment = Alignment.Center,
            ) { Text(label.uppercase(), color = fg, style = MaterialTheme.typography.labelLarge, maxLines = 1) }
        }
    }
}

/** Indicador de carga expresivo (formas que se transforman dentro de un círculo, como en Pixel Music). */
@Composable
fun LoadingBlob(modifier: Modifier = Modifier, size: Dp = 56.dp, color: Color = MaterialTheme.colorScheme.primary) {
    ExpressiveLoader(modifier, size = size, contained = size >= 32.dp, color = if (size >= 32.dp) MaterialTheme.colorScheme.onPrimaryContainer else color)
}

/** Filas de relleno que laten mientras se lee la biblioteca. */
@Composable
fun SkeletonRows(count: Int = 6, modifier: Modifier = Modifier) {
    val alpha by rememberInfiniteTransition(label = "sk").animateFloat(0.35f, 0.9f, infiniteRepeatable(tween(800), RepeatMode.Reverse), label = "a")
    Column(modifier.graphicsLayer { this.alpha = alpha }, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        repeat(count) {
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(MaterialTheme.colorScheme.surfaceContainerLow).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(52.dp).clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest))
                Column(Modifier.padding(start = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.width((120 + it * 17 % 90).dp).height(12.dp).clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest))
                    Box(Modifier.width(80.dp).height(10.dp).clip(RoundedCornerShape(5.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh))
                }
            }
        }
    }
}

/** Fila de menú con icono, título y un texto secundario opcional. */
@Composable
fun MenuRow(icon: ImageVector, title: String, value: String? = null, highlighted: Boolean = false, danger: Boolean = false, onClick: () -> Unit) {
    val bg by animateColorAsState(if (highlighted) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh, tween(250), label = "menuBg")
    val corner by animateDpAsState(if (highlighted) 26.dp else 14.dp, label = "menuCorner")
    val fg = when {
        danger -> MaterialTheme.colorScheme.error
        highlighted -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.onSurface
    }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(corner)).background(bg).clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(22.dp), tint = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (value != null) Text(value, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Forma de "galleta" de Material 3 Expressive. */
fun scallopShape(points: Int = 9, depth: Float = 0.085f, rotation: Float = 0f): Shape = GenericShape { size, _ ->
    val cx = size.width / 2
    val cy = size.height / 2
    val base = minOf(cx, cy) / (1f + depth)
    val steps = 180
    for (i in 0..steps) {
        val t = i / steps.toFloat() * 2 * PI.toFloat()
        val r = base * (1f + depth * cos(points * t))
        val x = cx + r * cos(t + rotation)
        val y = cy + r * sin(t + rotation)
        if (i == 0) moveTo(x, y) else lineTo(x, y)
    }
    close()
}

/** Carátula o miniatura con un icono de respaldo mientras carga o si no existe. */
@Composable
fun Artwork(
    model: Any?,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(16.dp),
    video: Boolean = false,
    iconSize: Dp = 28.dp,
    container: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
) {
    Box(modifier.clip(shape).background(container), contentAlignment = Alignment.Center) {
        Icon(if (video) Icons.Rounded.Movie else Icons.Rounded.MusicNote, null, Modifier.size(iconSize), tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f))
        if (model != null) {
            // Miniaturas de YouTube en 4:3 con franjas negras (hqdefault, sddefault): se recortan las franjas.
            val bars = model.toString().let { it.contains("i.ytimg.com") && (it.contains("hqdefault") || it.contains("sddefault") || it.contains("/0.jpg")) }
            AsyncImage(
                model = ImageRequest.Builder(LocalContext.current).data(model).crossfade(true).build(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().then(if (bars) Modifier.graphicsLayer { scaleX = 1.34f; scaleY = 1.34f } else Modifier),
            )
        }
    }
}

/** Mensaje de pantalla vacía con una galleta que gira despacio. */
@Composable
fun EmptyState(icon: ImageVector, title: String, text: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    val spin by rememberInfiniteTransition(label = "spin").animateFloat(
        0f, 360f, infiniteRepeatable(tween(24000, easing = LinearEasing), RepeatMode.Restart), label = "rot",
    )
    Column(modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(contentAlignment = Alignment.Center) {
            val cookie = remember { scallopShape() }
            Box(Modifier.size(132.dp).graphicsLayer { rotationZ = spin }.clip(cookie).background(MaterialTheme.colorScheme.primaryContainer))
            Icon(icon, null, Modifier.size(52.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
        }
        Spacer(Modifier.height(24.dp))
        Text(title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        if (action != null) {
            Spacer(Modifier.height(24.dp))
            action()
        }
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier.padding(horizontal = 20.dp, vertical = 8.dp), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
}

@Composable
fun Gap(h: Dp = 0.dp, w: Dp = 0.dp) = Spacer(Modifier.height(h).width(w))

/** Momento en que apareció una lista: solo las filas que se pintan al principio entran escalonadas. */
@Composable
fun rememberStaggerClock(key: Any?): Long = remember(key) { System.currentTimeMillis() }

/** Las filas entran subiendo y apareciendo una detrás de otra (solo al abrir la lista, no al desplazarse). */
fun Modifier.stagger(index: Int, clock: Long): Modifier = composed {
    val fresh = remember { System.currentTimeMillis() - clock < 700 && index < 14 }
    val v = remember { androidx.compose.animation.core.Animatable(if (fresh) 0f else 1f) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        if (fresh) { kotlinx.coroutines.delay(index * 35L); v.animateTo(1f, spring(0.8f, 220f)) }
    }
    graphicsLayer { alpha = v.value.coerceIn(0f, 1f); translationY = (1f - v.value) * 60f }
}

/**
 * Indicador de carga "expresivo": una forma de pétalos que gira y se va redondeando y
 * ondulando (como el de Material 3 Expressive). Se usa en el botón de play mientras carga.
 */
@Composable
fun ExpressiveLoader(modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.primary) {
    val t = rememberInfiniteTransition(label = "loader")
    val spin by t.animateFloat(0f, 360f, infiniteRepeatable(tween(1400, easing = LinearEasing)), label = "spin")
    val morph by t.animateFloat(0f, 1f, infiniteRepeatable(tween(700, easing = androidx.compose.animation.core.FastOutSlowInEasing), RepeatMode.Reverse), label = "morph")
    val breathe by t.animateFloat(0.86f, 1f, infiniteRepeatable(tween(700, easing = androidx.compose.animation.core.FastOutSlowInEasing), RepeatMode.Reverse), label = "breathe")
    androidx.compose.foundation.Canvas(modifier) {
        val r = size.minDimension / 2 * breathe
        val lobes = 7
        val amp = 0.05f + 0.13f * morph
        val path = androidx.compose.ui.graphics.Path()
        val steps = 140
        for (i in 0..steps) {
            val a = (i / steps.toFloat()) * 2f * Math.PI.toFloat()
            val rr = r * (1f - amp + amp * kotlin.math.cos(lobes * a))
            val ang = a + Math.toRadians(spin.toDouble()).toFloat()
            val x = center.x + rr * kotlin.math.cos(ang); val y = center.y + rr * kotlin.math.sin(ang)
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        drawPath(path, color)
    }
}
