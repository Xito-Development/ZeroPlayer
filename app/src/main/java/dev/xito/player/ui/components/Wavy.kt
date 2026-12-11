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
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.graphics.drawscope.clipPath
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
            // Se da la vuelta cada 20 ciclos (no cada uno): los estilos mueven capas a 1,6×, 1,3×, 0,75×… de esta fase y,
            // si volviera a 0 en cada ciclo, darían un salto (parecía un GIF repitiéndose).
            phase = (phase + (now - last) / 1_000_000_000f * TWO_PI * 0.8f) % (TWO_PI * 20f)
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

/** Estilos de la barra de progreso (Ajustes → Apariencia). Los de [needsAudio] siguen la música que suena. */
val SeekStyleNames = listOf("Lisa", "Ondas", "Latido", "Barras", "Osciloscopio", "Puntos", "Mar")
fun seekStyleNeedsAudio(style: Int) = style in 2..4

/** Golpes de la música: [beat] 0‥1 (−1 si no se escucha el audio) y cuándo fueron los últimos golpes (ns). */
@androidx.compose.runtime.Stable
private class AudioPulse {
    var beat by mutableFloatStateOf(-1f)
    var frame by androidx.compose.runtime.mutableLongStateOf(0L)
    val kicks = LongArray(3)
    val mapBands = FloatArray(dev.xito.player.features.BeatMap.BANDS)
    val mapWave = FloatArray(128)
    var sBands = FloatArray(0)
    var sWave = FloatArray(0)
    /** Segundos desde el golpe [i] (0 = el último), o −1 si no hay. */
    fun kickAge(i: Int): Float = if (kicks[i] == 0L) -1f else (frame - kicks[i]) / 1e9f
}

/**
 * Escucha lo que suena (solo mientras [on] y con permiso) y detecta los golpes de graves: cuando la energía sube de
 * golpe por encima de su media reciente es un «bombo». Así el latido va al ritmo de cada canción, no a un nivel fijo.
 */
