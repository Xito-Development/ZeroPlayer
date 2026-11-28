package dev.xito.player.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Swipe
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Waves
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import dev.xito.player.R
import dev.xito.player.data.I18n
import dev.xito.player.data.Prefs
import dev.xito.player.ui.components.ConnectedButtons
import dev.xito.player.ui.components.ExpressiveButton
import dev.xito.player.ui.components.Gap
import dev.xito.player.ui.components.scallopShape
import dev.xito.player.ui.theme.SeedColors
import kotlinx.coroutines.launch
import kotlin.math.absoluteValue

/** Tutorial de bienvenida: idioma, gestos, funciones de música y estilo. Al terminar pide los permisos. */
@Composable
fun Onboarding(onDone: () -> Unit) {
    val pager = rememberPagerState { 4 }
    val scope = rememberCoroutineScope()
    val last = pager.currentPage == 3
    val spin by rememberInfiniteTransition(label = "ob").animateFloat(0f, 360f, infiniteRepeatable(tween(30000, easing = LinearEasing)), label = "spin")
    val cookie = remember { scallopShape(9, 0.08f) }
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        // Galleta gigante de fondo que gira y se desplaza con las páginas.
        val offset = pager.currentPage + pager.currentPageOffsetFraction
        Box(
            Modifier.size(520.dp).align(Alignment.TopCenter)
                .graphicsLayer { translationX = (offset - 1.5f) * -160f; translationY = -180f; rotationZ = spin + offset * 40f }
                .clip(cookie).background(Brush.linearGradient(listOf(MaterialTheme.colorScheme.primary.copy(alpha = 0.35f), MaterialTheme.colorScheme.tertiary.copy(alpha = 0.2f)))),
        )
        Column(Modifier.fillMaxSize().systemBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.End) {
                if (!last) TextButton(onDone) { Text(I18n.L("Saltar")) }
            }
            HorizontalPager(pager, Modifier.weight(1f)) { page ->
                val pageOffset = ((pager.currentPage - page) + pager.currentPageOffsetFraction).absoluteValue.coerceIn(0f, 1f)
                Column(
                    Modifier.fillMaxSize().graphicsLayer { alpha = lerp(1f, 0.2f, pageOffset); scaleX = lerp(1f, 0.88f, pageOffset); scaleY = scaleX }.padding(horizontal = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                ) {
                    when (page) {
                        0 -> Welcome()
                        1 -> FeaturePage(I18n.L("Vídeo a tu manera"), I18n.L("Todo con gestos, configurable en Ajustes."), listOf(
                            Icons.Rounded.TouchApp to I18n.L("Doble toque a los lados para saltar"),
                            Icons.Rounded.Swipe to I18n.L("Desliza para brillo, volumen y avanzar"),
                            Icons.Rounded.FastForward to I18n.L("Mantén pulsado para ir más rápido"),
                            Icons.Rounded.SkipNext to I18n.L("Salta intros y pasa al siguiente capítulo"),
                            Icons.Rounded.Mic to I18n.L("Manos libres: «{0}, pausa»", if (I18n.code == "es") I18n.L("Cero") else I18n.L("Zero")),
                        ))
                        2 -> FeaturePage(I18n.L("Tu música, mejor"), I18n.L("Letras, ecualizador y fundido entre canciones."), listOf(
                            Icons.Rounded.Lyrics to I18n.L("Letras sincronizadas y traducidas"),
                            Icons.Rounded.Waves to I18n.L("Fundido suave entre canciones"),
                            Icons.Rounded.GraphicEq to I18n.L("Ecualizador y analizador de espectro"),
                            Icons.Rounded.Palette to I18n.L("Colores tomados de cada carátula"),
                        ))
                        else -> StylePage()
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(24.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f)) {
                    repeat(4) { i ->
                        val active = pager.currentPage == i
                        val w by animateDpAsState(if (active) 28.dp else 10.dp, spring(0.6f, 400f), label = "dot")
                        val c by animateColorAsState(if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest, label = "dotc")
                        Box(Modifier.height(10.dp).width(w).clip(CircleShape).background(c))
                    }
                }
                val width by animateDpAsState(if (last) 168.dp else 64.dp, spring(0.65f, 380f), label = "next")
                ExpressiveButton(
                    { if (last) onDone() else scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } },
                    Modifier.height(64.dp).width(width), container = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary,
                ) {
                    if (last) Row(verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Rounded.Check, null); Text("  " + I18n.L("Empezar"), style = MaterialTheme.typography.titleMedium) }
                    else Icon(Icons.AutoMirrored.Rounded.ArrowForward, I18n.L("Siguiente"))
                }
            }
        }
    }
}

}

