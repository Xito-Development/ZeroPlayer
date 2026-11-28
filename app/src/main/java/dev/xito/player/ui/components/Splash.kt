package dev.xito.player.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Color de fondo de la animación de arranque (el mismo que la pantalla de inicio del sistema). */
val SplashBackground = Color(0xFF070B09)

/**
 * Animación de arranque: el cuadrado verde del logo brota con rebote, la galleta blanca entra girando
 * y pasa de círculo a galleta, aparece el botón de play, salen ondas de sonido, el nombre sube letra a letra
 * con un brillo que lo recorre y debajo baila un ecualizador. Al final las barras se juntan en un punto
 * y se abre un círculo desde el centro que descubre la app.
 */
@Composable
fun SplashAnimation(onDone: () -> Unit) {
    val squircle = remember { Animatable(0f) }
    val tilt = remember { Animatable(-35f) }
    val cookie = remember { Animatable(0f) }
    val morph = remember { Animatable(0f) }
    val spin = remember { Animatable(120f) }
    val play = remember { Animatable(0f) }
    val rings = remember { Animatable(0f) }
    val letters = remember { Animatable(0f) }
    val eq = remember { Animatable(0f) }
    val shine = remember { Animatable(0f) }
    val collapse = remember { Animatable(0f) }
    val reveal = remember { Animatable(0f) }
    val phase by rememberInfiniteTransition(label = "fase").animateFloat(0f, (2 * PI).toFloat(), infiniteRepeatable(tween(1100, easing = LinearEasing)), label = "fase")
    val done by rememberUpdatedState(onDone)
    LaunchedEffect(Unit) {
        coroutineScope {
            launch { squircle.animateTo(1f, spring(0.48f, 260f)) }
            launch { tilt.animateTo(0f, spring(0.55f, 180f)) }
            launch { delay(170); cookie.animateTo(1f, spring(0.5f, 300f)) }
            launch { delay(170); spin.animateTo(0f, tween(900, easing = FastOutSlowInEasing)) }
            launch { delay(300); morph.animateTo(1f, tween(650, easing = FastOutSlowInEasing)) }
            launch { delay(480); play.animateTo(1f, spring(0.38f, 420f)) }
            launch { delay(520); rings.animateTo(1f, tween(1250, easing = LinearOutSlowInEasing)) }
            launch { delay(600); letters.animateTo(1f, tween(700, easing = FastOutSlowInEasing)) }
            launch { delay(700); eq.animateTo(1f, tween(650, easing = FastOutSlowInEasing)) }
            launch { delay(1050); shine.animateTo(1f, tween(650, easing = LinearEasing)) }
        }
        delay(120)
        collapse.animateTo(1f, tween(260, easing = FastOutSlowInEasing))
        reveal.animateTo(1f, tween(620, easing = FastOutSlowInEasing))
        done()
    }
    val name = "ZeroPlayer"
    val style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold, color = Color.White, letterSpacing = (-0.5).sp)
    Box(
        Modifier.fillMaxSize()
            .pointerInput(Unit) { detectTapGestures { } }
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawRect(SplashBackground)
                // Halo verde de fondo que respira con el logo.
                drawCircle(Brush.radialGradient(listOf(Color(0x5519C37D), Color.Transparent), center, size.minDimension * 0.7f), size.minDimension * 0.7f * squircle.value.coerceIn(0f, 1.2f))
                drawContent()
                if (reveal.value > 0f) drawCircle(Color.Black, size.maxDimension * reveal.value, center, blendMode = BlendMode.Clear)
            },
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.graphicsLayer {
            val s = 1f + reveal.value * 0.5f; scaleX = s; scaleY = s; alpha = 1f - reveal.value
        }) {
            Canvas(Modifier.size(150.dp)) {
                val w = size.width; val c = center
                // Ondas de sonido que salen del logo.
                for (k in 0 until 3) {
                    val p = ((rings.value * 1.6f) - k * 0.28f).coerceIn(0f, 1f)
                    if (p in 0.001f..0.999f) drawCircle(Color(0xFF2FEFA6).copy(alpha = (1f - p) * 0.55f), w * (0.42f + p * 0.9f), c, style = Stroke(w * 0.018f * (1f - p) + 1f))
                }
                // Cuadrado redondeado con degradado.
                val q = squircle.value
                rotate(tilt.value, c) {
                    scale(q, q, c) {
                        val side = w * 0.667f; val tl = Offset(c.x - side / 2, c.y - side / 2)
                        drawRoundRect(Brush.linearGradient(listOf(Color(0xFF2FEFA6), Color(0xFF07805B)), tl, tl + Offset(side, side)), tl, Size(side, side), CornerRadius(side * 0.347f))
                    }
                }
                // Galleta blanca: empieza como círculo y se convierte en galleta de 9 puntas mientras gira.
                val r = w * 0.215f * cookie.value
                if (r > 0f) {
                    val path = Path()
                    val depth = 0.075f * morph.value
                    for (i in 0..180) {
                        val a = i / 180f * 2 * PI.toFloat()
                        val rr = r * (1f + depth * cos(9 * a))
                        val ang = a + Math.toRadians(spin.value.toDouble()).toFloat()
                        val x = c.x + rr * cos(ang); val y = c.y + rr * sin(ang)
                        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    path.close()
                    drawPath(path, Color.White)
                }
                // Botón de play.
                val pl = play.value
                if (pl > 0f) scale(pl, pl, c) {
                    val tri = Path().apply {
                        moveTo(c.x - w * 0.046f, c.y - w * 0.088f); lineTo(c.x + w * 0.098f, c.y); lineTo(c.x - w * 0.046f, c.y + w * 0.088f); close()
                    }
                    drawPath(tri, Color(0xFF08835E))
                    drawPath(tri, Color(0xFF08835E), style = Stroke(w * 0.037f, join = StrokeJoin.Round))
                }
            }
            Spacer(Modifier.height(18.dp))
            // Nombre letra a letra; al final lo cruza un brillo.
            Row(Modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
                drawContent()
                val sh = shine.value
                if (sh in 0.001f..0.999f) {
                    val x = -size.width * 0.4f + size.width * 1.8f * sh
                    drawRect(Brush.linearGradient(listOf(Color.Transparent, Color(0xCC2FEFA6), Color.Transparent), Offset(x - 40.dp.toPx(), 0f), Offset(x + 40.dp.toPx(), size.height)), blendMode = BlendMode.SrcAtop)
                }
            }) {
                name.forEachIndexed { i, ch ->
                    val p = ((letters.value * (name.length + 4) - i) / 4f).coerceIn(0f, 1f)
                    Text(ch.toString(), style = style, modifier = Modifier.graphicsLayer { translationY = (1f - p) * 26.dp.toPx(); alpha = p })
                }
            }
            Spacer(Modifier.height(14.dp))
            // Ecualizador: las barras brotan una a una, bailan y al final se juntan en un punto.
            val bars = remember { listOf(Color(0xFF07805B), Color(0xFF12A673), Color(0xFF2FEFA6), Color(0xFFB8FFE0), Color(0xFF2FEFA6), Color(0xFF12A673), Color(0xFF07805B)) }
            val freq = remember { intArrayOf(2, 3, 1, 2, 3, 1, 2) }
            Canvas(Modifier.size(104.dp, 30.dp)) {
                val n = bars.size
                val bw = 6.dp.toPx()
                val step = (size.width - bw) / (n - 1)
                val cx = size.width / 2; val mid = size.height / 2
                val col = collapse.value
                for (i in 0 until n) {
                    val appear = ((eq.value * (n + 3) - i) / 3f).coerceIn(0f, 1f)
                    if (appear <= 0f) continue
                    // Rebote al aparecer
                    val pop = if (appear < 1f) sin(appear * PI.toFloat() * 0.5f) * (1f + 0.25f * sin(appear * PI.toFloat())) else 1f
                    val level = 0.28f + 0.72f * kotlin.math.abs(sin(phase * freq[i] + i * 1.3f))
                    val h = (bw + (size.height - bw) * level * pop) * (1f - col) + bw * col
                    val x0 = i * step + bw / 2
                    val x = cx + (x0 - cx) * (1f - col)
                    drawLine(bars[i].copy(alpha = appear), Offset(x, mid - (h - bw) / 2), Offset(x, mid + (h - bw) / 2), bw, StrokeCap.Round)
                }
            }
        }
    }
}
