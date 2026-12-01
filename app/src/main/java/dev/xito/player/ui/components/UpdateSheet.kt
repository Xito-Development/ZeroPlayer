package dev.xito.player.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Celebration
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.xito.player.BuildConfig
import dev.xito.player.data.I18n
import dev.xito.player.data.Updater
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Actualizar dentro de la app, con animaciones en cada paso:
 * versión nueva (icono que entra con rebote y novedades una a una) → descarga (anillo ondulado, %, MB y velocidad)
 * → lista (el anillo se cierra, sale un check con estallido) → se abre el instalador.
 */
@Composable
fun UpdateSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by Updater.state.collectAsState()
    val version = when (val s = state) {
        is Updater.State.Available -> s.version
        is Updater.State.Downloading -> s.version
        is Updater.State.Ready -> s.version
        is Updater.State.Installing -> s.version
        else -> ""
    }
    val notes = remember(state is Updater.State.Available) { (state as? Updater.State.Available)?.notes?.let { Updater.notesFor(it) } }
    XitoSheet(I18n.L("Actualización"), onDismiss) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            UpdateHero(state)
            Gap(16.dp)
            // De versión actual → nueva
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                VersionChip(BuildConfig.VERSION_NAME, false)
                Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                VersionChip(version, true)
            }
            Gap(12.dp)
            AnimatedContent(state, transitionSpec = { (fadeIn(tween(250)) + slideInVertically { it / 4 }) togetherWith fadeOut(tween(150)) }, contentKey = { it::class }, label = "text") { s ->
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                    when (s) {
                        is Updater.State.Available -> {
                            val (title, items) = notes ?: ("" to emptyList())
                            Text(title.ifBlank { I18n.L("Hay una versión nueva disponible.") }, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                            if (items.isNotEmpty()) { Gap(10.dp); NotesList(items) }
                            Gap(8.dp)
                            Text(I18n.L("¿Quieres descargarla?") + (if (dev.xito.player.features.DataSaver.metered()) " " + I18n.L("Estás con datos móviles.") else ""),
                                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                        }
                        is Updater.State.Downloading -> {
                            Text(I18n.L("Descargando…"), style = MaterialTheme.typography.titleMedium)
                            Gap(4.dp)
                            val mb = { b: Long -> String.format(java.util.Locale.getDefault(), "%.1f", b / 1_048_576f) }
                            val left = if (s.speed > 0 && s.total > s.done) ((s.total - s.done) / s.speed).toInt() else -1
                            Text(
                                buildString {
                                    if (s.total > 1) append(I18n.L("{0} de {1} MB", mb(s.done), mb(s.total)))
                                    if (s.speed > 0) append(" · ${mb(s.speed)} MB/s")
                                    if (left in 1..600) append(" · " + I18n.L("quedan {0} s", left))
                                },
                                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        is Updater.State.Ready -> {
                            Text(I18n.L("¡Lista!"), style = MaterialTheme.typography.titleMedium)
                            Gap(4.dp)
                            Text(
                                if (Updater.canInstall(context)) I18n.L("Ya está descargada. ¿Quieres instalarla ahora?") else I18n.L("Ya está descargada. Android te pedirá permiso para instalar actualizaciones desde ZeroPlayer."),
                                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
                            )
                        }
                        is Updater.State.Installing -> {
                            InstallSteps(s.stage)
                            Gap(12.dp)
                            Text(when (s.stage) { 0 -> I18n.L("Preparando la instalación…"); 1 -> I18n.L("Pulsa «Instalar» en la ventana de Android"); else -> I18n.L("Instalando…") },
                                style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                            Gap(4.dp)
                            Text(if (s.stage == 1) I18n.L("Si no la ves, ábrela otra vez con el botón de abajo.") else I18n.L("ZeroPlayer se cerrará solo al terminar y te avisará con la versión nueva."),
                                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                        }
                        is Updater.State.Failed -> Text(I18n.L(s.reason), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
                        else -> {}
                    }
                }
            }
            Gap(20.dp)
            when (val s = state) {
                is Updater.State.Available -> {
                    ExpressiveTextButton(I18n.L("Descargar"), Icons.Rounded.SystemUpdate, { Updater.startDownload(context) }, Modifier.fillMaxWidth())
                    Gap(8.dp)
                    ExpressiveTextButton(I18n.L("Luego"), null, onDismiss, Modifier.fillMaxWidth(), primary = false)
                }
                is Updater.State.Ready -> {
                    ExpressiveTextButton(
                        if (Updater.canInstall(context)) I18n.L("Instalar ahora") else I18n.L("Permitir e instalar"), Icons.Rounded.Check,
                        { Updater.install(context, s.file) }, Modifier.fillMaxWidth(),
                    )
                    Gap(8.dp)
                    ExpressiveTextButton(I18n.L("Luego"), null, onDismiss, Modifier.fillMaxWidth(), primary = false)
                }
                is Updater.State.Downloading -> ExpressiveTextButton(I18n.L("Seguir usando la app"), null, onDismiss, Modifier.fillMaxWidth(), primary = false)
                is Updater.State.Installing -> if (s.stage == 1) {
                    ExpressiveTextButton(I18n.L("Abrir el instalador"), Icons.Rounded.SystemUpdate, { Updater.reopenInstaller(context) }, Modifier.fillMaxWidth())
                    Gap(8.dp)
                    ExpressiveTextButton(I18n.L("Cancelar"), null, { Updater.cancelInstall(context) }, Modifier.fillMaxWidth(), primary = false)
                } else if (s.stage == 0) ExpressiveTextButton(I18n.L("Cancelar"), null, { Updater.cancelInstall(context) }, Modifier.fillMaxWidth(), primary = false)
                is Updater.State.Failed -> {
                    ExpressiveTextButton(I18n.L("Reintentar"), Icons.Rounded.Refresh, {
                        scope.launch { Updater.check(manual = true); if (Updater.state.value is Updater.State.Available) Updater.startDownload(context) }
                    }, Modifier.fillMaxWidth())
                    Gap(8.dp)
                    ExpressiveTextButton(I18n.L("Descargar desde la web"), Icons.Rounded.SystemUpdate, {
                        runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(Updater.webUrl()))) }
                    }, Modifier.fillMaxWidth(), primary = false)
                    Gap(8.dp)
                    ExpressiveTextButton(I18n.L("Luego"), null, onDismiss, Modifier.fillMaxWidth(), primary = false)
                }
                else -> ExpressiveTextButton(I18n.L("Luego"), null, onDismiss, Modifier.fillMaxWidth(), primary = false)
            }
        }
    }
}

