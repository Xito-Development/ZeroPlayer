package dev.xito.player.desktop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.MutableStateFlow

/** Dónde está el ratón en la ventana (0…1): el reflejo del cristal se acerca a él, como una luz que lo sigue. */
object GlassLight {
    val pos = MutableStateFlow(Offset(0.3f, 0f))
}

/**
 * Detalles del cristal (igual que en Android): luz de arriba, reflejo que sigue al ratón, grosor (sombra abajo y
 * línea de luz refractada), borde doble que capta la luz y una pizca de dispersión de color en el canto.
 */
fun ContentDrawScope.glassDetails(shape: Shape, dark: Boolean, light: Offset, origin: Offset = Offset.Zero, window: Size = Size.Zero) {
    val w = size.width
    val h = size.height
    drawRect(Brush.verticalGradient(listOf(Color.White.copy(alpha = if (dark) 0.09f else 0.2f), Color.Transparent), endY = h * 0.55f))
    // Reflejo: hacia donde está el ratón (si no se sabe la posición de la pieza, solo un poco).
    val lx = if (window.width > 0f) ((light.x * window.width - origin.x) / w).coerceIn(-0.2f, 1.2f) else 0.25f + 0.3f * (light.x - 0.5f)
    val glint = Offset(w * lx, h * 0.05f)
    drawRect(Brush.radialGradient(listOf(Color.White.copy(alpha = if (dark) 0.12f else 0.2f), Color.Transparent), center = glint, radius = (minOf(w, h * 3.2f) * 0.55f).coerceAtLeast(1f)))
    drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = if (dark) 0.10f else 0.04f)), startY = h * 0.55f, endY = h))
    drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.White.copy(alpha = if (dark) 0.07f else 0.12f)), startY = h * 0.86f, endY = h))
    val outline = shape.createOutline(size, layoutDirection, this)
    val tx = (lx - 0.5f).coerceIn(-1f, 1f)
    drawOutline(outline, Brush.linearGradient(listOf(Color.White.copy(alpha = 0.58f), Color.White.copy(alpha = 0.05f), Color.White.copy(alpha = 0.24f)),
        start = Offset(w * (0.10f + 0.35f * tx), 0f), end = Offset(w * (0.90f - 0.35f * tx), h)), style = Stroke(1.2.dp.toPx()))
    drawOutline(outline, Brush.sweepGradient(listOf(Color(0x1A7FD8FF), Color(0x14FF7FD1), Color(0x14FFE07F), Color(0x1A7FD8FF)), center = Offset(w / 2, h / 2)), style = Stroke(2.2.dp.toPx()))
    val inset = 2.dp.toPx()
    if (w > inset * 4 && h > inset * 4) translate(inset, inset) {
        drawOutline(shape.createOutline(Size(w - inset * 2, h - inset * 2), layoutDirection, this), Color.White.copy(alpha = if (dark) 0.07f else 0.14f), style = Stroke(0.7.dp.toPx()))
    }
}

/** Cristal sin desenfoque para encima de la carátula (paneles de la cola y la letra, botoneras). */
@Composable
fun Modifier.glassSurface(shape: Shape, fallback: Color = Color(0x22FFFFFF)): Modifier {
    val on = Settings.values.collectAsState().value.liquidGlass
    if (!on) return this.clip(shape).drawWithContent { drawRect(fallback); drawContent() }
    val light = GlassLight.pos.collectAsState()
    return this.clip(shape).drawWithContent {
        drawRect(Color.White.copy(alpha = 0.08f))
        drawContent()
        glassDetails(shape, true, light.value)
    }
}