@Composable
private fun rememberAudioPulse(on: Boolean): Triple<AudioPulse, () -> FloatArray, () -> FloatArray> {
    val context = androidx.compose.ui.platform.LocalContext.current
    // 2.23 · Primero, el ritmo sacado de la propia canción (sin micrófono). Mientras se analiza (o si no se puede),
    // se escucha lo que suena con el permiso del micrófono; si tampoco hay, golpes simulados.
    val pst = dev.xito.player.playback.Player.state.collectAsState().value
    val cur = pst.current
    // También cuando termina de resolverse (las de internet necesitan la dirección real del audio).
    LaunchedEffect(on, cur?.key, pst.resolving) { if (on && cur != null && !pst.resolving) dev.xito.player.features.BeatMap.request(context, cur) }
    val map = dev.xito.player.features.BeatMap.current.collectAsState().value?.takeIf { on && it.key == cur?.key }
    val allowed = remember(on) {
        androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED
    }
    val live = on && allowed && map == null
    androidx.compose.runtime.DisposableEffect(live) {
        if (live) dev.xito.player.features.AudioViz.acquire()
        onDispose { if (live) dev.xito.player.features.AudioViz.release() }
    }
    val bands by dev.xito.player.features.AudioViz.bands.collectAsState()
    val wave by dev.xito.player.features.AudioViz.wave.collectAsState()
    val pulse = remember { AudioPulse() }
    // Con el mapa de la canción: todo sale de la posición (interpolada entre los avisos del reproductor).
    LaunchedEffect(map) {
        val m = map ?: return@LaunchedEffect
        val ks = LongArray(3)
        var basePos = dev.xito.player.playback.Player.position.value
        var baseT = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            val p = dev.xito.player.playback.Player.position.value
            if (p != basePos) { basePos = p; baseT = now }
            val playing = dev.xito.player.playback.Player.state.value.playing
            val pos = basePos + if (playing) ((now - baseT) / 1_000_000L).coerceAtMost(1500) else 0L
            val f = (pos / dev.xito.player.features.BeatMap.HOP_MS).toInt()
            val n = m.kicksBefore(pos, ks)
            for (i in 0 until 3) pulse.kicks[i] = if (i < n) now - (pos - ks[i]) * 1_000_000L else 0L
            val env = if (n > 0) kotlin.math.exp(-(pos - ks[0]) / 1000f * 6.5f) else 0f
            pulse.beat = kotlin.math.max(env, m.bass.getOrElse(f.coerceAtLeast(0)) { 0f } * 0.35f)
            val bb = pulse.mapBands
            for (b in 0 until dev.xito.player.features.BeatMap.BANDS) bb[b] = m.band(f, b)
            val ww = pulse.mapWave
            val start = (pos * 2 - 64).toInt() // 2 kHz → 2 muestras por ms
            for (i in ww.indices) ww[i] = m.wave.getOrElse(start + i) { 0 } / m.peak.toFloat()
            pulse.frame = now
        }
    }
    LaunchedEffect(live) {
        if (!live) { if (map == null) { pulse.beat = -1f; pulse.kicks.fill(0L) }; return@LaunchedEffect }
        var last = withFrameNanos { it }
        var avg = 0.3f; var prev = 0f; var env = 0f
        while (true) {
            val now = withFrameNanos { it }
            val dt = ((now - last) / 1e9f).coerceIn(0f, 0.1f); last = now
            val b = dev.xito.player.features.AudioViz.bands.value
            val w = floatArrayOf(1.3f, 1.3f, 1.1f, 1f, 0.8f, 0.6f)
            var lvl = 0f; var ws = 0f
            for (i in 0 until min(w.size, b.size)) { lvl += b[i] * w[i]; ws += w[i] }
            if (ws > 0f) lvl /= ws
            avg += (lvl - avg) * min(1f, dt * 1.4f)
            val rise = lvl - prev; prev = lvl
            if (lvl > avg * 1.16f + 0.025f && rise > 0.012f && now - pulse.kicks[0] > 180_000_000L) {
                env = 1f
                pulse.kicks[2] = pulse.kicks[1]; pulse.kicks[1] = pulse.kicks[0]; pulse.kicks[0] = now
            }
            env *= kotlin.math.exp(-dt * 6.5f)
            val body = ((lvl - avg * 0.8f) / 0.3f).coerceIn(0f, 1f)
            pulse.beat = kotlin.math.max(env, body * 0.35f)
            pulse.frame = now
        }
    }
    // Suavizado: el audio llega a saltos (20–50 veces por segundo); cada fotograma se acerca un poco al valor nuevo,
    // así las barras y la onda se mueven fluidas en vez de a golpes.
    LaunchedEffect(on) {
        if (!on) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            val k = min(1f, (now - last) / 1e9f * 16f); last = now
            val b = if (map != null) pulse.mapBands else dev.xito.player.features.AudioViz.bands.value
            val w = if (map != null) pulse.mapWave else dev.xito.player.features.AudioViz.wave.value
            if (pulse.sBands.size != b.size) pulse.sBands = b.copyOf()
            if (pulse.sWave.size != w.size) pulse.sWave = w.copyOf()
            for (i in b.indices) pulse.sBands[i] += (b[i] - pulse.sBands[i]) * k
            for (i in w.indices) pulse.sWave[i] += (w[i] - pulse.sWave[i]) * min(1f, k * 1.6f)
            pulse.frame = now
        }
    }
    return Triple(pulse, { if (pulse.sBands.isNotEmpty()) pulse.sBands else if (map != null) pulse.mapBands else bands }, { if (pulse.sWave.isNotEmpty()) pulse.sWave else if (map != null) pulse.mapWave else wave })
}

/** Sin escuchar el audio: golpes simulados (dos por vuelta de la fase, unos 96 por minuto), con subida seca y caída. */
private fun simKick(phase: Float): Pair<Float, Float> {
    val beats = phase / TWO_PI * 2f
    val since = (beats - kotlin.math.floor(beats)) * 0.625f // segundos desde el último golpe
    return kotlin.math.exp(-since * 7f) to since
}

