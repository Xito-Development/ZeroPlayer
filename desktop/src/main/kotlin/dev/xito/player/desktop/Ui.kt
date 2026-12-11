package dev.xito.player.desktop

import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.draw.drawWithContent
import dev.chrisbanes.haze.hazeEffect
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.foundation.gestures.animateScrollBy
import kotlinx.coroutines.launch
import java.net.URI
import kotlin.math.PI
import kotlin.math.sin

/** Inter, incluida en la app para que el texto se vea igual en todos los ordenadores. */
val Inter: androidx.compose.ui.text.font.FontFamily by lazy {
    fun f(name: String, w: FontWeight) = androidx.compose.ui.text.platform.Font("Inter-$name", Engine::class.java.getResourceAsStream("/fonts/Inter-$name.ttf")!!.readBytes(), w)
    runCatching { androidx.compose.ui.text.font.FontFamily(f("Regular", FontWeight.Normal), f("Medium", FontWeight.Medium), f("SemiBold", FontWeight.SemiBold), f("Bold", FontWeight.Bold)) }
        .getOrDefault(androidx.compose.ui.text.font.FontFamily.Default)
}

val Accents = listOf(0xFF19C37D, 0xFF7C5CFF, 0xFF3D6BFF, 0xFF00A3C4, 0xFFFF7A1A, 0xFFE5484D, 0xFFE0409A)
val Hand = PointerIcon(java.awt.Cursor(java.awt.Cursor.HAND_CURSOR))

/** Color vivo de una carátula (el más saturado y luminoso), ajustado para que se lea bien sobre fondo oscuro. */
fun vividColor(img: ImageBitmap): Color? = runCatching {
    val pm = img.toPixelMap()
    val stepX = (img.width / 24).coerceAtLeast(1); val stepY = (img.height / 24).coerceAtLeast(1)
    var best: FloatArray? = null; var bs = -1f
    val hsv = FloatArray(3)
    var y = 0
    while (y < img.height) {
        var x = 0
        while (x < img.width) {
            val c = pm[x, y]
            java.awt.Color.RGBtoHSB((c.red * 255).toInt(), (c.green * 255).toInt(), (c.blue * 255).toInt(), hsv)
            val sc = hsv[1] * (0.4f + hsv[2])
            if (hsv[2] > 0.3f && sc > bs) { bs = sc; best = hsv.copyOf() }
            x += stepX
        }
        y += stepY
    }
    val b = best ?: return@runCatching null
    if (b[1] < 0.18f) return@runCatching null // casi gris: mejor el color elegido
    Color(java.awt.Color.HSBtoRGB(b[0], b[1].coerceIn(0.45f, 0.85f), b[2].coerceIn(0.78f, 1f)) or (0xFF shl 24))
}.getOrNull()

/** Color de la carátula de lo que suena (para teñir la app), o null. */
@Composable
fun rememberArtAccent(enabled: Boolean): Color? {
    val es by Engine.state.collectAsState()
    val img = rememberArt(if (enabled) es.art else null)
    return remember(img) { img?.let(::vividColor) }
}

@Composable
fun ZeroTheme(content: @Composable () -> Unit) {
    val s by Settings.values.collectAsState()
    val oled = s.theme == 3
    val dark = when (s.theme) { 1 -> false; 2, 3 -> true; else -> isSystemInDarkTheme() }
    val artAccent = rememberArtAccent(s.artColors)
    val a by androidx.compose.animation.animateColorAsState(artAccent ?: Color(Accents.getOrElse(s.accent) { Accents[0] }), tween(900))
    val scheme = if (oled) darkColorScheme(
        // OLED: negro puro (los píxeles apagados no gastan batería en pantallas OLED) y superficies casi negras.
        primary = a, onPrimary = Color(0xFF04140D), primaryContainer = a.copy(alpha = 0.18f), onPrimaryContainer = a,
        secondary = a, background = Color.Black, onBackground = Color(0xFFF2F2F5),
        surface = Color(0xFF050506), onSurface = Color(0xFFF2F2F5), surfaceVariant = Color(0xFF141416), onSurfaceVariant = Color(0xFF9A9AA2),
        surfaceContainerLowest = Color.Black, surfaceContainerLow = Color(0xFF09090A), surfaceContainer = Color(0xFF0E0E10),
        surfaceContainerHigh = Color(0xFF151517), surfaceContainerHighest = Color(0xFF1C1C1F), outlineVariant = Color(0x1AFFFFFF), outline = Color(0x2EFFFFFF),
    ) else if (dark) darkColorScheme(
        primary = a, onPrimary = Color(0xFF04140D), primaryContainer = a.copy(alpha = 0.2f), onPrimaryContainer = a,
        secondary = a, background = Color(0xFF161618), onBackground = Color(0xFFF2F2F5),
        surface = Color(0xFF1C1C1F), onSurface = Color(0xFFF2F2F5), surfaceVariant = Color(0xFF2A2A2F), onSurfaceVariant = Color(0xFFA0A0A8),
        surfaceContainerLowest = Color(0xFF111113), surfaceContainerLow = Color(0xFF1F1F23), surfaceContainer = Color(0xFF26262B),
        surfaceContainerHigh = Color(0xFF2F2F35), surfaceContainerHighest = Color(0xFF38383F), outlineVariant = Color(0x1FFFFFFF), outline = Color(0x33FFFFFF),
    ) else lightColorScheme(
        primary = a, onPrimary = Color.White, primaryContainer = a.copy(alpha = 0.16f), onPrimaryContainer = a,
        secondary = a, background = Color(0xFFF6F6F8), onBackground = Color(0xFF111114),
        surface = Color.White, onSurface = Color(0xFF111114), surfaceVariant = Color(0xFFECECEF), onSurfaceVariant = Color(0xFF6B6B73),
        surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFEFEFF2), surfaceContainer = Color(0xFFE9E9ED),
        surfaceContainerHigh = Color(0xFFE2E2E7), surfaceContainerHighest = Color(0xFFDADADF), outlineVariant = Color(0x14000000), outline = Color(0x26000000),
    )
    val base = Typography().let { t ->
        fun st(x: androidx.compose.ui.text.TextStyle) = x.copy(fontFamily = Inter)
        t.copy(displayLarge = st(t.displayLarge), displayMedium = st(t.displayMedium), displaySmall = st(t.displaySmall), headlineLarge = st(t.headlineLarge),
            headlineMedium = st(t.headlineMedium), headlineSmall = st(t.headlineSmall), titleLarge = st(t.titleLarge), titleMedium = st(t.titleMedium),
            titleSmall = st(t.titleSmall), bodyLarge = st(t.bodyLarge), bodyMedium = st(t.bodyMedium), bodySmall = st(t.bodySmall),
            labelLarge = st(t.labelLarge), labelMedium = st(t.labelMedium), labelSmall = st(t.labelSmall))
    }
    val typo = base.copy(
        displaySmall = base.displaySmall.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
        headlineMedium = base.headlineMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp),
        headlineSmall = base.headlineSmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp),
        titleLarge = base.titleLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    )
    MaterialTheme(scheme, typography = typo, content = content)
}

