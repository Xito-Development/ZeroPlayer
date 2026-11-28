@file:OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)

package dev.xito.player.ui.theme

import dev.xito.player.data.I18n

import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.materialkolor.PaletteStyle
import com.materialkolor.dynamicColorScheme
import dev.xito.player.R
import dev.xito.player.data.AppSettings
import dev.xito.player.data.Prefs

/** Paletas de respaldo para cuando no se usan los colores del fondo de pantalla. */
val SeedColors = listOf(
    0xFF19C37D, 0xFF7C5CFF, 0xFF3D6BFF, 0xFF00A3C4, 0xFF1F9D6B, 0xFF7AA51C,
    0xFFE0A100, 0xFFFF7A1A, 0xFFE5484D, 0xFFE0409A, 0xFF8E6E53,
).map { it.toInt() }

val PaletteStyles = listOf(
    I18n.L("Equilibrado") to PaletteStyle.TonalSpot,
    I18n.L("Vivo") to PaletteStyle.Vibrant,
    I18n.L("Expresivo") to PaletteStyle.Expressive,
    I18n.L("Fiel") to PaletteStyle.Fidelity,
    I18n.L("Neutro") to PaletteStyle.Neutral,
    I18n.L("Monocromo") to PaletteStyle.Monochrome,
)

/**
 * Google Sans Flex en versiones fijas (una por grosor). Antes era una sola fuente variable y algunos
 * móviles (Xiaomi/Redmi con HyperOS) la cambiaban por la del sistema; las fijas se ven igual en todos.
 */
val DisplayFont = FontFamily(
    Font(R.font.gsf_display_500, FontWeight(500)), Font(R.font.gsf_display_600, FontWeight(600)),
    Font(R.font.gsf_display_700, FontWeight(700)), Font(R.font.gsf_display_800, FontWeight(800)),
)
val TextFont = FontFamily(
    Font(R.font.gsf_text_400, FontWeight(400)), Font(R.font.gsf_text_500, FontWeight(500)),
    Font(R.font.gsf_text_600, FontWeight(600)), Font(R.font.gsf_text_700, FontWeight(700)),
)