/** El dibujo grande de arriba, que cambia con cada paso. */
@Composable
private fun UpdateHero(state: Updater.State) {
    val progress = (state as? Updater.State.Downloading)?.progress ?: if (state is Updater.State.Ready) 1f else 0f
    val shown by animateFloatAsState(progress, spring(0.8f, 60f), label = "fill")
    // Sacudida si falla
    val shake = remember { Animatable(0f) }
    LaunchedEffect(state is Updater.State.Failed) {
        if (state is Updater.State.Failed) for (x in listOf(14f, -12f, 9f, -6f, 3f, 0f)) shake.animateTo(x, tween(55))
    }
    // "Salto" de la galleta al terminar
    val pop = remember { Animatable(1f) }
    LaunchedEffect(state is Updater.State.Ready) {
        if (state is Updater.State.Ready) { pop.animateTo(1.12f, tween(140)); pop.animateTo(1f, spring(0.35f, 320f)) }
    }
    val stage = when (state) { is Updater.State.Downloading -> 1; is Updater.State.Ready -> 2; is Updater.State.Failed -> 3; is Updater.State.Installing -> 4; else -> 0 }
    // Al instalar, la galleta de la descarga se encoge y deja paso a la animación de instalación.
    val cookie by animateFloatAsState(if (stage == 4) 0f else 1f, spring(0.7f, 260f), label = "cookie")
    Box(Modifier.size(200.dp).graphicsLayer { translationX = shake.value; scaleX = pop.value; scaleY = pop.value }, contentAlignment = Alignment.Center) {
        // Galleta que se llena de "líquido" con olas y burbujas según avanza la descarga
        if (cookie > 0.01f) LiquidCookie(shown, stage == 1, Modifier.size(176.dp).graphicsLayer { alpha = cookie; scaleX = 0.6f + 0.4f * cookie; scaleY = 0.6f + 0.4f * cookie })
        if (stage == 1) OrbitDots(Modifier.size(200.dp))
        AnimatedContent(
            stage,
            transitionSpec = { scaleIn(spring(0.45f, 380f), initialScale = 0.4f) + fadeIn() togetherWith scaleOut(targetScale = 0.6f) + fadeOut(tween(120)) },
            label = "heroIcon",
        ) { st ->
            when (st) {
                1 -> {
                    val pct by animateFloatAsState(progress * 100f, tween(300), label = "pct")
                    // El número cambia de color cuando el líquido lo cubre
                    val covered = shown > 0.5f
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("${pct.toInt()}%", style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.Black),
                            color = if (covered) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                }
                2 -> Box(contentAlignment = Alignment.Center) {
                    Burst(Modifier.size(200.dp))
                    val draw = remember { Animatable(0f) }
                    LaunchedEffect(Unit) { delay(80); draw.animateTo(1f, tween(420, easing = FastOutSlowInEasing)) }
                    val onP = MaterialTheme.colorScheme.onPrimary
                    // Check que se "dibuja" de un trazo
                    Canvas(Modifier.size(70.dp)) {
                        val p = Path().apply { moveTo(size.width * 0.18f, size.height * 0.53f); lineTo(size.width * 0.42f, size.height * 0.76f); lineTo(size.width * 0.84f, size.height * 0.28f) }
                        val m = androidx.compose.ui.graphics.PathMeasure().apply { setPath(p, false) }
                        val part = Path(); m.getSegment(0f, m.length * draw.value, part, true)
                        drawPath(part, onP, style = Stroke(9.dp.toPx(), cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
                    }
                }
                3 -> Icon(Icons.Rounded.Refresh, null, Modifier.size(52.dp), tint = MaterialTheme.colorScheme.error)
                4 -> (state as? Updater.State.Installing)?.let { InstallingArt(it) }
                else -> {
                    // El icono baja con rebote, como si llegara un paquete, y luego flota
                    val drop = remember { Animatable(-70f) }
                    LaunchedEffect(Unit) { drop.animateTo(0f, spring(0.38f, 260f)) }
                    val bob by rememberInfiniteTransition(label = "bob").animateFloat(-4f, 4f, infiniteRepeatable(tween(1300, easing = FastOutSlowInEasing), androidx.compose.animation.core.RepeatMode.Reverse), label = "b")
                    Icon(Icons.Rounded.SystemUpdate, null, Modifier.size(60.dp).graphicsLayer { translationY = (drop.value + bob).dp.toPx() }, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                }
            }
        }
    }
}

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

/** Tres puntos que orbitan alrededor mientras descarga. */
@Composable
private fun OrbitDots(modifier: Modifier = Modifier) {
    val a by rememberInfiniteTransition(label = "orbit").animateFloat(0f, (2 * PI).toFloat(), infiniteRepeatable(tween(2400, easing = LinearEasing)), label = "a")
    val c = MaterialTheme.colorScheme.primary
    Canvas(modifier) {
        val r = size.minDimension / 2 - 6.dp.toPx()
        for (i in 0 until 3) {
            val ang = a + i * 0.42f
            drawCircle(c.copy(alpha = 1f - i * 0.3f), (5 - i).dp.toPx(), Offset(center.x + r * cos(ang), center.y + r * sin(ang)))
        }
    }
}

/** Píldora arriba al abrir la app: "Buscando actualizaciones…" → "Estás al día". Si hay versión nueva, se abre el aviso. */
@Composable
fun UpdateCheckPill(enabled: Boolean, modifier: Modifier = Modifier) {
    val state by Updater.state.collectAsState()
    var phase by androidx.compose.runtime.remember { androidx.compose.runtime.mutableIntStateOf(0) } // 0 nada, 1 buscando, 2 al día, 3 terminado
    LaunchedEffect(state, enabled) {
        if (!enabled || phase == 3) return@LaunchedEffect
        when (state) {
            is Updater.State.Checking -> phase = 1
            is Updater.State.UpToDate -> { phase = 2; delay(2000); phase = 3 }
            is Updater.State.Idle -> {}
            else -> phase = 3
        }
    }
    androidx.compose.animation.AnimatedVisibility(
        enabled && (phase == 1 || phase == 2), modifier,
        enter = slideInVertically(spring(0.6f, 400f)) { -it * 2 } + fadeIn(),
        exit = androidx.compose.animation.slideOutVertically { -it * 2 } + fadeOut(),
    ) {
        Row(
            Modifier.clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.inverseSurface).padding(start = 10.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            AnimatedContent(phase, transitionSpec = { scaleIn(spring(0.5f, 400f)) + fadeIn() togetherWith scaleOut() + fadeOut() }, label = "pill") { p ->
                Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) {
                    if (p == 1) ExpressiveLoader(size = 22.dp, contained = false, color = MaterialTheme.colorScheme.inversePrimary)
                    else Icon(Icons.Rounded.Check, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.inversePrimary)
                }
            }
            AnimatedContent(phase, transitionSpec = { (fadeIn() + slideInVertically { it / 2 }) togetherWith fadeOut() }, label = "pillText") { p ->
                Text(
                    if (p == 1) I18n.L("Buscando actualizaciones…") else I18n.L("Tienes la última versión ({0})", BuildConfig.VERSION_NAME),
                    style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.inverseOnSurface,
                )
            }
        }
    }
}

/** Anillo de progreso ondulado (Material 3 Expressive): la parte hecha ondula mientras descarga. */
@Composable
fun WavyRing(progress: Float, moving: Boolean, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.primary, track: Color = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)) {
    val phase by rememberInfiniteTransition(label = "wave").animateFloat(0f, (2 * PI).toFloat(), infiniteRepeatable(tween(1400, easing = LinearEasing)), label = "phase")
    val amp by animateFloatAsState(if (moving) 1f else 0f, tween(500), label = "amp")
    Canvas(modifier) {
        val stroke = 7.dp.toPx()
        val r = size.minDimension / 2 - stroke - 4.dp.toPx()
        val c = center
        val sweep = 360f * progress.coerceIn(0f, 1f)
        val gap = if (progress in 0.001f..0.999f) 10f else 0f
        if (sweep < 360f) drawArc(track, -90f + sweep + gap, 360f - sweep - gap * 2, false, topLeft = Offset(c.x - r, c.y - r), size = androidx.compose.ui.geometry.Size(r * 2, r * 2), style = Stroke(stroke, cap = StrokeCap.Round))
        if (sweep > 0.5f) {
            val p = Path()
            val steps = (sweep * 2).toInt().coerceAtLeast(2)
            val a = 3.dp.toPx() * amp
            for (i in 0..steps) {
                val deg = -90f + sweep * i / steps
                val rad = Math.toRadians(deg.toDouble()).toFloat()
                val rr = r + a * sin(rad * 12 + phase)
                val x = c.x + rr * cos(rad); val y = c.y + rr * sin(rad)
                if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
            }
            drawPath(p, color, style = Stroke(stroke, cap = StrokeCap.Round))
        }
    }
}

/** Puntos de colores que salen disparados una vez (al terminar la descarga o tras actualizar). */
@Composable
fun Burst(modifier: Modifier = Modifier) {
    val t = remember { Animatable(0f) }
    LaunchedEffect(Unit) { t.animateTo(1f, tween(900, easing = FastOutSlowInEasing)) }
    val colors = listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.tertiary, MaterialTheme.colorScheme.secondary, MaterialTheme.colorScheme.primaryContainer)
    Canvas(modifier) {
        val n = 16
        val maxR = size.minDimension / 2
        for (i in 0 until n) {
            val ang = (i * 2 * PI / n + (i % 2) * 0.2).toFloat()
            val d = maxR * (0.35f + 0.65f * t.value) * (if (i % 3 == 0) 1f else 0.82f)
            val alpha = (1f - t.value).coerceIn(0f, 1f)
            drawCircle(colors[i % colors.size].copy(alpha = alpha), (if (i % 2 == 0) 6.dp else 4.dp).toPx() * (1f - t.value * 0.5f), Offset(center.x + d * cos(ang), center.y + d * sin(ang)))
        }
    }
}