/** Los tres botones de ventana de macOS. Al pasar el ratón muestran sus símbolos. */
@Composable
fun TrafficLights(onClose: () -> Unit, onMinimize: () -> Unit, onZoom: () -> Unit, modifier: Modifier = Modifier) {
    val source = remember { MutableInteractionSource() }
    val hover by source.collectIsHoveredAsState()
    Row(modifier.hoverable(source).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Light(Color(0xFFFF5F57), hover, 0, onClose)
        Light(Color(0xFFFEBC2E), hover, 1, onMinimize)
        Light(Color(0xFF28C840), hover, 2, onZoom)
    }
}

/** Botones de ventana de Windows 11: minimizar, maximizar/restaurar y cerrar (rojo al pasar el ratón). */
@Composable
fun WindowButtons(onClose: () -> Unit, onMinimize: () -> Unit, onMaximize: () -> Unit, maximized: Boolean, modifier: Modifier = Modifier, tint: Color = MaterialTheme.colorScheme.onSurface) {
    Row(modifier) {
        CaptionButton(0, tint, false, t("Minimizar", "Minimize"), onMinimize)
        CaptionButton(if (maximized) 2 else 1, tint, false, if (maximized) t("Restaurar", "Restore") else t("Maximizar", "Maximize"), onMaximize)
        CaptionButton(3, tint, true, t("Cerrar", "Close"), onClose)
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun CaptionButton(kind: Int, tint: Color, close: Boolean, label: String, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val hover by source.collectIsHoveredAsState()
    val bg by animateColorAsState(when { hover && close -> Color(0xFFC42B1C); hover -> tint.copy(alpha = 0.09f); else -> Color.Transparent }, tween(120))
    val fg = if (hover && close) Color.White else tint
    androidx.compose.foundation.TooltipArea({ androidx.compose.material3.Text(label, Modifier.clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.inverseSurface).padding(horizontal = 8.dp, vertical = 4.dp), color = MaterialTheme.colorScheme.inverseOnSurface, style = MaterialTheme.typography.bodySmall) }, delayMillis = 700) {
        Canvas(Modifier.size(46.dp, 32.dp).background(bg).hoverable(source).clickable(interactionSource = source, indication = null, onClick = onClick)) {
            val cx = size.width / 2; val cy = size.height / 2; val u = 5.dp.toPx(); val sw = 1.dp.toPx()
            when (kind) {
                0 -> drawLine(fg, Offset(cx - u, cy), Offset(cx + u, cy), sw)
                1 -> drawRoundRect(fg, Offset(cx - u, cy - u), androidx.compose.ui.geometry.Size(2 * u, 2 * u), androidx.compose.ui.geometry.CornerRadius(1.5f.dp.toPx()), style = androidx.compose.ui.graphics.drawscope.Stroke(sw))
                2 -> {
                    val o = 2.dp.toPx()
                    drawRoundRect(fg, Offset(cx - u, cy - u + o), androidx.compose.ui.geometry.Size(2 * u - o, 2 * u - o), androidx.compose.ui.geometry.CornerRadius(1.5f.dp.toPx()), style = androidx.compose.ui.graphics.drawscope.Stroke(sw))
                    val p = Path().apply { moveTo(cx - u + o, cy - u); lineTo(cx + u, cy - u); lineTo(cx + u, cy + u - o) }
                    drawPath(p, fg, style = androidx.compose.ui.graphics.drawscope.Stroke(sw))
                }
                else -> { drawLine(fg, Offset(cx - u, cy - u), Offset(cx + u, cy + u), sw); drawLine(fg, Offset(cx + u, cy - u), Offset(cx - u, cy + u), sw) }
            }
        }
    }
}

@Composable
private fun Light(color: Color, hover: Boolean, kind: Int, onClick: () -> Unit) {
    Canvas(Modifier.size(13.dp).clip(CircleShape).background(color).pointerHoverIcon(Hand).clickable(onClick = onClick)) {
        if (!hover) return@Canvas
        val c = Color(0x99000000); val w = size.width; val sw = 1.4.dp.toPx()
        when (kind) {
            0 -> { drawLine(c, Offset(w * .3f, w * .3f), Offset(w * .7f, w * .7f), sw, StrokeCap.Round); drawLine(c, Offset(w * .7f, w * .3f), Offset(w * .3f, w * .7f), sw, StrokeCap.Round) }
            1 -> drawLine(c, Offset(w * .26f, w * .5f), Offset(w * .74f, w * .5f), sw, StrokeCap.Round)
            else -> {
                val p = Path().apply { moveTo(w * .28f, w * .62f); lineTo(w * .28f, w * .28f); lineTo(w * .62f, w * .28f); close(); moveTo(w * .72f, w * .38f); lineTo(w * .72f, w * .72f); lineTo(w * .38f, w * .72f); close() }
                drawPath(p, c)
            }
        }
    }
}

/** Estilos de la barra de progreso (igual que en el móvil; el osciloscopio solo está en Android). */
val SeekStyles = listOf(0 to ("Lisa" to "Flat"), 1 to ("Ondas" to "Waves"), 6 to ("Mar" to "Sea"), 2 to ("Latido" to "Pulse"), 3 to ("Barras" to "Bars"), 5 to ("Puntos" to "Dots"))

/** Golpes simulados del latido: tres por vuelta de la fase (unos 112 por minuto). Devuelve (fuerza, segundos desde el golpe). */
private fun simKick(phase: Float): Pair<Float, Float> {
    val beats = phase / (2 * PI.toFloat()) * 3f
    val since = (beats - kotlin.math.floor(beats)) * 0.533f
    return kotlin.math.exp(-since * 7f) to since
}

private fun lerpWhite(c: Color, t: Float) = Color(c.red + (1f - c.red) * t, c.green + (1f - c.green) * t, c.blue + (1f - c.blue) * t, c.alpha)

private fun hueShift(c: Color, deg: Float): Color {
    val r = Math.toRadians(deg.toDouble()); val co = kotlin.math.cos(r).toFloat(); val si = kotlin.math.sin(r).toFloat()
    val nr = (0.299f + 0.701f * co + 0.168f * si) * c.red + (0.587f - 0.587f * co + 0.330f * si) * c.green + (0.114f - 0.114f * co - 0.497f * si) * c.blue
    val ng = (0.299f - 0.299f * co - 0.328f * si) * c.red + (0.587f + 0.413f * co + 0.035f * si) * c.green + (0.114f - 0.114f * co + 0.292f * si) * c.blue
    val nb = (0.299f - 0.300f * co + 1.250f * si) * c.red + (0.587f - 0.588f * co - 1.050f * si) * c.green + (0.114f + 0.886f * co - 0.203f * si) * c.blue
    return Color(nr.coerceIn(0f, 1f), ng.coerceIn(0f, 1f), nb.coerceIn(0f, 1f), c.alpha)
}

/**
 * Mar (2.28): el Mar de siempre (franja de agua con olas que nunca se repiten, brillo, espuma, salpicadura y mar en
 * calma en lo que falta) con olas gorditas en tres capas de colores a juego, como One UI 7. Velocidades en múltiplos de 1/20 de la fase: sin saltos.
 */
fun androidx.compose.ui.graphics.drawscope.DrawScope.drawSea(ax: Float, bx: Float, cy: Float, stroke: Float, active: Color, inactive: Color, amp: Float, ampMax: Float, wl: Float, phase: Float) {
    val x0 = 0f; val x1 = size.width; val TWO_PI = 2 * PI.toFloat()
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
        clipPath(Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(bx, calmTop - ra - 1f, x1, cy + band * 0.3f, androidx.compose.ui.geometry.CornerRadius(band * 0.3f))) }) { drawPath(p, inactive) }
    }
    if (ax <= x0) return
    val len = ax - x0
    val a = ampMax * 2.8f * amp
    val fin = kotlin.math.min(len * 0.35f, wl * 2f).coerceAtLeast(1f)
    // (largo de ola, sentido, desfase, giro de color, opacidad); la última es la ola de delante.
    val layers = listOf(
        floatArrayOf(6.5f, 1f, 4.0f, -95f, 0.7f),
        floatArrayOf(4.6f, -1f, 2.1f, -45f, 0.75f),
        floatArrayOf(5.4f, 1f, 0f, 0f, 1f),
    )
    val clip = Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(x0, cy - band / 2 - a * 1.6f - 2f, ax, bottom, androidx.compose.ui.geometry.CornerRadius(band / 2))) }
    clipPath(clip) {
        for ((n, l) in layers.withIndex()) {
            val front = n == layers.lastIndex
            if (!front && a < 0.4f) continue
            val fout = (if (front) kotlin.math.min(len * 0.25f, wl * 0.7f) else kotlin.math.min(len * 0.3f, wl * 1.5f)).coerceAtLeast(1f)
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
            while (px < ax) { px = kotlin.math.min(ax, px + 2f); val y = cy - band / 2 - h(px); path.lineTo(px, y); top.lineTo(px, y) }
            path.lineTo(ax, bottom); path.close()
            val c = if (l[3] == 0f) active else hueShift(active, l[3])
            // Brillo arriba, como el agua de antes.
            drawPath(path, androidx.compose.ui.graphics.Brush.verticalGradient(listOf(lerpWhite(c, 0.4f).copy(alpha = l[4]), c.copy(alpha = l[4] * 0.85f)), startY = cy - band / 2 - a, endY = bottom))
            // Espuma: una línea clara en la cresta de la ola de delante.
            if (front) drawPath(top, Color.White.copy(alpha = 0.22f + 0.28f * amp), style = Stroke(stroke * 0.3f, cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
        }
    }
}

private fun barProfile(seed: Int, n: Int): FloatArray {
    val r = java.util.Random(seed.toLong() * 31 + 7)
    val out = FloatArray(n); var v = 0.5f
    for (i in 0 until n) { v = (v * 0.45f + r.nextFloat() * 0.55f).coerceIn(0.08f, 1f); out[i] = (0.12f + 0.88f * v * v * 1.3f).coerceAtMost(1f) }
    return out
}

/** Dibuja la pista en el estilo elegido: reproducido de 0 a [ax] con [color]; lo que falta desde [bx] con [track]. */
fun androidx.compose.ui.graphics.drawscope.DrawScope.drawSeekTrack(style: Int, ax: Float, bx: Float, mid: Float, color: Color, track: Color, sw: Float, amp: Float, ampMax: Float, wl: Float, phase: Float, seed: Int, beat: Float = -1f, ages: List<Float> = emptyList(), bands: FloatArray? = null) {
    val w = size.width
    fun rest() { if (bx < w) drawLine(track, Offset(bx, mid), Offset(w, mid), sw, StrokeCap.Round) }
    fun wave(a: Float, l: Float, ph: Float, stroke: Float, c: Color = color) {
        if (ax <= 0f) return
        val p = Path(); var px = 0f; p.moveTo(0f, mid)
        while (px <= ax) { val fade = kotlin.math.min(1f, px / (l * 0.45f)) * kotlin.math.min(1f, (ax - px) / (l * 0.3f)); p.lineTo(px, mid + a * fade * sin(px / l * 2 * PI.toFloat() - ph)); px += 2f }
        drawPath(p, c, style = Stroke(stroke, cap = StrokeCap.Round))
    }
    when (style) {
        0 -> { if (ax > 0f) drawLine(color, Offset(0f, mid), Offset(ax, mid), sw, StrokeCap.Round); rest() }
        2 -> {
            // Latido: golpes a ritmo; con cada uno la onda salta, engorda y brilla, y del mango sale un aro.
            // Con el ritmo de la canción, golpes de verdad; si no, a ritmo fijo.
            val (k, since) = if (beat >= 0f) beat to (ages.firstOrNull() ?: 9f) else simKick(phase)
            val ka = k * amp
            val a = ampMax * amp * (0.25f + 1.35f * k); val l = wl * (1f - 0.3f * k); val s2 = sw * (1f + 0.45f * ka)
            if (ka > 0.05f) wave(a, l, phase * 1.6f, s2 * 2.4f, color.copy(alpha = 0.14f * ka))
            wave(a, l, phase * 1.6f, s2); rest()
            if (amp > 0.05f) for (age in (if (beat >= 0f) ages else listOf(since, since + 0.533f))) {
                if (age > 0.7f) continue
                val t = age / 0.7f
                drawCircle(color.copy(alpha = 0.55f * (1f - t) * (1f - t)), sw * 0.9f + sw * 4.6f * (1f - (1f - t) * (1f - t)), Offset(ax, mid), style = Stroke(2.dp.toPx() * (1f - t * 0.6f)))
            }
        }
        6 -> drawSea(ax, bx, mid, sw, color, track, amp, ampMax, wl * 1.25f, phase)
        3 -> {
            val bw = sw * 0.7f; val step = bw + sw * 0.75f
            val n = (w / step).toInt().coerceAtLeast(2); val prof = barProfile(seed, n); val maxH = ampMax * 3.4f
            for (i in 0 until n) {
                val x = i * step + bw / 2
                if (x > ax && x < bx) continue
                val wob = if (x <= ax) 0.85f + 0.15f * amp * sin(i * 0.7f - phase * 2f) else 1f
                val live = if (bands != null && x <= ax) bands[(i * bands.size / n).coerceIn(0, bands.size - 1)] * amp else 0f
                val h = (sw * 0.8f + maxH * (prof[i] * wob * (if (bands != null) 0.55f else 1f) + live * 0.8f)).coerceAtMost(maxH * 1.2f)
                if (x <= ax) drawLine(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(lerpWhite(color, 0.4f), color, lerpWhite(color, 0.4f)), startY = mid - h / 2, endY = mid + h / 2), Offset(x, mid - h / 2), Offset(x, mid + h / 2), bw, StrokeCap.Round)
                else drawLine(track, Offset(x, mid - h / 2), Offset(x, mid + h / 2), bw, StrokeCap.Round)
            }
        }
        5 -> {
            val step = sw * 2.1f; val n = (w / step).toInt().coerceAtLeast(2)
            for (i in 0..n) {
                val x = i * step
                if (x > ax && x < bx) continue
                val played = x <= ax
                drawCircle(if (played) color else track, if (played) sw * 0.55f else sw * 0.32f, Offset(x, mid + if (played) ampMax * 0.8f * amp * sin(i * 0.55f - phase * 1.3f) else 0f))
            }
        }
        else -> { wave(ampMax * amp, wl, phase, sw); rest() }
    }
}