/** Aros que salen del mango con cada golpe (como una gota). */
private fun DrawScope.drawRipples(center: Offset, color: Color, ages: List<Float>, maxR: Float, base: Float) {
    for (a in ages) {
        if (a < 0f || a > 0.7f) continue
        val t = a / 0.7f
        drawCircle(color.copy(alpha = 0.55f * (1f - t) * (1f - t)), base + (maxR - base) * (1f - (1f - t) * (1f - t)), center, style = Stroke(width = 2.dp.toPx() * (1f - t * 0.6f)))
    }
}

/** Gira el tono de un color [deg] grados (para los otros colores del Mar, a juego con el principal). */
internal fun hueShift(c: Color, deg: Float): Color {
    val r = Math.toRadians(deg.toDouble()); val co = kotlin.math.cos(r).toFloat(); val si = kotlin.math.sin(r).toFloat()
    val nr = (0.299f + 0.701f * co + 0.168f * si) * c.red + (0.587f - 0.587f * co + 0.330f * si) * c.green + (0.114f - 0.114f * co - 0.497f * si) * c.blue
    val ng = (0.299f - 0.299f * co - 0.328f * si) * c.red + (0.587f + 0.413f * co + 0.035f * si) * c.green + (0.114f - 0.114f * co + 0.292f * si) * c.blue
    val nb = (0.299f - 0.300f * co + 1.250f * si) * c.red + (0.587f - 0.588f * co - 1.050f * si) * c.green + (0.114f + 0.886f * co - 0.203f * si) * c.blue
    return Color(nr.coerceIn(0f, 1f), ng.coerceIn(0f, 1f), nb.coerceIn(0f, 1f), c.alpha)
}

/**
 * Mar (2.28): el Mar de siempre (una franja de agua con olas que nunca se repiten, brillo arriba, espuma en la
 * cresta y salpicadura junto al mango; lo que falta, mar en calma) con toques de One UI 7: olas gorditas en tres
 * capas de colores a juego (el principal y dos tonos vecinos). En pausa todo se aplana poco a poco.
 * Las velocidades son múltiplos de 1/20 de la fase (que da la vuelta cada 20 ciclos): sin saltos.
 */