@Composable
private fun VersionChip(text: String, highlight: Boolean) {
    Text(
        text, Modifier.clip(RoundedCornerShape(50)).background(if (highlight) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest).padding(horizontal = 12.dp, vertical = 5.dp),
        style = MaterialTheme.typography.labelLarge, color = if (highlight) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** Lista de novedades: cada línea aparece un poco después de la anterior. */
@Composable
private fun NotesList(items: List<String>, maxHeight: Dp = 220.dp) {
    Column(
        Modifier.fillMaxWidth().heightIn(max = maxHeight).clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.surfaceContainer)
            .verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items.forEachIndexed { i, line ->
            val shown = remember { Animatable(0f) }
            LaunchedEffect(Unit) { delay(120L + i * 70L); shown.animateTo(1f, spring(0.7f, 300f)) }
            Row(Modifier.graphicsLayer { alpha = shown.value; translationY = (1f - shown.value) * 18.dp.toPx() }) {
                Box(Modifier.padding(top = 7.dp).size(7.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary))
                Text(line, Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

/** Al abrir la versión nueva por primera vez: celebración y lo que ha cambiado. */
@Composable
fun WhatsNewSheet(version: String, body: String, onDismiss: () -> Unit) {
    val (title, items) = remember(body) { Updater.notesFor(body) }
    XitoSheet(I18n.L("Novedades"), onDismiss) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(170.dp), contentAlignment = Alignment.Center) {
                Burst(Modifier.fillMaxSize())
                val pop = remember { Animatable(0.3f) }
                LaunchedEffect(Unit) { pop.animateTo(1f, spring(0.4f, 300f)) }
                Box(Modifier.size(92.dp).graphicsLayer { scaleX = pop.value; scaleY = pop.value }.clip(remember { scallopShape(10, 0.07f) }).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Celebration, null, Modifier.size(44.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
                }
            }
            Text(I18n.L("Actualizada a la {0}", version), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
            if (title.isNotBlank()) { Gap(4.dp); Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, textAlign = TextAlign.Center) }
            if (items.isNotEmpty()) { Gap(14.dp); NotesList(items, 300.dp) }
            Gap(18.dp)
            ExpressiveTextButton(I18n.L("¡Genial!"), Icons.Rounded.Check, onDismiss, Modifier.fillMaxWidth())
        }
    }
}

/**
 * Animación mientras se instala (2.19, rehecha): el logo dentro de una galleta que gira despacio, un anillo ondulado
 * que se va cerrando con el avance real, chispas que entran hacia el logo y, mientras Android espera a que pulses
 * «Instalar», ondas de aviso y una flecha que rebota señalando la ventana de abajo. Cada cambio de paso hace «pop».
 */
@Composable
private fun InstallingArt(st: Updater.State.Installing) {
    val inf = rememberInfiniteTransition(label = "install")
    val spin by inf.animateFloat(0f, 360f, infiniteRepeatable(tween(14000, easing = LinearEasing)), label = "spin")
    val flow by inf.animateFloat(0f, 1f, infiniteRepeatable(tween(1600, easing = LinearEasing)), label = "flow")
    val breathe by inf.animateFloat(0.96f, 1.04f, infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), androidx.compose.animation.core.RepeatMode.Reverse), label = "breathe")
    val nudge by inf.animateFloat(0f, 1f, infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), androidx.compose.animation.core.RepeatMode.Reverse), label = "nudge")
    // Avance: preparar (0 → 35 %), esperar tu «Instalar» (35 %), instalar (35 → 100 %).
    val target = when (st.stage) { 0 -> 0.35f * st.progress; 1 -> 0.35f; else -> 0.35f + 0.65f * st.progress }
    val prog by animateFloatAsState(target, spring(0.9f, 60f), label = "prog")
    // Entrada con rebote y «pop» en cada paso.
    val enter = remember { Animatable(0f) }
    LaunchedEffect(Unit) { enter.animateTo(1f, spring(0.45f, 260f)) }
    val pop = remember { Animatable(1f) }
    LaunchedEffect(st.stage) { if (st.stage > 0) { pop.animateTo(1.14f, tween(130)); pop.animateTo(1f, spring(0.38f, 340f)) } }
    val primary = MaterialTheme.colorScheme.primary
    val tertiary = MaterialTheme.colorScheme.tertiary
    val container = MaterialTheme.colorScheme.primaryContainer
    val onContainer = MaterialTheme.colorScheme.onPrimaryContainer
    val cookie = remember { scallopShape(12, 0.06f) }
    Box(Modifier.size(200.dp).graphicsLayer { val e = enter.value; scaleX = 0.5f + 0.5f * e; scaleY = 0.5f + 0.5f * e; alpha = e.coerceIn(0f, 1f) }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(200.dp)) {
            val r = size.minDimension / 2
            val c = center
            if (st.stage == 1) for (i in 0..2) {
                val t = (flow + i / 3f) % 1f
                drawCircle(primary.copy(alpha = 0.34f * (1f - t)), r * (0.66f + 0.34f * t), c, style = Stroke(2.dp.toPx()))
            }
            if (st.stage != 1) for (i in 0 until 14) {
                val t = (flow * 1.3f + i / 14f) % 1f
                val ang = (i * (360f / 14) + spin * 2f) * (PI.toFloat() / 180f)
                val d = r * (0.98f - 0.5f * t)
                drawCircle(if (i % 2 == 0) tertiary.copy(alpha = 0.9f * (1f - t)) else primary.copy(alpha = 0.85f * (1f - t)),
                    (3.4f - 1.8f * t).dp.toPx(), Offset(c.x + d * cos(ang), c.y + d * sin(ang)))
            }
        }
        WavyRing(prog, moving = st.stage != 1, Modifier.size(176.dp))
        Box(
            Modifier.size(118.dp).graphicsLayer { rotationZ = spin; val k = breathe * pop.value; scaleX = k; scaleY = k }.clip(cookie).background(container),
            contentAlignment = Alignment.Center,
        ) {
            Icon(androidx.compose.ui.res.painterResource(dev.xito.player.R.drawable.ic_notification), null,
                Modifier.size(70.dp).graphicsLayer { rotationZ = -spin }, tint = onContainer)
        }
        // Esperando: flecha que rebota hacia la ventana de Android (abajo).
        if (st.stage == 1) Canvas(Modifier.align(Alignment.BottomCenter).size(28.dp).graphicsLayer { translationY = (nudge * 8f).dp.toPx(); alpha = 0.6f + 0.4f * nudge }) {
            val p = Path().apply { moveTo(size.width * 0.2f, size.height * 0.35f); lineTo(size.width * 0.5f, size.height * 0.65f); lineTo(size.width * 0.8f, size.height * 0.35f) }
            drawPath(p, primary, style = Stroke(4.dp.toPx(), cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
        }
    }
}

/** Los tres pasos de la instalación, con el actual resaltado (preparar · confirmar · instalar). */
@Composable
private fun InstallSteps(stage: Int) {
    val labels = listOf(I18n.L("Preparar"), I18n.L("Confirmar"), I18n.L("Instalar"))
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        labels.forEachIndexed { i, l ->
            val done = i < stage; val now = i == stage
            val bg by androidx.compose.animation.animateColorAsState(
                when { now -> MaterialTheme.colorScheme.primary; done -> MaterialTheme.colorScheme.primaryContainer; else -> MaterialTheme.colorScheme.surfaceContainerHighest }, tween(300), label = "stepBg")
            val fg by androidx.compose.animation.animateColorAsState(
                when { now -> MaterialTheme.colorScheme.onPrimary; done -> MaterialTheme.colorScheme.onPrimaryContainer; else -> MaterialTheme.colorScheme.onSurfaceVariant }, tween(300), label = "stepFg")
            val scale by animateFloatAsState(if (now) 1.06f else 1f, spring(0.45f, 380f), label = "stepScale")
            Row(
                Modifier.graphicsLayer { scaleX = scale; scaleY = scale }.clip(RoundedCornerShape(50)).background(bg).padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                if (done) Icon(Icons.Rounded.Check, null, Modifier.size(14.dp), tint = fg)
                else if (now) ExpressiveLoader(size = 14.dp, contained = false, color = fg)
                Text(l, style = MaterialTheme.typography.labelMedium, color = fg)
            }
            if (i < labels.lastIndex) Box(Modifier.size(width = 10.dp, height = 2.dp).clip(RoundedCornerShape(1.dp)).background(if (done) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant))
        }
    }
}