private val XitoTypography = Typography().run {
    copy(
        displayLarge = displayLarge.copy(fontFamily = DisplayFont, fontWeight = FontWeight.ExtraBold),
        displayMedium = displayMedium.copy(fontFamily = DisplayFont, fontWeight = FontWeight.ExtraBold),
        displaySmall = displaySmall.copy(fontFamily = DisplayFont, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
        headlineLarge = headlineLarge.copy(fontFamily = DisplayFont, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
        headlineMedium = headlineMedium.copy(fontFamily = DisplayFont, fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp),
        headlineSmall = headlineSmall.copy(fontFamily = DisplayFont, fontWeight = FontWeight.Bold),
        titleLarge = titleLarge.copy(fontFamily = DisplayFont, fontWeight = FontWeight.Bold),
        titleMedium = titleMedium.copy(fontFamily = DisplayFont, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
        titleSmall = titleSmall.copy(fontFamily = DisplayFont, fontWeight = FontWeight.SemiBold),
        bodyLarge = bodyLarge.copy(fontFamily = TextFont),
        bodyMedium = bodyMedium.copy(fontFamily = TextFont),
        bodySmall = bodySmall.copy(fontFamily = TextFont),
        labelLarge = labelLarge.copy(fontFamily = TextFont, fontWeight = FontWeight.SemiBold),
        labelMedium = labelMedium.copy(fontFamily = TextFont, fontWeight = FontWeight.SemiBold),
        labelSmall = labelSmall.copy(fontFamily = TextFont, fontWeight = FontWeight.SemiBold),
    )
}

val MonoDigits = TextStyle(fontFamily = TextFont, fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum")

private val XitoShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(36.dp),
)

private fun ColorScheme.amoled(): ColorScheme = copy(
    background = Color.Black, surface = Color.Black, surfaceDim = Color.Black,
    surfaceContainerLowest = Color.Black, surfaceContainerLow = Color(0xFF0B0B0C),
    surfaceContainer = Color(0xFF111113), surfaceContainerHigh = Color(0xFF18181B),
    surfaceContainerHighest = Color(0xFF202024),
)

/** Fondo casi negro con un matiz del color principal, para que los colores resalten. */
private fun ColorScheme.deepDark(): ColorScheme {
    fun d(c: Color, f: Float) = androidx.compose.ui.graphics.lerp(c, Color.Black, f)
    return copy(
        background = d(background, 0.3f), surface = d(surface, 0.3f), surfaceDim = d(surfaceDim, 0.35f),
        surfaceContainerLowest = d(surfaceContainerLowest, 0.35f), surfaceContainerLow = d(surfaceContainerLow, 0.22f),
        surfaceContainer = d(surfaceContainer, 0.18f), surfaceContainerHigh = d(surfaceContainerHigh, 0.12f),
        surfaceContainerHighest = d(surfaceContainerHighest, 0.08f),
    )
}

@Composable
private fun ColorScheme.animated(): ColorScheme {
    @Composable
    fun c(v: Color) = animateColorAsState(v, tween(450), label = "color").value
    return copy(
        primary = c(primary), onPrimary = c(onPrimary), primaryContainer = c(primaryContainer), onPrimaryContainer = c(onPrimaryContainer),
        secondary = c(secondary), onSecondary = c(onSecondary), secondaryContainer = c(secondaryContainer), onSecondaryContainer = c(onSecondaryContainer),
        tertiary = c(tertiary), onTertiary = c(onTertiary), tertiaryContainer = c(tertiaryContainer), onTertiaryContainer = c(onTertiaryContainer),
        background = c(background), onBackground = c(onBackground), surface = c(surface), onSurface = c(onSurface),
        surfaceVariant = c(surfaceVariant), onSurfaceVariant = c(onSurfaceVariant), outline = c(outline), outlineVariant = c(outlineVariant),
        surfaceContainerLowest = c(surfaceContainerLowest), surfaceContainerLow = c(surfaceContainerLow), surfaceContainer = c(surfaceContainer),
        surfaceContainerHigh = c(surfaceContainerHigh), surfaceContainerHighest = c(surfaceContainerHighest),
        surfaceBright = c(surfaceBright), surfaceDim = c(surfaceDim),
    )
}

@Composable
fun isDarkTheme(settings: AppSettings): Boolean = when (settings.themeMode) {
    1 -> false
    2 -> true
    else -> isSystemInDarkTheme()
}

/**
 * Tema Material You. Usa los colores del fondo de pantalla (Android 12+), una paleta
 * generada a partir de un color elegido, o los colores de la carátula ([seedOverride]).
 */
@Composable
fun XitoTheme(
    seedOverride: Color? = null,
    forceDark: Boolean = false,
    content: @Composable () -> Unit,
) {
    val settings by Prefs.settings.collectAsState()
    val dark = forceDark || isDarkTheme(settings)
    val context = LocalContext.current
    val config = LocalConfiguration.current
    val scheme = remember(settings, seedOverride, dark, config) {
        val style = PaletteStyles.getOrElse(settings.paletteStyle) { PaletteStyles[0] }.second
        val amoled = settings.amoled && dark
        val base = when {
            seedOverride != null -> dynamicColorScheme(seedColor = seedOverride, isDark = dark, isAmoled = amoled, style = if (settings.vivid) PaletteStyle.Vibrant else style)
            settings.dynamicColor && Build.VERSION.SDK_INT >= 31 -> {
                val system = if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
                // "Colores vivos": se rehace la paleta del sistema con más saturación.
                if (settings.vivid) dynamicColorScheme(seedColor = system.primary, isDark = dark, isAmoled = amoled, style = PaletteStyle.Vibrant)
                else if (amoled) system.amoled() else system
            }
            else -> dynamicColorScheme(seedColor = Color(settings.seed), isDark = dark, isAmoled = amoled, style = style)
        }
        when {
            !dark -> base
            amoled -> base.amoled()
            else -> base.deepDark()
        }
    }
    // Tamaño de letra elegido en Ajustes (se suma al del sistema).
    val density = androidx.compose.ui.platform.LocalDensity.current
    val st = dev.xito.player.data.Prefs.settings.collectAsState().value
    val scale = dev.xito.player.data.FONT_SCALES.getOrElse(st.fontScale) { 1f }
    // Tamaño de la interfaz (como la "densidad" de Echo Music): todo un poco más pequeño o más grande.
    val ui = listOf(0.88f, 1f, 1.1f).getOrElse(st.uiDensity) { 1f }
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(density.density * ui, density.fontScale * scale)) {
        MaterialTheme(colorScheme = scheme.animated(), typography = XitoTypography, shapes = XitoShapes, content = content)
    }
}