internal fun DrawScope.drawSea(x0: Float, ax: Float, bx: Float, x1: Float, cy: Float, stroke: Float, active: Color, inactive: Color, amp: Float, ampMax: Float, wl: Float, phase: Float) {
    val band = stroke * 1.25f
    val bottom = cy + band / 2
    // Lo que falta: mar en calma, una franja baja con un rizo apenas visible.
    if (bx < x1) {
        val ra = band * 0.12f * amp
        val p = Path(); var px = bx
        val calmTop = cy - band * 0.3f
        p.moveTo(px, cy + band * 0.3f)
        while (px <= x1) { p.lineTo(px, calmTop + ra * sin((px - x0) / (wl * 1.6f) * TWO_PI + phase * 0.15f)); px += 2f }
        p.lineTo(x1, cy + band * 0.3f); p.close()
        clipPath(Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(bx, calmTop - ra - 1f, x1, cy + band * 0.3f, CornerRadius(band * 0.3f))) }) { drawPath(p, inactive) }
    }
    if (ax <= x0) return
    val len = ax - x0
    val a = ampMax * 2.8f * amp
    val fin = min(len * 0.35f, wl * 2f).coerceAtLeast(1f)
    // (largo de ola, sentido, desfase, giro de color, opacidad); la última es la ola de delante.
    val layers = listOf(
        floatArrayOf(6.5f, 1f, 4.0f, -95f, 0.7f),
        floatArrayOf(4.6f, -1f, 2.1f, -45f, 0.75f),
        floatArrayOf(5.4f, 1f, 0f, 0f, 1f),
    )
    val clip = Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(x0, cy - band / 2 - a * 1.6f - 2f, ax, bottom, CornerRadius(band / 2))) }
    clipPath(clip) {
        for ((n, l) in layers.withIndex()) {
            val front = n == layers.lastIndex
            if (!front && a < 0.4f) continue
            val fout = (if (front) min(len * 0.25f, wl * 0.7f) else min(len * 0.3f, wl * 1.5f)).coerceAtLeast(1f)
            val lw = wl * l[0]; val dir = l[1]; val sd = l[2]
            val breath = 0.72f + 0.28f * sin(phase * 0.2f + sd)
            // Junto al mango el agua sube y salpica un poco al avanzar.
            val splash = if (front) a * 0.4f * (0.55f + 0.45f * sin(phase * 0.6f)) else 0f
            fun h(px: Float): Float {
                val q = (px - x0) / lw * TWO_PI
                // Cada ola es la suma de varias de distinto tamaño y velocidad: nunca se repite.
                val surf = 0.46f * sin(q - dir * phase * 0.25f + sd) + 0.24f * sin(q / 0.47f + dir * phase * 0.4f + sd * 2.3f) +
                    0.1f * sin(q / 0.24f - dir * phase * 0.6f + sd * 0.7f) + 0.3f * sin(q / 2f + dir * phase * 0.1f + sd * 1.7f)
                val v = (0.5f + 0.5f * surf / 1.1f).coerceIn(0f, 1f)
                val i = ((px - x0) / fin).coerceIn(0f, 1f); val o = ((ax - px) / fout).coerceIn(0f, 1f)
                val ein = i * i * (3 - 2 * i)
                val d = (ax - px) / (wl * 0.45f)
                return a * breath * ein * (o * o * (3 - 2 * o)) * (0.3f + 0.7f * Math.pow(v.toDouble(), 0.7).toFloat()) + splash * ein * kotlin.math.exp(-d * d)
            }
            val top = Path(); val path = Path()
            var px = x0
            path.moveTo(px, bottom)
            val y0 = cy - band / 2 - h(px); path.lineTo(px, y0); top.moveTo(px, y0)
            while (px < ax) { px = min(ax, px + 2f); val y = cy - band / 2 - h(px); path.lineTo(px, y); top.lineTo(px, y) }
            path.lineTo(ax, bottom); path.close()
            val c = if (l[3] == 0f) active else hueShift(active, l[3])
            // Brillo arriba, como el agua de antes.
            drawPath(path, androidx.compose.ui.graphics.Brush.verticalGradient(listOf(lerpWhite(c, 0.4f).copy(alpha = l[4]), c.copy(alpha = l[4] * 0.85f)), startY = cy - band / 2 - a, endY = bottom))
            // Espuma: una línea clara en la cresta de la ola de delante.
            if (front) drawPath(top, Color.White.copy(alpha = 0.22f + 0.28f * amp), style = Stroke(stroke * 0.3f, cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
        }
    }
}

/**
 * Barra de progreso «Mar» sola (sin arrastrar), para la tele y otros sitios: ola mientras suena, lisa en pausa,
 * y el mango redondo con borde claro.
 */
@Composable
fun SeaBar(fraction: Float, playing: Boolean, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.primary,
           track: Color = color.copy(alpha = 0.3f), stroke: Dp = 5.dp, thumb: Boolean = true) {
    val phase = rememberWavePhase(playing)
    val amp by animateFloatAsState(if (playing) 1f else 0f, tween(700), label = "seaAmp")
    Canvas(modifier.fillMaxWidth().height(stroke * 6)) {
        val sw = stroke.toPx()
        val r = sw * 1.2f
        val x0 = r; val x1 = size.width - r
        val x = x0 + (x1 - x0) * fraction.coerceIn(0f, 1f)
        val cy = size.height / 2
        drawSea(x0, x, x, x1, cy, sw, color, track, amp, sw * 1.1f, sw * 7.5f, phase())
        if (thumb) {
            drawCircle(Color.Black.copy(alpha = 0.2f), r + sw * 0.25f, Offset(x, cy + sw * 0.15f))
            drawCircle(Color.White, r, Offset(x, cy))
            drawCircle(color, r - sw * 0.5f, Offset(x, cy))
        }
    }
}

private fun lerpWhite(c: Color, t: Float) = Color(c.red + (1f - c.red) * t, c.green + (1f - c.green) * t, c.blue + (1f - c.blue) * t, c.alpha)

/** Alturas fijas de las barras (cada canción tiene su «dibujo», como en SoundCloud). */
private fun barProfile(seed: Int, n: Int): FloatArray {
    val r = java.util.Random(seed.toLong() * 31 + 7)
    val out = FloatArray(n)
    var v = 0.5f
    for (i in 0 until n) { v = (v * 0.45f + r.nextFloat() * 0.55f).coerceIn(0.08f, 1f); out[i] = (0.12f + 0.88f * v * v * 1.3f).coerceAtMost(1f) }
    return out
}

/**
 * Dibuja la pista en el estilo elegido: la parte ya reproducida (de [x0] a [ax]) con [active] y la que falta (de [bx]
 * a [x1]) con [inactive].
 */
private fun DrawScope.drawSeekTrack(
    style: Int, x0: Float, ax: Float, bx: Float, x1: Float, cy: Float, active: Color, inactive: Color, stroke: Float,
    amp: Float, ampMax: Float, wavelength: Float, phase: Float, beat: Float, bands: FloatArray, wave: FloatArray, seed: Int, playedX: Float,
    kicks: List<Float> = emptyList(),
) {
    fun inactiveLine() { if (bx < x1) drawLine(inactive, Offset(bx, cy), Offset(x1, cy), stroke, StrokeCap.Round) }
    when (style) {
        0 -> { if (ax > x0) drawLine(active, Offset(x0, cy), Offset(ax, cy), stroke, StrokeCap.Round); inactiveLine() }
        2 -> {
            // Latido: con cada golpe de graves la onda salta, engorda y brilla, y del mango sale un aro (sin permiso
            // para escuchar, golpes simulados a ritmo).
            val sim = beat < 0f
            val (k, since) = if (sim) simKick(phase) else beat to (kicks.firstOrNull() ?: -1f)
            val ka = k * amp
            val a = ampMax * amp * (0.25f + 1.35f * k)
            val wl = wavelength * (1f - 0.3f * k)
            val sw = stroke * (1f + 0.45f * ka)
            // Resplandor detrás de la onda en cada golpe.
            if (ka > 0.05f) drawWave(x0, ax, cy, active.copy(alpha = 0.14f * ka), sw * 2.4f, a, wl, phase * 1.6f)
            drawWave(x0, ax, cy, active, sw, a, wl, phase * 1.6f)
            inactiveLine()
            if (amp > 0.05f) {
                val ages = if (sim) listOf(since, since + 0.625f) else kicks
                drawRipples(Offset(playedX, cy), active, ages, stroke * 5.5f, stroke * 0.9f)
            }
        }
        6 -> drawSea(x0, ax, bx, x1, cy, stroke, active, inactive, amp, ampMax, wavelength * 1.25f, phase)
        3 -> {
            // Barras verticales a lo largo de toda la pista; con música, se mueven con el espectro.
            val bw = stroke * 0.7f
            val step = bw + stroke * 0.75f
            val n = ((x1 - x0) / step).toInt().coerceAtLeast(2)
            val prof = barProfile(seed, n)
            val maxH = ampMax * 3.4f
            for (i in 0 until n) {
                val x = x0 + i * step + bw / 2
                if (x > ax && x < bx) continue
                val live = if (bands.isNotEmpty() && beat >= 0f) bands[(i * bands.size / n).coerceIn(0, bands.size - 1)] else 0f
                val h = (stroke * 0.8f + maxH * (prof[i] * (0.45f + 0.55f * amp) * (if (beat >= 0f) 0.55f else 1f) + live * 0.75f * amp)).coerceAtMost(maxH * 1.15f)
                if (x <= ax) drawLine(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(lerpWhite(active, 0.4f), active, lerpWhite(active, 0.4f)), startY = cy - h / 2, endY = cy + h / 2), Offset(x, cy - h / 2), Offset(x, cy + h / 2), bw, StrokeCap.Round)
                else drawLine(inactive, Offset(x, cy - h / 2), Offset(x, cy + h / 2), bw, StrokeCap.Round)
            }
        }
        4 -> {
            // Osciloscopio: la parte reproducida es la forma de onda real de lo que suena.
            if (beat < 0f || wave.isEmpty() || amp < 0.05f) drawWave(x0, ax, cy, active, stroke, ampMax * amp, wavelength, phase)
            else if (ax > x0) {
                val path = Path()
                val len = ax - x0
                var x = x0
                path.moveTo(x, cy)
                while (x < ax) {
                    x = min(x + 2f, ax)
                    val t = (x - x0) / len
                    val fade = min(1f, (x - x0) / (wavelength * 0.45f)) * min(1f, (ax - x) / (wavelength * 0.3f))
                    val v = wave[((t * (wave.size - 1)).toInt()).coerceIn(0, wave.size - 1)]
                    path.lineTo(x, cy + v * ampMax * 2.2f * fade * amp)
                }
                drawPath(path, active.copy(alpha = 0.14f), style = Stroke(width = stroke * 1.7f, cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
                drawPath(path, active, style = Stroke(width = stroke * 0.75f, cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
            }
            inactiveLine()
        }
        5 -> {
            // Puntos: los ya reproducidos, grandes y de color; una ola suave los recorre mientras suena.
            val step = stroke * 2.1f
            val n = ((x1 - x0) / step).toInt().coerceAtLeast(2)
            for (i in 0..n) {
                val x = x0 + i * step
                if (x > ax && x < bx) continue
                val played = x <= ax
                val lift = if (played) ampMax * 0.8f * amp * sin(i * 0.55f - phase * 1.3f) else 0f
                val live = if (played && bands.isNotEmpty() && beat >= 0f) bands[(i * bands.size / (n + 1)).coerceIn(0, bands.size - 1)] * amp else 0f
                drawCircle(if (played) active else inactive, if (played) stroke * (0.5f + 0.35f * live) else stroke * 0.32f, Offset(x, cy + lift))
            }
        }
        else -> { drawWave(x0, ax, cy, active, stroke, ampMax * amp, wavelength, phase); inactiveLine() }
    }
}

/**
 * Barra de progreso estilo Material 3 Expressive. Por defecto usa el estilo de Ajustes (ondas, latido, barras…); la
 * parte reproducida se anima mientras suena y se aplana al pausar o al arrastrar.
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
    style: Int = -1,
    seed: Int = 0,
    live: Boolean = true,
) {
    val st = if (style >= 0) style else dev.xito.player.data.Prefs.settings.collectAsState().value.seekStyle.let { if (!wavy && it == 1) 0 else it }
    var dragValue by remember { mutableStateOf<Float?>(null) }
    val dragging = dragValue != null
    val target = (dragValue ?: value).coerceIn(0f, 1f)
    val shown by animateFloatAsState(target, if (dragging) snap() else tween(280, easing = LinearEasing), label = "pos")
    val animated = st != 0
    val amp by animateFloatAsState(
        if (animated && playing && !dragging) 1f else 0f,
        spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessLow), label = "amp",
    )
    val thumbW by animateDpAsState(if (dragging) 3.dp else 5.dp, spring(0.5f, Spring.StiffnessMedium), label = "tw")
    val thumbH by animateDpAsState(if (dragging) 34.dp else 24.dp, spring(0.5f, Spring.StiffnessMedium), label = "th")
    val phase = rememberWavePhase(animated && playing)
    val (pulse, bands, wave) = rememberAudioPulse(live && playing && seekStyleNeedsAudio(st))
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
        val b = pulse.beat
        val kicks = if (b >= 0f) listOf(pulse.kickAge(0), pulse.kickAge(1), pulse.kickAge(2)) else emptyList()
        val sea = st == 6
        val g = if (sea) 0f else gap
        drawSeekTrack(st, x0, thumbX - g, thumbX + g, x1, cy, activeColor, inactiveColor, stroke, amp, 4.5.dp.toPx(), 34.dp.toPx(), phase(), b, bands(), wave(), seed, thumbX, kicks)
        if (st != 3 && st != 5 && !sea && thumbX + gap < x1 && x1 - thumbX - gap > stroke) drawCircle(activeColor, stroke * 0.3f, Offset(x1, cy))
        if (sea) {
            // Mango redondo con borde claro (como One UI).
            val r = (if (dragging) 13.dp else 10.dp).toPx()
            drawCircle(Color.Black.copy(alpha = 0.18f), r + 1.5.dp.toPx(), Offset(thumbX, cy + 1.dp.toPx()))
            drawCircle(Color.White, r, Offset(thumbX, cy))
            drawCircle(thumbColor, r - 3.dp.toPx(), Offset(thumbX, cy))
        } else {
            val k = if (st == 2) 1f + 0.35f * (if (b >= 0f) b else simKick(phase()).first) * amp else 1f
            val tw = thumbW.toPx() * (1f + (k - 1f) * 0.6f)
            val th = thumbH.toPx() * k
            drawRoundRect(thumbColor, Offset(thumbX - tw / 2, cy - th / 2), Size(tw, th), CornerRadius(tw / 2))
        }
    }
}

/** Indicador sin interacción (reproductor en miniatura, tarjetas...). No escucha el audio: ahorra batería. */
@Composable
fun WavyProgress(
    progress: Float,
    modifier: Modifier = Modifier,
    playing: Boolean = true,
    wavy: Boolean = true,
    activeColor: Color = MaterialTheme.colorScheme.primary,
    inactiveColor: Color = MaterialTheme.colorScheme.outlineVariant,
    trackWidth: Dp = 3.dp,
    style: Int = -1,
    seed: Int = 0,
) {
    val st = if (style >= 0) style else dev.xito.player.data.Prefs.settings.collectAsState().value.seekStyle.let { if (!wavy && it == 1) 0 else it }
    val shown by animateFloatAsState(progress.coerceIn(0f, 1f), tween(300, easing = LinearEasing), label = "p")
    val amp by animateFloatAsState(if (st != 0 && playing) 1f else 0f, spring(0.55f, Spring.StiffnessLow), label = "a")
    val phase = rememberWavePhase(st != 0 && playing)
    Canvas(modifier.fillMaxWidth().height(if (st == 3 || st == 6) 14.dp else 10.dp)) {
        val stroke = trackWidth.toPx()
        val x0 = stroke
        val x1 = size.width - stroke
        val cy = size.height / 2
        val px = x0 + (x1 - x0) * shown
        val gap = 4.dp.toPx()
        drawSeekTrack(st, x0, px, px + gap, x1, cy, activeColor, inactiveColor, stroke, amp, 2.4.dp.toPx(), 22.dp.toPx(), phase(), -1f, FloatArray(0), FloatArray(0), seed, px)
    }
}

/** Muestra pequeña de un estilo (para elegirlo en Ajustes). */
@Composable
fun SeekStylePreview(style: Int, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.primary, inactive: Color = MaterialTheme.colorScheme.outlineVariant) {
    WavyProgress(0.62f, modifier, playing = true, activeColor = color, inactiveColor = inactive, trackWidth = 3.dp, style = style, seed = 5)
}

/** Línea ondulada decorativa para separar cabeceras. */
@Composable
fun WavyDivider(modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.primary) {
    Canvas(modifier.fillMaxWidth().height(14.dp)) {
        drawWave(2.dp.toPx(), size.width - 2.dp.toPx(), size.height / 2, color, 3.dp.toPx(), 3.5.dp.toPx(), 30.dp.toPx(), 0f)
    }
}
