package dev.xito.player.features

import dev.xito.player.data.I18n

import android.media.audiofx.Visualizer
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import kotlinx.coroutines.launch
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import dev.xito.player.playback.Player
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Lee en tiempo real el sonido que sale del reproductor (espectro y forma de onda).
 * Necesita el permiso de micrófono: Android lo exige para cualquier visualizador, aunque no se graba nada.
 */
object AudioViz {
    const val BANDS = 48
    val bands = MutableStateFlow(FloatArray(BANDS))
    val wave = MutableStateFlow(FloatArray(128))
    private var viz: Visualizer? = null
    private var users = 0
    private val smooth = FloatArray(BANDS)

    fun acquire() {
        users++
        if (viz != null) return
        val sessions = listOf(Player.audioSessionId, 0).distinct().filter { it >= 0 }
        for (session in sessions) {
            viz = runCatching {
                Visualizer(session).apply {
                    captureSize = Visualizer.getCaptureSizeRange()[1].coerceAtMost(1024)
                    setDataCaptureListener(object : Visualizer.OnDataCaptureListener {
                        override fun onWaveFormDataCapture(v: Visualizer?, data: ByteArray?, rate: Int) { data?.let(::onWave) }
                        override fun onFftDataCapture(v: Visualizer?, data: ByteArray?, rate: Int) { data?.let(::onFft) }
                    }, Visualizer.getMaxCaptureRate(), true, true)
                    enabled = true
                }
            }.getOrNull()
            if (viz != null) break
        }
    }

    fun release() {
        users = (users - 1).coerceAtLeast(0)
        if (users > 0) return
        runCatching { viz?.enabled = false; viz?.release() }
        viz = null
        smooth.fill(0f)
        bands.value = FloatArray(BANDS)
    }

    private fun onWave(data: ByteArray) {
        val out = FloatArray(128)
        val step = data.size / 128f
        for (i in 0 until 128) out[i] = ((data[(i * step).toInt()].toInt() and 0xFF) - 128) / 128f
        wave.value = out
    }

    /** Agrupa el espectro en bandas con escala logarítmica (más detalle en graves) y suaviza la caída. */
    private fun onFft(data: ByteArray) {
        val n = data.size / 2
        if (n < 8) return
        val out = FloatArray(BANDS)
        for (b in 0 until BANDS) {
            val from = (2.0.pow(b * ln(n.toDouble()) / ln(2.0) / BANDS)).toInt().coerceIn(1, n - 1)
            val to = (2.0.pow((b + 1) * ln(n.toDouble()) / ln(2.0) / BANDS)).toInt().coerceIn(from + 1, n)
            var peak = 0f
            for (k in from until to) {
                val re = data[2 * k].toFloat(); val im = data[2 * k + 1].toFloat()
                peak = max(peak, hypot(re, im))
            }
            val db = (20 * kotlin.math.log10(peak.coerceAtLeast(1f)) / 42f).coerceIn(0f, 1f)
            smooth[b] = if (db > smooth[b]) db else smooth[b] * 0.82f + db * 0.18f
            out[b] = smooth[b]
        }
        bands.value = out
    }
}

/** Analizador: barras de espectro (modo 1) u onda (modo 2). */
@Composable
fun AudioVisualizer(mode: Int, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.primary) {
    DisposableEffect(Unit) { AudioViz.acquire(); onDispose { AudioViz.release() } }
    val bands by AudioViz.bands.collectAsState()
    val wave by AudioViz.wave.collectAsState()
    val accent = MaterialTheme.colorScheme.tertiary
    Canvas(modifier) {
        if (mode == 2) {
            val path = Path()
            val mid = size.height / 2
            wave.forEachIndexed { i, v ->
                val x = i / (wave.size - 1f) * size.width
                val y = mid + v * mid * 0.9f
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(path, Brush.horizontalGradient(listOf(color, accent, color)), style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
        } else {
            val gap = 3.dp.toPx()
            val w = (size.width - gap * (bands.size - 1)) / bands.size
            bands.forEachIndexed { i, v ->
                val h = max(w, v * size.height)
                drawRoundRect(
                    Brush.verticalGradient(listOf(accent, color), startY = size.height - h, endY = size.height),
                    Offset(i * (w + gap), size.height - h), Size(w, h), CornerRadius(w / 2),
                )
            }
        }
    }
}

/** Barritas que botan en la canción que está sonando (quietas si está en pausa). */
@Composable
fun PlayingBars(playing: Boolean, modifier: Modifier = Modifier, color: Color = Color.White, height: Dp = 18.dp) {
    val t = rememberInfiniteTransition(label = "bars")
    val speeds = listOf(420, 560, 360, 500)
    val values = speeds.mapIndexed { i, ms ->
        t.animateFloat(0.25f, 1f, infiniteRepeatable(tween(ms, easing = LinearEasing), RepeatMode.Reverse), label = "b${i}")
    }
    Row(modifier.size(width = height * 1.15f, height = height), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.Bottom) {
        values.forEachIndexed { i, v ->
            val f = if (playing) v.value else listOf(0.45f, 0.75f, 0.35f, 0.6f)[i]
            Box(Modifier.weight(1f).fillMaxHeight().graphicsLayer { scaleY = f; transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 1f) }.clip(RoundedCornerShape(2.dp)).background(color))
        }
    }
}

/**
 * Cuánto crece la carátula ahora mismo (1 = nada): da un pequeño salto con cada golpe de los graves.
 * Escucha el sonido que sale de ZeroPlayer (Android pide el permiso de micrófono para eso, aunque no graba nada).
 */
@androidx.compose.runtime.Composable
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