/** Barra de progreso (como Pixel / Android 13+): se anima mientras suena, en el estilo de Ajustes, y se puede arrastrar. */
@Composable
fun WavyBar(progress: () -> Float, playing: Boolean, onSeek: (Float) -> Unit, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.primary, track: Color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.18f), styleOverride: Int = -1) {
    val set by Settings.values.collectAsState()
    val style = if (styleOverride >= 0) styleOverride else set.seekStyle
    val es = Engine.state.collectAsState().value
    val seed = es.title.hashCode()
    // Ritmo de la propia canción para Latido y Barras (se analiza en segundo plano).
    val curKey = es.current?.key
    val needsBeat = style == 2 || style == 3
    LaunchedEffect(needsBeat, curKey, es.resolving) {
        if (!needsBeat || curKey == null) return@LaunchedEffect
        Engine.analysisSource?.takeIf { it.first == curKey }?.let { (k, m, o) -> BeatMap.request(k, m, o, es.current?.remote == true) }
    }
    val beatMap = BeatMap.current.collectAsState().value?.takeIf { needsBeat && it.key == curKey }
    val kickBuf = remember { LongArray(3) }
    val bandBuf = remember { FloatArray(BeatMap.BANDS) }
    var drag by remember { mutableStateOf<Float?>(null) }
    val amp by animateFloatAsState(if (playing && drag == null && style != 0) 1f else 0f, tween(500))
    // Reloj por fotograma: la barra avanza suave aunque VLC solo avise del tiempo unas pocas veces por segundo.
    var clock by remember { mutableStateOf(0L) }
    LaunchedEffect(playing) { while (playing) androidx.compose.runtime.withFrameNanos { clock = it } }
    val phase by rememberInfiniteTransition().animateFloat(0f, (2 * PI).toFloat() * 20f, infiniteRepeatable(tween(32_000, easing = LinearEasing), RepeatMode.Restart))
    val thumbH by animateDpAsState(if (drag != null) 22.dp else 16.dp)
    Canvas(
        modifier.fillMaxWidth().height(28.dp).pointerHoverIcon(Hand)
            .pointerInput(Unit) { detectTapGestures { onSeek((it.x / size.width).coerceIn(0f, 1f)) } }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { drag = (it.x / size.width).coerceIn(0f, 1f) },
                    onDragEnd = { drag?.let(onSeek); drag = null }, onDragCancel = { drag = null },
                ) { change, _ -> drag = (change.position.x / size.width).coerceIn(0f, 1f) }
            },
    ) {
        clock
        val shown = (drag ?: progress()).coerceIn(0f, 1f)
        val mid = size.height / 2; val x = size.width * shown; val sw = 4.dp.toPx()
        if (style == 6) {
            drawSeekTrack(style, x, x, mid, color, track, sw, amp, 3.dp.toPx(), 26.dp.toPx(), phase, seed)
            // Mango redondo con borde claro (como One UI).
            val r = (if (drag != null) 10.dp else 8.dp).toPx()
            drawCircle(Color.Black.copy(alpha = 0.2f), r + 1.5.dp.toPx(), Offset(x, mid + 1.dp.toPx()))
            drawCircle(Color.White, r, Offset(x, mid)); drawCircle(color, r - 2.5.dp.toPx(), Offset(x, mid))
        } else {
            var beat = -1f; var ages = emptyList<Float>(); var bands: FloatArray? = null
            beatMap?.let { m ->
                val pos = (Engine.smoothProgress() * es.length).toLong()
                val nk = m.kicksBefore(pos, kickBuf)
                ages = (0 until nk).map { (pos - kickBuf[it]) / 1000f }
                val fr = (pos / BeatMap.HOP_MS).toInt()
                beat = maxOf(if (nk > 0) kotlin.math.exp(-ages[0] * 6.5f) else 0f, m.bass[fr.coerceIn(0, m.frames - 1)] * 0.35f)
                for (b in 0 until BeatMap.BANDS) bandBuf[b] = m.band(fr, b)
                bands = bandBuf
            }
            drawSeekTrack(style, x - 6.dp.toPx(), x + 8.dp.toPx(), mid, color, track, sw, amp, 3.dp.toPx(), 26.dp.toPx(), phase, seed, beat, ages, bands)
            val k = if (style == 2) 1f + 0.35f * (if (beat >= 0f) beat else simKick(phase).first) * amp else 1f
            val th = thumbH.toPx() * k
            drawLine(color, Offset(x, mid - th / 2), Offset(x, mid + th / 2), 5.dp.toPx() * (1f + (k - 1f) * 0.6f), StrokeCap.Round)
        }
    }
}

