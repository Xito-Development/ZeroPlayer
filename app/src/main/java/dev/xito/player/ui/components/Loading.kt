package dev.xito.player.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloat
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.CornerRounding
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import androidx.graphics.shapes.circle
import androidx.graphics.shapes.star
import androidx.graphics.shapes.toPath

/** Formas por las que va pasando el indicador de carga, como el de Material 3 Expressive (Pixel). */
private val LoaderShapes: List<RoundedPolygon> by lazy {
    listOf(
        RoundedPolygon.star(10, radius = 1f, innerRadius = 0.78f, rounding = CornerRounding(0.22f)),        // estallido suave
        RoundedPolygon.star(9, radius = 1f, innerRadius = 0.84f, rounding = CornerRounding(0.28f)),         // galleta de 9
        RoundedPolygon(5, radius = 1f, rounding = CornerRounding(0.32f)),                                   // pentágono
        RoundedPolygon.star(2, radius = 1f, innerRadius = 0.62f, rounding = CornerRounding(0.62f)),         // píldora
        RoundedPolygon.star(8, radius = 1f, innerRadius = 0.86f, rounding = CornerRounding(0.16f)),         // sol
        RoundedPolygon.star(4, radius = 1f, innerRadius = 0.62f, rounding = CornerRounding(0.42f)),         // galleta de 4
        RoundedPolygon.circle(8, radius = 0.92f),                                                           // óvalo
    )
}
private val LoaderMorphs: List<Morph> by lazy { LoaderShapes.indices.map { Morph(LoaderShapes[it], LoaderShapes[(it + 1) % LoaderShapes.size]) } }

/**
 * Indicador de carga expresivo: la forma cambia (estrella, galleta, pentágono, píldora…) con un rebote suave,
 * mientras todo gira sin parar y “respira” en cada cambio. Con [contained] va dentro de un círculo, como en Pixel Music.
 */
@Composable
fun ExpressiveLoader(
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    contained: Boolean = true,
    color: Color = if (contained) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.primary,
    container: Color = MaterialTheme.colorScheme.primaryContainer,
    progress: (() -> Float)? = null,
) {
    val step = remember { Animatable(0f) }
    val pulse = remember { Animatable(1f) }
    LaunchedEffect(progress == null) {
        if (progress != null) return@LaunchedEffect
        while (true) {
            val target = kotlin.math.floor(step.value) + 1f
            launch { pulse.animateTo(1.12f, tween(160)); pulse.animateTo(1f, spring(dampingRatio = 0.35f, stiffness = 260f)) }
            step.animateTo(target, spring(dampingRatio = 0.55f, stiffness = 320f))
            kotlinx.coroutines.delay(120)
        }
    }
    // Giro continuo, independiente de los cambios de forma (así nunca parece que se para).
    val spin by androidx.compose.animation.core.rememberInfiniteTransition(label = "spin").animateFloat(
        0f, 360f, androidx.compose.animation.core.infiniteRepeatable(tween(2600, easing = androidx.compose.animation.core.LinearEasing)), label = "spin",
    )
    val path = remember { android.graphics.Path() }
    Box(
        modifier.size(size).then(if (contained) Modifier.clip(CircleShape).background(container) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(size * if (contained) 0.68f else 1f)) {
            val v = progress?.invoke()?.let { it * 1.6f } ?: step.value
            val idx = ((kotlin.math.floor(v).toInt() % LoaderMorphs.size) + LoaderMorphs.size) % LoaderMorphs.size
            val frac = (v - kotlin.math.floor(v)).coerceIn(0f, 1f)
            path.rewind()
            LoaderMorphs[idx].toPath(frac, path)
            val r = this.size.minDimension / 2 * (if (progress == null) pulse.value else 1f)
            val angle = if (progress == null) spin + v * 90f else v * 140f
            translate(center.x, center.y) {
                rotate(angle, pivot = androidx.compose.ui.geometry.Offset.Zero) {
                    scale(r, r, pivot = androidx.compose.ui.geometry.Offset.Zero) { drawPath(path.asComposePath(), color) }
                }
            }
        }
    }
}

