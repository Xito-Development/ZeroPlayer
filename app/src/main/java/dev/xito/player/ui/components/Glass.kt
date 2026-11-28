package dev.xito.player.ui.components

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import dev.xito.player.data.Prefs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.math.abs

/** Lo que hay detrás de las barras flotantes (las pantallas), para desenfocarlo. */
val LocalHaze = compositionLocalOf<HazeState?> { null }

/** ¿Está activado el estilo Liquid Glass? */
@Composable
fun glassOn(): Boolean {
    val s by Prefs.settings.collectAsState()
    return s.liquidGlass && LocalHaze.current != null
}

/**
 * Hacia dónde cae la luz sobre el cristal. Al inclinar el móvil el reflejo se desplaza un poco, como en el
 * "Liquid Glass" de iOS. Usa el sensor de gravedad (gasta casi nada) y solo mientras la app está en pantalla.
 */
object GlassLight {
    /** -1…1 en cada eje (0,0 = móvil en la mano, de frente). */
    val tilt = MutableStateFlow(Offset.Zero)
    private var users = 0
    private var manager: SensorManager? = null
    private val listener = object : SensorEventListener {
        private var x = 0f
        private var y = 0f
        override fun onSensorChanged(e: SensorEvent) {
            // Gravedad: x positivo = inclinado a la izquierda; y ≈ 9.8 en vertical. Lo normal es sujetarlo algo tumbado.
            val gx = (-e.values[0] / 6f).coerceIn(-1f, 1f)
            val gy = ((e.values[1] - 6.5f) / 4f).coerceIn(-1f, 1f)
            x += (gx - x) * 0.18f
            y += (gy - y) * 0.18f
            val old = tilt.value
            if (abs(old.x - x) > 0.01f || abs(old.y - y) > 0.01f) tilt.value = Offset(x, y)
        }
        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
    }

    fun acquire(context: Context) {
        if (users++ > 0) return
        val sm = context.applicationContext.getSystemService(SensorManager::class.java) ?: return
        val sensor = sm.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
        manager = sm
        sm.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
    }

    fun release() {
        if (users == 0) return
        if (--users == 0) { manager?.unregisterListener(listener); manager = null; tilt.value = Offset.Zero }
    }
}

/** La luz actual (se lee al dibujar, así moverla no recompone nada). */
@Composable
private fun glassLight(): State<Offset> {
    val context = LocalContext.current
    val s by Prefs.settings.collectAsState()
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val on = s.liquidGlass && s.glassTilt
    DisposableEffect(owner, on) {
        if (!on) return@DisposableEffect onDispose { }
        var held = false
        val obs = LifecycleEventObserver { _, ev ->
            when (ev) {
                Lifecycle.Event.ON_RESUME -> if (!held) { held = true; GlassLight.acquire(context) }
                Lifecycle.Event.ON_PAUSE -> if (held) { held = false; GlassLight.release() }
                else -> {}
            }
        }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs); if (held) GlassLight.release() }
    }
    return GlassLight.tilt.collectAsState()
}

/**
 * Los detalles que hacen que parezca cristal de verdad:
 *  - brillo de arriba (la luz que cae) y un reflejo suave que se mueve con la inclinación;
 *  - grosor: un poco de sombra abajo y una línea de luz refractada en el borde inferior;
 *  - borde doble: el exterior capta la luz (más claro del lado de la luz) y uno interior muy fino;
 *  - una pizca de dispersión de color en el borde (como un prisma).
 */