/** Muestra animada de un estilo de barra (Ajustes). */
@Composable
fun SeekStylePreview(style: Int, modifier: Modifier = Modifier) {
    val phase by rememberInfiniteTransition().animateFloat(0f, (2 * PI).toFloat() * 20f, infiniteRepeatable(tween(32_000, easing = LinearEasing), RepeatMode.Restart))
    val c = MaterialTheme.colorScheme.primary; val tr = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.18f)
    Canvas(modifier.fillMaxWidth().height(18.dp)) {
        val x = size.width * 0.62f
        drawSeekTrack(style, x - 4.dp.toPx(), x + 5.dp.toPx(), size.height / 2, c, tr, 3.dp.toPx(), 1f, 2.4.dp.toPx(), 20.dp.toPx(), phase, 5)
    }
}

/** Botón de reproducir que cambia de forma: círculo en pausa, cuadrado redondeado al sonar. */
@Composable
fun MorphPlayButton(playing: Boolean, onClick: () -> Unit, size: Dp = 56.dp, container: Color = MaterialTheme.colorScheme.primary, content: Color = MaterialTheme.colorScheme.onPrimary) {
    val radius by animateDpAsState(if (playing) size * 0.3f else size / 2, spring(dampingRatio = 0.55f, stiffness = 500f))
    val source = remember { MutableInteractionSource() }
    val hover by source.collectIsHoveredAsState()
    val scale by animateFloatAsState(if (hover) 1.06f else 1f, spring(dampingRatio = 0.5f))
    Box(Modifier.scale(scale).size(size).clip(RoundedCornerShape(radius)).background(container).hoverable(source).pointerHoverIcon(Hand).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null, Modifier.size(size * 0.5f), tint = content)
    }
}