@Composable
private fun Welcome() {
    val context = LocalContext.current
    val pop by rememberInfiniteTransition(label = "logo").animateFloat(0.96f, 1.04f, infiniteRepeatable(tween(1400), androidx.compose.animation.core.RepeatMode.Reverse), label = "pop")
    Image(painterResource(R.drawable.ic_logo), null, Modifier.size(150.dp).graphicsLayer { scaleX = pop; scaleY = pop })
    Gap(28.dp)
    Text(I18n.L("Bienvenido a ZeroPlayer"), style = MaterialTheme.typography.displaySmall, textAlign = TextAlign.Center)
    Gap(10.dp)
    Text(I18n.L("Vídeo y música con el motor de VLC y un diseño que se adapta a ti."), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    Gap(28.dp)
    Text(I18n.L("Idioma"), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
    Gap(8.dp)
    val saved = remember { I18n.saved(context) }
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        I18n.languages.forEachIndexed { i, (_, name) ->
            FilterChip(selected = saved == i, onClick = { if (saved != i) I18n.change(context, i) }, label = { Text(if (i == 0) I18n.L("Automático") else name) })
        }
    }
}

@Composable
private fun FeaturePage(title: String, subtitle: String, items: List<Pair<ImageVector, String>>) {
    Text(title, style = MaterialTheme.typography.displaySmall, textAlign = TextAlign.Center)
    Gap(8.dp)
    Text(subtitle, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    Gap(28.dp)
    items.forEachIndexed { i, (icon, text) ->
        val enter = remember { androidx.compose.animation.core.Animatable(0f) }
        androidx.compose.runtime.LaunchedEffect(Unit) { kotlinx.coroutines.delay(i * 90L); enter.animateTo(1f, spring(0.7f, 260f)) }
        Row(
            Modifier.fillMaxWidth().padding(vertical = 5.dp).graphicsLayer { alpha = enter.value; translationX = (1f - enter.value) * 80f }
                .clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(44.dp).clip(remember { scallopShape(8, 0.08f) }).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            Text(text, Modifier.padding(start = 14.dp), style = MaterialTheme.typography.titleSmall)
        }
    }
}

@Composable
private fun StylePage() {
    val s by Prefs.settings.collectAsState()
    Text(I18n.L("Tu estilo"), style = MaterialTheme.typography.displaySmall, textAlign = TextAlign.Center)
    Gap(8.dp)
    Text(I18n.L("Puedes cambiarlo cuando quieras en Ajustes."), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    Gap(28.dp)
    ConnectedButtons(listOf(I18n.L("Sistema"), I18n.L("Claro"), I18n.L("Oscuro")), s.themeMode, { v -> Prefs.update { it.copy(themeMode = v) } }, Modifier.fillMaxWidth())
    Gap(20.dp)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        FilterChip(selected = s.dynamicColor, onClick = { Prefs.update { it.copy(dynamicColor = true) } }, label = { Text(I18n.L("Mi fondo de pantalla")) })
        SeedColors.take(6).forEach { c ->
            val sel = !s.dynamicColor && s.seed == c
            Box(
                Modifier.size(if (sel) 48.dp else 40.dp).clip(if (sel) remember { scallopShape(8, 0.08f) } else CircleShape).background(Color(c))
                    .clickable { Prefs.update { it.copy(dynamicColor = false, seed = c) } },
                contentAlignment = Alignment.Center,
            ) { if (sel) Icon(Icons.Rounded.Check, null, tint = Color.White) }
        }
    }
}

