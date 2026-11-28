package dev.xito.player.desktop

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

// Igual que en la app de Android (UpdateSheet.kt).

/** Forma de galleta (Material You) girada [rot] radianes. */
private fun cookiePath(w: Float, h: Float, rot: Float, points: Int = 10, depth: Float = 0.07f) = Path().apply {
    val cx = w / 2; val cy = h / 2
    val base = minOf(cx, cy) / (1f + depth)
    for (i in 0..180) {
        val t = i / 180f * 2 * PI.toFloat()
        val r = base * (1f + depth * cos(points * t))
        val x = cx + r * cos(t + rot); val y = cy + r * sin(t + rot)
        if (i == 0) moveTo(x, y) else lineTo(x, y)
    }
    close()
}

/** Galleta que se llena de líquido: dos olas desfasadas, burbujas que suben y la forma girando despacio. */
@Composable
fun LiquidCookie(level: Float, moving: Boolean, modifier: Modifier = Modifier) {
    val inf = rememberInfiniteTransition(label = "liquid")
    val phase by inf.animateFloat(0f, (2 * PI).toFloat(), infiniteRepeatable(tween(1800, easing = LinearEasing)), label = "ph")
    val spin by inf.animateFloat(0f, (2 * PI).toFloat(), infiniteRepeatable(tween(16000, easing = LinearEasing)), label = "spin")
    val rise by inf.animateFloat(0f, 1f, infiniteRepeatable(tween(2600, easing = LinearEasing)), label = "rise")
    val amp by animateFloatAsState(if (moving) 1f else 0.25f, tween(600), label = "amp")
    val bg = MaterialTheme.colorScheme.primaryContainer
    val front = MaterialTheme.colorScheme.primary
    val back = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.55f)
    val bubble = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.35f)
    Canvas(modifier) {
        val w = size.width; val h = size.height
        val clip = cookiePath(w, h, spin)
        clipPath(clip) {
            drawRect(bg)
            val lv = level.coerceIn(0f, 1f)
            if (lv > 0.001f) {
                // Las olas se calman cerca de vacío y de lleno
                val a = 7.dp.toPx() * amp * (if (lv > 0.97f) (1f - lv) / 0.03f else 1f).coerceIn(0f, 1f)
                val top = h * (1f - lv) + (if (lv < 0.999f) a else 0f)
                fun wave(ph: Float, k: Float, amp: Float) = Path().apply {
                    moveTo(0f, h)
                    lineTo(0f, top)
                    val steps = 48
                    for (i in 0..steps) {
                        val x = w * i / steps
                        lineTo(x, top + amp * sin(x / w * k * 2 * PI.toFloat() + ph))
                    }
                    lineTo(w, h); close()
                }
                drawPath(wave(-phase * 1.3f + 1.7f, 1.4f, a * 0.8f), back)
                drawPath(wave(phase, 1.1f, a), front)
                // Burbujas
                if (moving) for (i in 0 until 6) {
                    val t = (rise + i / 6f) % 1f
                    val bx = w * (0.18f + 0.64f * ((i * 0.37f) % 1f)) + 5.dp.toPx() * sin(t * 9f + i)
                    val by = h - (h - top) * t
                    if (by > top + 4.dp.toPx()) drawCircle(bubble, (2.5f + (i % 3)).dp.toPx() * (1f - t * 0.4f), Offset(bx, by))
                }
            }
        }
    }
}