/** Botón circular que se ilumina al pasar el ratón. */
@Composable
fun RoundIcon(icon: ImageVector, description: String?, onClick: () -> Unit, modifier: Modifier = Modifier, size: Dp = 40.dp, tint: Color = MaterialTheme.colorScheme.onSurface, active: Boolean = false) {
    val source = remember { MutableInteractionSource() }
    val hover by source.collectIsHoveredAsState()
    val bg by animateColorAsState(if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.2f) else if (hover) tint.copy(alpha = 0.1f) else Color.Transparent)
    Box(modifier.size(size).clip(CircleShape).background(bg).hoverable(source).pointerHoverIcon(Hand).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, description, Modifier.size(size * 0.55f), tint = if (active) MaterialTheme.colorScheme.primary else tint)
    }
}

/** Color estable para cada canción, para las carátulas de relleno. */
fun tintFor(key: String): Color = Color(Accents[(key.hashCode() and 0x7fffffff) % Accents.size])

@Composable
fun rememberArt(url: String?): ImageBitmap? {
    var img by remember(url) { mutableStateOf(url?.let { ArtCache.get(it) }) }
    LaunchedEffect(url) {
        if (url == null || img != null) return@LaunchedEffect
        img = withContext(Dispatchers.IO) { ArtCache.load(url) }
    }
    return img
}

