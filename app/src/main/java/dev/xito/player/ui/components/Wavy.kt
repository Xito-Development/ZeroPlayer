package dev.xito.player.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin

private const val TWO_PI = (2 * PI).toFloat()

/** Fase de la onda: avanza sola mientras [running] sea verdadero. */
@Composable
private fun rememberWavePhase(running: Boolean): () -> Float {
    var phase by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(running) {
        if (!running) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            phase = (phase + (now - last) / 1_000_000_000f * TWO_PI * 0.8f) % TWO_PI
            last = now
        }
    }
    return { phase }
}

/** Dibuja una línea ondulada entre [startX] y [endX] que nace y muere en el eje central. */
private fun DrawScope.drawWave(
    startX: Float, endX: Float, centerY: Float, color: Color, stroke: Float,
    amplitude: Float, wavelength: Float, phase: Float,
) {
    if (endX <= startX) return
    if (amplitude < 0.05f) {
        drawLine(color, Offset(startX, centerY), Offset(endX, centerY), stroke, StrokeCap.Round)
        return
    }
    val path = Path()
    val fadeIn = wavelength * 0.45f
    val fadeOut = wavelength * 0.3f
    var x = startX
    path.moveTo(x, centerY)
    val step = 2f
    while (x < endX) {
        x = min(x + step, endX)
        val fade = min(1f, (x - startX) / fadeIn) * min(1f, (endX - x) / fadeOut)
        val y = centerY + amplitude * fade * sin((x - startX) / wavelength * TWO_PI - phase)
        path.lineTo(x, y)
    }
    drawPath(path, color, style = Stroke(width = stroke, cap = StrokeCap.Round))
}

/**
 * Barra de progreso ondulada estilo Material 3 Expressive: la parte reproducida ondula
 * mientras suena y se aplana al pausar o al arrastrar.
 */
@Composable
fun WavySlider(
    value: Float,
    onSeek: (Float) -> Unit,
    modifier: Modifier = Modifier,
    playing: Boolean = true,
    wavy: Boolean = true,
    enabled: Boolean = true,
    onScrub: (Float?) -> Unit = {},
    activeColor: Color = MaterialTheme.colorScheme.primary,
    inactiveColor: Color = MaterialTheme.colorScheme.secondaryContainer,
    thumbColor: Color = activeColor,
    trackWidth: Dp = 6.dp,
    height: Dp = 44.dp,
) {
    var dragValue by remember { mutableStateOf<Float?>(null) }
    val dragging = dragValue != null
    val target = (dragValue ?: value).coerceIn(0f, 1f)
    val shown by animateFloatAsState(target, if (dragging) snap() else tween(280, easing = LinearEasing), label = "pos")
    val amp by animateFloatAsState(
        if (wavy && playing && !dragging) 1f else 0f,
        spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessLow), label = "amp",
    )
    val thumbW by animateDpAsState(if (dragging) 3.dp else 5.dp, spring(0.5f, Spring.StiffnessMedium), label = "tw")
    val thumbH by animateDpAsState(if (dragging) 34.dp else 24.dp, spring(0.5f, Spring.StiffnessMedium), label = "th")
    val phase = rememberWavePhase(wavy && playing)
    val seek by rememberUpdatedState(onSeek)
    val scrub by rememberUpdatedState(onScrub)

    Canvas(
        modifier
            .fillMaxWidth()
            .height(height)
            .semantics { progressBarRangeInfo = ProgressBarRangeInfo(target, 0f..1f) }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                val pad = 10.dp.toPx()
                fun frac(x: Float) = ((x - pad) / (size.width - 2 * pad)).coerceIn(0f, 1f)
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    dragValue = frac(down.position.x)
                    scrub(dragValue)
                    drag(down.id) { change ->
                        dragValue = frac(change.position.x)
                        scrub(dragValue)
                        change.consume()
                    }
                    dragValue?.let { seek(it) }
                    dragValue = null
                    scrub(null)
                }
            },
    ) {
        val pad = 10.dp.toPx()
        val cy = size.height / 2
        val x0 = pad
        val x1 = size.width - pad
        val thumbX = x0 + (x1 - x0) * shown
        val stroke = trackWidth.toPx()
        val gap = 7.dp.toPx()
        drawWave(x0, thumbX - gap, cy, activeColor, stroke, 4.5.dp.toPx() * amp, 34.dp.toPx(), phase())
        val startInactive = thumbX + gap
        if (startInactive < x1) {
            drawLine(inactiveColor, Offset(startInactive, cy), Offset(x1, cy), stroke, StrokeCap.Round)
            if (x1 - startInactive > stroke) drawCircle(activeColor, stroke * 0.3f, Offset(x1, cy))
        }
        val tw = thumbW.toPx()
        val th = thumbH.toPx()
        drawRoundRect(thumbColor, Offset(thumbX - tw / 2, cy - th / 2), Size(tw, th), CornerRadius(tw / 2))
    }
}

/** Indicador ondulado sin interacción (reproductor en miniatura, tarjetas...). */
@Composable
fun WavyProgress(
    progress: Float,
    modifier: Modifier = Modifier,
    playing: Boolean = true,
    wavy: Boolean = true,
    activeColor: Color = MaterialTheme.colorScheme.primary,
    inactiveColor: Color = MaterialTheme.colorScheme.outlineVariant,
    trackWidth: Dp = 3.dp,
) {
    val shown by animateFloatAsState(progress.coerceIn(0f, 1f), tween(300, easing = LinearEasing), label = "p")
    val amp by animateFloatAsState(if (wavy && playing) 1f else 0f, spring(0.55f, Spring.StiffnessLow), label = "a")
    val phase = rememberWavePhase(wavy && playing)
    Canvas(modifier.fillMaxWidth().height(10.dp)) {
        val stroke = trackWidth.toPx()
        val x0 = stroke
        val x1 = size.width - stroke
        val cy = size.height / 2
        val px = x0 + (x1 - x0) * shown
        val gap = 4.dp.toPx()
        if (px + gap < x1) drawLine(inactiveColor, Offset(px + gap, cy), Offset(x1, cy), stroke, StrokeCap.Round)
        drawWave(x0, px, cy, activeColor, stroke, 2.4.dp.toPx() * amp, 22.dp.toPx(), phase())
    }
}

/** Línea ondulada decorativa para separar cabeceras. */
@Composable
fun WavyDivider(modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.primary) {
    Canvas(modifier.fillMaxWidth().height(14.dp)) {
        drawWave(2.dp.toPx(), size.width - 2.dp.toPx(), size.height / 2, color, 3.dp.toPx(), 3.5.dp.toPx(), 30.dp.toPx(), 0f)
    }
}
