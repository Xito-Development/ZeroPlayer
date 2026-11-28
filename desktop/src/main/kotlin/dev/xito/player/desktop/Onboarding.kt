package dev.xito.player.desktop

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/**
 * Bienvenida la primera vez que se abre la app (después del instalador): tema y color, carpetas, integración con Windows.
 * Mientras tanto, VLC termina de arrancar en segundo plano.
 */
@Composable
fun Onboarding(onDone: () -> Unit) {
    var step by remember { mutableStateOf(0) }
    val s by Settings.values.collectAsState()
    val scope = rememberCoroutineScope()
    var shortcut by remember { mutableStateOf(WinShell.desktopShortcut()?.exists() == true) }
    val steps = 4
    fun finish() {
        Settings.update { it.copy(onboarded = true) }
        scope.launch { kotlinx.coroutines.Dispatchers.IO.let { kotlinx.coroutines.withContext(it) { WinShell.setAssociations(s.assoc); Library.scan() } } }
        onDone()
    }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        // Halo de color que sigue al acento elegido.
        val accent by animateColorAsState(MaterialTheme.colorScheme.primary, tween(500))
        Box(Modifier.fillMaxSize().background(Brush.radialGradient(listOf(accent.copy(alpha = 0.22f), Color.Transparent), radius = 1100f)))
        Column(Modifier.fillMaxSize().padding(horizontal = 56.dp, vertical = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.weight(1f))
            AnimatedContent(step, Modifier.widthIn(max = 620.dp).fillMaxWidth(), transitionSpec = {
                val fwd = targetState > initialState
                (slideInHorizontally(tween(420, easing = FastOutSlowInEasing)) { if (fwd) it / 5 else -it / 5 } + fadeIn(tween(320))) togetherWith
                    (slideOutHorizontally(tween(420, easing = FastOutSlowInEasing)) { if (fwd) -it / 5 else it / 5 } + fadeOut(tween(200)))
            }) { st ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    when (st) {
                        0 -> {
                            SplashLogo()
                            Spacer(Modifier.height(28.dp))
                            Title(t("Bienvenido a ZeroPlayer", "Welcome to ZeroPlayer"))
                            Sub(t("Vídeo y música con el motor de VLC, YouTube y mil webs más, y un diseño que se mueve contigo. Vamos a dejarlo a tu gusto en un momento.",
                                "Video and music powered by the VLC engine, YouTube and a thousand more sites, with a design that moves with you. Let's set it up in a moment."))
                        }
                        1 -> {
                            StepIcon(Icons.Rounded.Palette)
                            Title(t("Elige tu estilo", "Pick your style"))
                            Sub(t("Puedes cambiarlo cuando quieras en Ajustes.", "You can change it any time in Settings."))
                            Spacer(Modifier.height(22.dp))
                            Segmented(listOf(t("Sistema", "System"), t("Claro", "Light"), t("Oscuro", "Dark")), s.theme) { v -> Settings.update { it.copy(theme = v) } }
                            Spacer(Modifier.height(20.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Accents.forEachIndexed { i, c ->
                                    val sel = s.accent == i
                                    val size by animateDpAsState(if (sel) 40.dp else 32.dp, spring(0.5f, 500f))
                                    Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                                        Box(Modifier.size(size).clip(CircleShape).background(Color(c)).pointerHoverIcon(Hand).clickable { Settings.update { it.copy(accent = i) } }, contentAlignment = Alignment.Center) {
                                            if (sel) Icon(Icons.Rounded.Check, null, Modifier.size(20.dp), tint = Color.White)
                                        }
                                    }
                                }
                            }
                        }
                        2 -> {
                            StepIcon(Icons.Rounded.FolderOpen)
                            Title(t("Tu biblioteca", "Your library"))
                            Sub(t("ZeroPlayer busca vídeos y música en estas carpetas. Puedes añadir más.", "ZeroPlayer looks for videos and music in these folders. You can add more."))
                            Spacer(Modifier.height(18.dp))
                            val folders = remember(s.folders) { Library.folders() }
                            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceContainerLow).border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp)).padding(8.dp)) {
                                folders.take(6).forEach { f ->
                                    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Rounded.Folder, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                                        Text(f.absolutePath, Modifier.padding(start = 12.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                                    }
                                }
                                if (folders.isEmpty()) Text(t("No se encontraron carpetas de vídeo o música", "No video or music folders found"), Modifier.padding(12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Spacer(Modifier.height(12.dp))
                            PillButton(t("Añadir carpeta", "Add folder"), Icons.Rounded.CreateNewFolder, {
                                pickFolder()?.let { dir -> Settings.update { st -> st.copy(folders = (st.folders.ifEmpty { Library.defaultFolders().map { it.absolutePath } } + dir.absolutePath).distinct()) } }
                            }, primary = false)
                        }
                        else -> {
                            StepIcon(Icons.Rounded.DesktopWindows)
                            Title(t("Con Windows", "With Windows"))
                            Sub(t("Lo último: cómo quieres que ZeroPlayer se lleve con tu PC.", "One last thing: how ZeroPlayer should fit into your PC."))
                            Spacer(Modifier.height(18.dp))
                            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceContainerLow).border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp)).padding(horizontal = 18.dp, vertical = 6.dp)) {
                                Toggle(t("Abrir vídeos y música con ZeroPlayer", "Open videos and music with ZeroPlayer"), t("Aparece en “Abrir con” al hacer doble clic en un archivo", "It shows up in “Open with” when you double-click a file"), s.assoc) { v -> Settings.update { it.copy(assoc = v) } }
                                Toggle(t("Acceso directo en el escritorio", "Desktop shortcut"), null, shortcut) { v -> shortcut = v; scope.launch { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { WinShell.setShortcut(v) } } }
                                Toggle(t("Actualizar automáticamente", "Update automatically"), t("Las versiones nuevas se instalan solas en segundos", "New versions install by themselves in seconds"), s.autoUpdate) { v -> Settings.update { it.copy(autoUpdate = v) } }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            // Puntos de progreso y botones
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(140.dp)) { if (step > 0) PillButton(t("Atrás", "Back"), null, { step-- }, primary = false) }
                Spacer(Modifier.weight(1f))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    repeat(steps) { i ->
                        val w by animateDpAsState(if (i == step) 28.dp else 8.dp, spring(0.6f, 400f))
                        val c by animateColorAsState(if (i == step) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.2f))
                        Box(Modifier.height(8.dp).width(w).clip(CircleShape).background(c))
                    }
                }
                Spacer(Modifier.weight(1f))
                Box(Modifier.width(140.dp), contentAlignment = Alignment.CenterEnd) {
                    PillButton(if (step < steps - 1) t("Siguiente", "Next") else t("Empezar", "Start"), if (step < steps - 1) Icons.AutoMirrored.Rounded.ArrowForward else Icons.Rounded.Check,
                        { if (step < steps - 1) step++ else finish() })
                }
            }
        }
    }
}