/**
 * Carátulas: se guardan las últimas en memoria (al volver a una lista salen al momento), se reintenta una vez y, si
 * la de YouTube no existe en grande (pasa con «maxresdefault»), se usa la normal.
 */
object ArtCache {
    private val mem = object : java.util.LinkedHashMap<String, ImageBitmap>(64, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, ImageBitmap>?) = size > 160
    }
    fun get(url: String): ImageBitmap? = synchronized(mem) { mem[url] }

    private fun fetch(url: String): ImageBitmap? = runCatching {
        val bytes = if (url.startsWith("file:")) File(URI(url)).readBytes() else (URI(url).toURL().openConnection() as java.net.HttpURLConnection).run {
            // Algunos servidores (Wikimedia) rechazan las peticiones sin un nombre de app.
            setRequestProperty("User-Agent", "ZeroPlayer (https://github.com/Xito-Development/ZeroPlayer)"); connectTimeout = 15_000; readTimeout = 20_000
            instanceFollowRedirects = true
            try { if (responseCode !in 200..299) error("HTTP $responseCode"); inputStream.use { it.readBytes() } } finally { disconnect() }
        }
        org.jetbrains.skia.Image.makeFromEncoded(bytes).toComposeImageBitmap()
    }.getOrNull()

    fun load(url: String): ImageBitmap? {
        get(url)?.let { return it }
        val yt = Regex("""i\.ytimg\.com/vi(?:_webp)?/([\w-]{11})/""").find(url)?.groupValues?.get(1)
        // 1.º la carátula tal cual; si falla: la normal de YouTube (si es de YouTube) o la misma otra vez al rato.
        val tries = if (yt != null) listOf(url, "https://i.ytimg.com/vi/$yt/hqdefault.jpg", "https://i.ytimg.com/vi/$yt/mqdefault.jpg").distinct() else listOf(url, url)
        tries.forEachIndexed { n, u ->
            if (n == 1 && yt == null) Thread.sleep(1200)
            fetch(u)?.let { b -> synchronized(mem) { mem[url] = b }; return b }
        }
        return null
    }
}