private fun ContentDrawScope.glassDetails(shape: Shape, dark: Boolean, fade: Float, light: Offset) {
    if (fade <= 0.01f) return
    val w = size.width
    val h = size.height
    // Luz de arriba.
    drawRect(Brush.verticalGradient(listOf(Color.White.copy(alpha = (if (dark) 0.10f else 0.20f) * fade), Color.Transparent), endY = h * 0.55f))
    // Reflejo (mancha de luz) que sigue la inclinación.
    val glint = Offset(w * (0.24f + 0.22f * light.x), h * (0.05f + 0.18f * light.y))
    val r = (minOf(w, h * 3.2f) * 0.55f).coerceAtLeast(1f)
    drawRect(Brush.radialGradient(listOf(Color.White.copy(alpha = (if (dark) 0.13f else 0.20f) * fade), Color.Transparent), center = glint, radius = r))
    // Grosor: abajo algo más oscuro y una línea de luz que atraviesa el cristal.
    drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = (if (dark) 0.10f else 0.04f) * fade)), startY = h * 0.55f, endY = h))
    drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.White.copy(alpha = (if (dark) 0.07f else 0.12f) * fade)), startY = h * 0.86f, endY = h))
    // Borde exterior: el lado de la luz más claro.
    val outline = shape.createOutline(size, layoutDirection, this)
    val tx = light.x.coerceIn(-1f, 1f)
    drawOutline(
        outline,
        Brush.linearGradient(
            listOf(Color.White.copy(alpha = 0.60f * fade), Color.White.copy(alpha = 0.05f * fade), Color.White.copy(alpha = 0.26f * fade)),
            start = Offset(w * (0.10f + 0.35f * tx), 0f), end = Offset(w * (0.90f - 0.35f * tx), h),
        ),
        style = Stroke(1.2.dp.toPx()),
    )
    // Dispersión: un velo de colores muy suave en el borde.
    drawOutline(
        outline,
        Brush.sweepGradient(listOf(Color(0x1A7FD8FF), Color(0x14FF7FD1), Color(0x14FFE07F), Color(0x1A7FD8FF)), center = Offset(w / 2, h / 2)),
        style = Stroke(2.2.dp.toPx()),
        alpha = fade,
    )
    // Borde interior fino (el canto del cristal).
    val inset = 2.dp.toPx()
    if (w > inset * 4 && h > inset * 4) {
        translate(inset, inset) {
            drawOutline(
                shape.createOutline(Size(w - inset * 2, h - inset * 2), layoutDirection, this),
                Color.White.copy(alpha = (if (dark) 0.07f else 0.14f) * fade),
                style = Stroke(0.7.dp.toPx()),
            )
        }
    }
}

/**
 * Cristal líquido: desenfoca lo que hay detrás, lo tiñe un poco con [tint], y añade los brillos y bordes del
 * cristal (ver [glassDetails]). Sin el ajuste activado no hace nada.
 * [opacity] permite ir haciéndolo opaco (por ejemplo, el reproductor al abrirse).
 */
@Composable
fun Modifier.liquidGlass(shape: Shape, tint: Color = MaterialTheme.colorScheme.surfaceContainer, opacity: Float = 0f): Modifier {
    val state = LocalHaze.current
    if (!glassOn() || state == null) return this
    val dark = MaterialTheme.colorScheme.background.luminanceLow()
    val bg = MaterialTheme.colorScheme.background
    val light = glassLight()
    val base = if (dark) 0.40f else 0.52f
    return this
        .clip(shape)
        .hazeEffect(
            state,
            HazeStyle(
                backgroundColor = bg,
                tint = HazeTint(tint.copy(alpha = base + (1f - base) * opacity.coerceIn(0f, 1f))),
                blurRadius = 28.dp,
                noiseFactor = 0.035f,
                fallbackTint = HazeTint(tint.copy(alpha = 0.92f)),
            ),
        )
        .drawWithContent {
            drawContent()
            glassDetails(shape, dark, 1f - opacity.coerceIn(0f, 1f), light.value)
        }
}

/**
 * Cristal sin desenfoque, para poner encima de fondos de color o de la carátula (botoneras, tarjetas…):
 * un velo translúcido con los mismos brillos y bordes. Sin Liquid Glass, un fondo normal de [fallback].
 */
@Composable
fun Modifier.glassSurface(shape: Shape, fallback: Color = MaterialTheme.colorScheme.surfaceContainer, tint: Color = Color.White): Modifier {
    val s by Prefs.settings.collectAsState()
    if (!s.liquidGlass) return this.clip(shape).then(Modifier.drawWithContent { drawRect(fallback); drawContent() })
    val dark = MaterialTheme.colorScheme.background.luminanceLow()
    val light = glassLight()
    return this
        .clip(shape)
        .drawWithContent {
            drawRect(tint.copy(alpha = if (dark) 0.09f else 0.38f))
            drawContent()
            glassDetails(shape, dark, 1f, light.value)
        }
}

/** Al pulsar, el cristal se hunde un poco y rebota, como si fuera blando. */
@Composable
fun Modifier.glassPress(interaction: InteractionSource): Modifier {
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.93f else 1f, spring(dampingRatio = 0.42f, stiffness = 520f), label = "glassPress")
    return this.graphicsLayer { scaleX = scale; scaleY = scale }
}

private fun Color.luminanceLow(): Boolean = (0.299f * red + 0.587f * green + 0.114f * blue) < 0.5f