@Composable private fun Title(text: String) = Text(text, style = MaterialTheme.typography.displaySmall, textAlign = TextAlign.Center)
@Composable private fun Sub(text: String) = Text(text, Modifier.padding(top = 10.dp).widthIn(max = 520.dp), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)

@Composable
private fun StepIcon(icon: androidx.compose.ui.graphics.vector.ImageVector) {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    val sc by androidx.compose.animation.core.animateFloatAsState(if (shown) 1f else 0.4f, spring(0.45f, 300f))
    Box(Modifier.padding(bottom = 22.dp).size(76.dp).androidx_scale(sc).clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.size(38.dp), tint = MaterialTheme.colorScheme.primary)
    }
}

private fun Modifier.androidx_scale(s: Float) = this.graphicsLayer { scaleX = s; scaleY = s }
private fun Modifier.graphicsLayerScale(s: Float) = this.graphicsLayer { scaleX = s; scaleY = s }

@Composable
private fun SplashLogo() {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    val sc by androidx.compose.animation.core.animateFloatAsState(if (shown) 1f else 0.3f, spring(0.42f, 220f))
    val rot by androidx.compose.animation.core.animateFloatAsState(if (shown) 0f else -40f, spring(0.5f, 160f))
    logoBitmap?.let { Image(it, null, Modifier.size(112.dp).graphicsLayer { scaleX = sc; scaleY = sc; rotationZ = rot }.clip(RoundedCornerShape(32.dp))) }
}

@Composable
private fun Toggle(title: String, text: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            text?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Switch(checked, onChange, Modifier.pointerHoverIcon(Hand))
    }
}