@Composable
fun ArtBox(url: String?, key: String, modifier: Modifier, corner: Dp = 12.dp, iconSize: Dp = 22.dp) {
    val img = rememberArt(url)
    val tint = tintFor(key)
    Box(modifier.clip(RoundedCornerShape(corner)).background(Brush.linearGradient(listOf(tint.copy(alpha = 0.95f), tint.copy(alpha = 0.45f)))), contentAlignment = Alignment.Center) {
        if (img != null) Image(img, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Icon(Icons.Rounded.MusicNote, null, Modifier.size(iconSize), tint = Color.White.copy(alpha = 0.9f))
    }
}

/** Miniatura del vídeo o carátula de la canción, con fundido al aparecer; si no tiene, el degradado de color. */
@Composable
fun ItemArt(item: Item?, modifier: Modifier, corner: Dp = 12.dp, iconSize: Dp = 22.dp, url: String? = null) {
    val fromUrl = rememberArt(url)
    val thumb = item?.let { rememberThumb(it) }
    val img = fromUrl ?: thumb
    val tint = tintFor(item?.key ?: "")
    val alpha by animateFloatAsState(if (img != null) 1f else 0f, tween(350))
    Box(modifier.clip(RoundedCornerShape(corner)).background(Brush.linearGradient(listOf(tint.copy(alpha = 0.95f), tint.copy(alpha = 0.45f)))), contentAlignment = Alignment.Center) {
        if (img == null || alpha < 1f) Icon(if (item?.video == true) androidx.compose.material.icons.Icons.Rounded.PlayArrow else Icons.Rounded.MusicNote, null, Modifier.size(iconSize), tint = Color.White.copy(alpha = 0.9f))
        if (img != null) Image(img, null, Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha }, contentScale = ContentScale.Crop)
    }
}

fun formatTime(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0); val h = s / 3600; val m = s % 3600 / 60; val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}

fun formatSize(b: Long): String = when {
    b >= 1L shl 30 -> "%.1f GB".format(b / (1024.0 * 1024 * 1024))
    b >= 1L shl 20 -> "%.0f MB".format(b / (1024.0 * 1024))
    else -> "%.0f KB".format(b / 1024.0)
}

val Label: TextStyle get() = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.6.sp, fontFamily = Inter)

@Composable
fun BoxScope.Scrim(top: Boolean) {
    Box(
        Modifier.fillMaxWidth().height(160.dp).align(if (top) Alignment.TopCenter else Alignment.BottomCenter)
            .background(Brush.verticalGradient(if (top) listOf(Color(0xCC000000), Color.Transparent) else listOf(Color.Transparent, Color(0xDD000000)))),
    )
}

val logoBitmap: ImageBitmap? by lazy {
    runCatching { Engine::class.java.getResourceAsStream("/icon.png")!!.use { org.jetbrains.skia.Image.makeFromEncoded(it.readBytes()).toComposeImageBitmap() } }.getOrNull()
}

/** Animación de “cargando” con la forma de galleta del logo. */
@Composable
fun SpinningCookie(size: Dp = 64.dp, color: Color = MaterialTheme.colorScheme.primary) {
    val rot by rememberInfiniteTransition().animateFloat(0f, 360f, infiniteRepeatable(tween(4000, easing = LinearEasing)))
    Canvas(Modifier.size(size)) {
        val r = this.size.minDimension / 2; val c = center
        val p = Path()
        val n = 9
        for (i in 0..360) {
            val ang = Math.toRadians(i.toDouble() + rot)
            val rr = r * (0.9f + 0.08f * kotlin.math.cos(n * Math.toRadians(i.toDouble())).toFloat())
            val x = c.x + rr * kotlin.math.cos(ang).toFloat(); val y = c.y + rr * kotlin.math.sin(ang).toFloat()
            if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
        }
        p.close(); drawPath(p, color)
    }
}

/**
 * Volumen: barra redondeada con un punto que crece al pasar el ratón. Se puede arrastrar, hacer clic o usar la rueda.
 * Por encima de 100 % (amplificado) la parte extra se pinta en ámbar.
 */