/**
 * Indicador de deslizar para actualizar (como Pixel / Morphe): mientras tiras, una forma de “estallido suave”
 * crece y gira según lo que deslizas; al soltar, pasa sin cortes a ir cambiando de forma
 * (galleta, pentágono, píldora…) con rebote, igual que el indicador de carga.
 */
@Composable
fun RefreshMorph(pull: () -> Float, refreshing: Boolean, modifier: Modifier = Modifier, size: Dp = 32.dp, color: Color = MaterialTheme.colorScheme.onPrimaryContainer) {
    val step = remember { Animatable(0f) }
    val spin = remember { Animatable(0f) }
    val pulse = remember { Animatable(1f) }
    LaunchedEffect(refreshing) {
        if (!refreshing) {
            // Al esconderse vuelve a la forma de estallido para el siguiente tirón.
            spin.snapTo(0f); step.snapTo(0f)
            return@LaunchedEffect
        }
        launch { while (true) spin.animateTo(spin.value + 360f, tween(2600, easing = androidx.compose.animation.core.LinearEasing)) }
        launch { pulse.animateTo(1.15f, tween(120)); pulse.animateTo(1f, spring(dampingRatio = 0.35f, stiffness = 300f)) }
        kotlinx.coroutines.delay(180)
        while (true) {
            val target = kotlin.math.floor(step.value) + 1f
            launch { pulse.animateTo(1.12f, tween(160)); pulse.animateTo(1f, spring(dampingRatio = 0.35f, stiffness = 260f)) }
            step.animateTo(target, spring(dampingRatio = 0.55f, stiffness = 320f))
            kotlinx.coroutines.delay(120)
        }
    }
    val path = remember { android.graphics.Path() }
    Canvas(modifier.size(size)) {
        val f = pull().coerceIn(0f, 1.8f)
        val armed = if (refreshing) 1f else f.coerceIn(0f, 1f)
        val v = step.value
        val idx = ((kotlin.math.floor(v).toInt() % LoaderMorphs.size) + LoaderMorphs.size) % LoaderMorphs.size
        path.rewind()
        LoaderMorphs[idx].toPath((v - kotlin.math.floor(v)).coerceIn(0f, 1f), path)
        // Crece al tirar; al pasar el punto de soltar, un poquito más (“listo para soltar”).
        val over = if (!refreshing && f > 1f) 1f + (f - 1f) * 0.15f else 1f
        val r = this.size.minDimension / 2 * (0.45f + 0.55f * armed) * over * pulse.value
        // Gira con el dedo (¾ de vuelta hasta el punto de soltar) y luego sigue girando solo.
        val angle = f * 270f + spin.value + v * 90f
        translate(center.x, center.y) {
            rotate(angle, pivot = androidx.compose.ui.geometry.Offset.Zero) {
                scale(r, r, pivot = androidx.compose.ui.geometry.Offset.Zero) { drawPath(path.asComposePath(), color.copy(alpha = 0.4f + 0.6f * armed)) }
            }
        }
    }
}

/** Deslizar hacia abajo para actualizar: la forma gira mientras tiras y al soltar va cambiando de forma. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExpressiveRefresh(refreshing: Boolean, onRefresh: () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val state = rememberPullToRefreshState()
    PullToRefreshBox(
        isRefreshing = refreshing, onRefresh = onRefresh, modifier = modifier, state = state,
        indicator = {
            PullToRefreshDefaults.IndicatorBox(
                state = state, isRefreshing = refreshing, modifier = Modifier.align(Alignment.TopCenter),
                containerColor = MaterialTheme.colorScheme.primaryContainer, elevation = 4.dp,
            ) {
                RefreshMorph({ state.distanceFraction }, refreshing)
            }
        },
        content = { content() },
    )
}