@Composable
fun VolumeSlider(value: Int, onChange: (Int) -> Unit, modifier: Modifier = Modifier, tint: Color = MaterialTheme.colorScheme.onSurface, max: Int = 150) {
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    var dragging by remember { mutableStateOf(false) }
    val big by androidx.compose.animation.core.animateFloatAsState(if (hovered || dragging) 1f else 0f)
    val primary = MaterialTheme.colorScheme.primary
    val current by rememberUpdatedState(value)
    Box(
        modifier.height(26.dp).hoverable(interaction).pointerHoverIcon(Hand)
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val e = awaitPointerEvent()
                        if (e.type == androidx.compose.ui.input.pointer.PointerEventType.Scroll) {
                            val dy = e.changes.firstOrNull()?.scrollDelta?.y ?: 0f
                            onChange((current - (dy * 5).toInt()).coerceIn(0, max)); e.changes.forEach { it.consume() }
                        }
                    }
                }
            }
            .pointerInput(Unit) {
                detectTapGestures { o -> onChange((o.x / size.width * max).toInt().coerceIn(0, max)) }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(onDragStart = { dragging = true }, onDragEnd = { dragging = false }, onDragCancel = { dragging = false }) { change, _ ->
                    change.consume(); onChange((change.position.x / size.width * max).toInt().coerceIn(0, max))
                }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().height(26.dp)) {
            val h = (4 + 2 * big).dp.toPx(); val y = size.height / 2
            val f = value / max.toFloat(); val normal = 100f / max
            drawLine(tint.copy(alpha = 0.22f), Offset(h / 2, y), Offset(size.width - h / 2, y), h, androidx.compose.ui.graphics.StrokeCap.Round)
            val x = h / 2 + (size.width - h) * f
            drawLine(primary, Offset(h / 2, y), Offset(minOf(x, h / 2 + (size.width - h) * normal), y), h, androidx.compose.ui.graphics.StrokeCap.Round)
            if (f > normal) drawLine(Color(0xFFFFB74D), Offset(h / 2 + (size.width - h) * normal, y), Offset(x, y), h, androidx.compose.ui.graphics.StrokeCap.Round)
            drawCircle(tint, (3 + 4 * big).dp.toPx(), Offset(x, y))
        }
    }
}

/**
 * Entrada escalonada: cada tarjeta aparece un poco después que la anterior, subiendo con un fundido.
 * Solo las primeras de la lista (las que se ven al abrir); las demás salen ya colocadas.
 */
fun Modifier.staggerIn(index: Int): Modifier = if (index !in 0..23) this else composed {
    val a = remember { androidx.compose.animation.core.Animatable(0f) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(index * 26L)
        a.animateTo(1f, androidx.compose.animation.core.spring(dampingRatio = 0.82f, stiffness = 240f))
    }
    graphicsLayer {
        val v = a.value
        alpha = v.coerceIn(0f, 1f)
        translationY = (1f - v) * 22.dp.toPx()
        val sc = 0.95f + 0.05f * v
        scaleX = sc; scaleY = sc
    }
}

/** Lo que hay detrás de las barras flotantes (las secciones), para desenfocarlo. */
val LocalHaze = androidx.compose.runtime.compositionLocalOf<dev.chrisbanes.haze.HazeState?> { null }

/** ¿Está activado el estilo Liquid Glass? */
@Composable
fun glassOn(): Boolean = Settings.values.collectAsState().value.liquidGlass && LocalHaze.current != null

/** Cristal líquido: desenfoca lo de detrás, lo tiñe, y añade brillo arriba y un borde que capta la luz. */
@Composable
fun Modifier.liquidGlass(shape: androidx.compose.ui.graphics.Shape, tint: Color = MaterialTheme.colorScheme.surfaceContainerHigh): Modifier {
    val state = LocalHaze.current
    if (!glassOn() || state == null) return this
    val bg = MaterialTheme.colorScheme.background
    val dark = (0.299f * bg.red + 0.587f * bg.green + 0.114f * bg.blue) < 0.5f
    val light = GlassLight.pos.collectAsState()
    var origin = androidx.compose.ui.geometry.Offset.Zero
    var window = androidx.compose.ui.geometry.Size.Zero
    return this.clip(shape)
        .onGloballyPositioned { c -> origin = c.positionInWindow(); window = c.findRootCoordinates().size.let { androidx.compose.ui.geometry.Size(it.width.toFloat(), it.height.toFloat()) } }
        .hazeEffect(state, dev.chrisbanes.haze.HazeStyle(backgroundColor = bg, tint = dev.chrisbanes.haze.HazeTint(tint.copy(alpha = if (dark) 0.42f else 0.55f)), blurRadius = 28.dp, noiseFactor = 0.035f))
        .drawWithContent {
            drawContent()
            glassDetails(shape, dark, light.value, origin, window)
        }
}

/**
 * Filas horizontales (estanterías de YouTube Music…): la rueda normal del ratón las mueve de lado. Cuando la fila
 * llega al final, la rueda vuelve a mover la página hacia abajo.
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
fun Modifier.wheelRow(state: androidx.compose.foundation.lazy.LazyListState, scope: kotlinx.coroutines.CoroutineScope): Modifier =
    this.then(Modifier.onPointerEvent(androidx.compose.ui.input.pointer.PointerEventType.Scroll) { e ->
        val d = e.changes.firstOrNull()?.scrollDelta ?: return@onPointerEvent
        val amount = if (d.x != 0f) d.x else d.y
        if (amount == 0f) return@onPointerEvent
        if ((amount > 0 && !state.canScrollForward) || (amount < 0 && !state.canScrollBackward)) return@onPointerEvent
        scope.launch { state.animateScrollBy(amount * 120f, androidx.compose.animation.core.tween(160)) }
        e.changes.forEach { it.consume() }
    })
