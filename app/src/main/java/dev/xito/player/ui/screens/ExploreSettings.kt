@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package dev.xito.player.ui.screens

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.animation.core.Animatable
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.rounded.Search
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.DataSaverOn
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material3.LinearProgressIndicator
import dev.xito.player.data.SPEEDS
import dev.xito.player.features.SponsorBlock
import android.os.Build
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.rounded.Download
import androidx.core.content.ContextCompat
import dev.xito.player.data.I18n
import dev.xito.player.features.VoiceAssistant
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Circle
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Image
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import dev.xito.player.data.Updater
import dev.xito.player.ui.components.EqualizerSheet
import dev.xito.player.ui.components.ExpressiveIconButton
import dev.xito.player.ui.components.ExpressiveTextButton
import dev.xito.player.ui.components.WavyProgress
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Lan
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.material.icons.rounded.Science
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.width
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.xito.player.BuildConfig
import dev.xito.player.data.Library
import dev.xito.player.data.MediaRepo
import dev.xito.player.data.Prefs
import dev.xito.player.playback.Player
import dev.xito.player.ui.components.ConnectedButtons
import dev.xito.player.ui.components.Gap
import dev.xito.player.ui.components.Artwork
import dev.xito.player.ui.components.LoadingBlob
import androidx.compose.foundation.layout.height
import dev.xito.player.ui.components.LocalActions
import dev.xito.player.ui.components.SectionTitle
import dev.xito.player.ui.components.bouncyClick
import dev.xito.player.ui.components.scallopShape
import dev.xito.player.ui.theme.PaletteStyles
import dev.xito.player.ui.theme.SeedColors

// -------------------------------------------------------------------------------- Explorar

@Composable
fun ExploreTab(bottomPad: Dp, onOpenFile: () -> Unit, onOpenUrl: (String) -> Unit, onFiles: () -> Unit, onNetwork: () -> Unit, onTv: () -> Unit = {}, onYouTube: () -> Unit = {}, onYtMusic: () -> Unit = {}, onTransfer: () -> Unit = {}) {
    val actions = LocalActions.current
    val recents by Prefs.recents.collectAsState()
    val history by Library.history.collectAsState()
    val videos by MediaRepo.videos.collectAsState()
    val audios by MediaRepo.audios.collectAsState()
    val resumeVersion by Prefs.resumeVersion.collectAsState()
    val played = remember(history, videos, audios) {
        val byKey = (videos + audios).associateBy { it.key }
        history.mapNotNull { byKey[it] }.take(8)
    }
    var dialog by remember { mutableStateOf(false) }
    var link by remember { mutableStateOf<String?>(null) }
    val downloads by dev.xito.player.features.Resolver.downloads.collectAsState()
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = bottomPad)) {
        item { ScreenHeader(I18n.L("Explorar"), Modifier.padding(horizontal = 16.dp)) }
        item {
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ActionCard(Icons.Rounded.FolderOpen, I18n.L("Abrir archivo"), I18n.L("Vídeo o audio de cualquier app o carpeta"), MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer, Modifier.weight(1f), onOpenFile)
                ActionCard(Icons.Rounded.Link, I18n.L("Abrir enlace"), I18n.L("Emisiones y vídeos de internet"), MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer, Modifier.weight(1f)) { dialog = true }
            }
        }
        // 2.28 · Ordenado por grupos: internet, el móvil y la red, y herramientas.
        item { Gap(12.dp); SectionTitle(I18n.L("En internet")) }
        item {
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                CollectionRow(Icons.Rounded.LibraryMusic, I18n.L("YouTube Music"), I18n.L("Canciones, radio, tu biblioteca y listas clonadas de Spotify"), null, video = false, onClick = onYtMusic)
                CollectionRow(Icons.Rounded.SmartDisplay, I18n.L("YouTube"), I18n.L("Busca vídeos y directos, sin anuncios"), null, video = false, onClick = onYouTube)
                CollectionRow(Icons.Rounded.LiveTv, I18n.L("TV y radio en directo"), I18n.L("La 1, La 2, autonómicas, locales y cientos de radios"), null, video = false, onClick = onTv)
            }
        }
        item { Gap(12.dp); SectionTitle(I18n.L("En el móvil y en tu red")) }
        item {
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                CollectionRow(Icons.Rounded.SdStorage, I18n.L("Almacenamiento"), I18n.L("Recorre las carpetas del teléfono, la tarjeta SD o un USB"), null, video = false, onClick = onFiles)
                CollectionRow(Icons.Rounded.Lan, I18n.L("Red local"), I18n.L("Ordenadores, discos en red (NAS) y servidores multimedia"), null, video = false, onClick = onNetwork)
                CollectionRow(Icons.Rounded.SwapHoriz, I18n.L("Enviar archivos"), I18n.L("Fotos, vídeos y música a otro móvil o PC por wifi o Bluetooth (compatible con LocalSend)"), null, video = false, onClick = onTransfer)
            }
        }
        item { Gap(12.dp); SectionTitle(I18n.L("Herramientas")) }
        item {
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                var listen by remember { mutableStateOf(false) }
                CollectionRow(Icons.Rounded.GraphicEq, I18n.L("¿Qué suena?"), I18n.L("Reconoce con el micrófono la canción que suena cerca"), null, video = false, onClick = { listen = true })
                if (listen) WhatsPlayingDialog { listen = false }
            }
        }
        if (downloads.isNotEmpty()) {
            item { Gap(12.dp); SectionTitle(I18n.L("Descargas")) }
            items(downloads.reversed(), key = { "d:" + it.id }) { d ->
                Row(
                    Modifier.animateItem().padding(horizontal = 16.dp, vertical = 3.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerLow).padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(if (d.audio) Icons.Rounded.MusicNote else Icons.Rounded.Movie, null, tint = MaterialTheme.colorScheme.primary)
                    Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                        Text(d.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Gap(6.dp)
                        when {
                            d.failed -> Text(I18n.L("No se pudo descargar"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                            d.done -> Text(I18n.L("Guardado"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                            else -> LinearProgressIndicator(progress = { d.progress.coerceIn(0f, 1f) }, Modifier.fillMaxWidth().clip(RoundedCornerShape(50)))
                        }
                    }
                }
            }
        }
        item { Gap(12.dp); SectionTitle(I18n.L("Enlaces recientes")) }
        if (recents.isEmpty()) {
            item {
                Text(
                    I18n.L("Aquí aparecerán los enlaces que abras: HTTP, HLS (m3u8), RTSP, RTMP y otros formatos que admite el motor de VLC."),
                    Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        items(recents, key = { it }) { url ->
            Row(
                Modifier.animateItem().padding(horizontal = 16.dp, vertical = 3.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerLow).bouncyClick { onOpenUrl(url) }.padding(start = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Public, null, tint = MaterialTheme.colorScheme.primary)
                Text(url, Modifier.weight(1f).padding(horizontal = 14.dp, vertical = 16.dp), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                IconButton({ Prefs.removeRecent(url) }) { Icon(Icons.Rounded.Close, I18n.L("Quitar"), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
    }
    if (dialog) UrlDialog({ dialog = false }) { u ->
        dialog = false
        if (dev.xito.player.features.Resolver.needsResolve(android.net.Uri.parse(u))) link = u else onOpenUrl(u)
    }
    link?.let { u -> dev.xito.player.ui.components.LinkSheet(u, { link = null; onOpenUrl(u) }, { link = null }) }
}

@Composable
private fun ActionCard(icon: ImageVector, title: String, text: String, container: Color, content: Color, modifier: Modifier, onClick: () -> Unit) {
    Column(modifier.aspectRatio(1.05f).clip(RoundedCornerShape(36.dp)).background(container).bouncyClick(onClick = onClick).padding(18.dp)) {
        Box(Modifier.size(56.dp).clip(remember { scallopShape(8, 0.07f) }).background(content), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(28.dp), tint = container)
        }
        Box(Modifier.weight(1f))
        Text(title, style = MaterialTheme.typography.titleLarge, color = content, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(text, style = MaterialTheme.typography.bodySmall, color = content.copy(alpha = 0.75f), minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun UrlDialog(onDismiss: () -> Unit, onOpen: (String) -> Unit) {
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    // Si ya hay un enlace copiado, se pone solo.
    var url by remember { mutableStateOf(clipboard.getText()?.text?.trim()?.takeIf { it.startsWith("http://") || it.startsWith("https://") }.orEmpty()) }
    val valid = url.trim().contains("://")
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.Link, null) },
        title = { Text(I18n.L("Abrir enlace de red")) },
        text = {
            Column {
            Text(I18n.L("YouTube, emisiones en directo y más de mil webs. Desde ahí también puedes descargarlo."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Gap(10.dp)
            OutlinedTextField(
                url, { url = it }, Modifier.fillMaxWidth(), placeholder = { Text("https://…") }, singleLine = true, shape = RoundedCornerShape(18.dp),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { if (valid) onOpen(url.trim()) }),
                trailingIcon = {
                    if (url.isNotEmpty()) IconButton({ url = "" }) { Icon(Icons.Rounded.Close, I18n.L("Borrar")) }
                    else IconButton({ clipboard.getText()?.text?.trim()?.let { url = it } }) { Icon(Icons.Rounded.ContentPaste, I18n.L("Pegar")) }
                },
            )
            Gap(8.dp)
            androidx.compose.material3.AssistChip(
                onClick = { clipboard.getText()?.text?.trim()?.let { url = it } },
                label = { Text(I18n.L("Pegar del portapapeles")) },
                leadingIcon = { Icon(Icons.Rounded.ContentPaste, null, Modifier.size(18.dp)) },
            )
            }
        },
        confirmButton = { TextButton({ onOpen(url.trim()) }, enabled = valid) { Text(I18n.L("Reproducir")) } },
        dismissButton = { TextButton(onDismiss) { Text(I18n.L("Cancelar")) } },
    )
}

// --------------------------------------------------------------------------------- Ajustes

@Composable
private fun Group(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(28.dp)), verticalArrangement = Arrangement.spacedBy(2.dp), content = content)
}

@Composable
private fun GroupItem(onClick: (() -> Unit)? = null, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.surfaceContainer)
        .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(horizontal = 18.dp, vertical = 14.dp), content = content)
}

@Composable
private fun SwitchItem(title0: String, text0: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    val title = I18n.L(title0); val text = I18n.L(text0)
    Row(
        Modifier.fillMaxWidth().settingFocus(title0).clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.surfaceContainer)
            .clickable(enabled = enabled) { onChange(!checked) }.padding(horizontal = 18.dp, vertical = 12.dp).graphicsLayer { alpha = if (enabled) 1f else 0.45f },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked, onChange, enabled = enabled)
    }
}

@Composable
private fun ChoiceItem(title0: String, text0: String?, options0: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    val title = I18n.L(title0); val text = text0?.let { I18n.L(it) }; val options = options0.map { I18n.L(it) }
    GroupItem(modifier = Modifier.settingFocus(title0)) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        if (text != null) Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Gap(10.dp)
        ConnectedButtons(options, selected, onSelect, Modifier.fillMaxWidth())
    }
}

/** Secciones de Ajustes: icono, color del icono y nombre. */
private enum class Section(val icon: ImageVector, val tint: Long, val title: String, val summary: String, val keywords: String = "") {
    LOOK(Icons.Rounded.Palette, 0xFF7C5CFF, I18n.L("Apariencia"), I18n.L("Tema, colores, tamaño, negro puro"), "tamaño de letra fuente texto oscuro claro amoled diseño tablet pestaña densidad compacta interfaz"),
    VIDEO(Icons.Rounded.Movie, 0xFF3D6BFF, I18n.L("Reproductor de vídeo"), I18n.L("Imagen, giro, velocidad, salir"), "rotación orientación controles reanudar flotante pip tiempo restante"),
    GESTURES(Icons.Rounded.TouchApp, 0xFF00A3C4, I18n.L("Gestos"), I18n.L("Deslizar, doble toque, zoom"), "teclado atajos teclas brillo volumen pellizcar acelerar"),
    SKIP(Icons.Rounded.SkipNext, 0xFFE0409A, I18n.L("Intros y anuncios"), I18n.L("Saltar intro, siguiente vídeo, SponsorBlock"), "créditos episodio serie patrocinios automático"),
    MUSIC(Icons.Rounded.LibraryMusic, 0xFF19C37D, I18n.L("Música"), I18n.L("Fundido, silencios, auriculares, YouTube Music"), "crossfade espectro cola audios cortos sin música volumen silenciar auriculares shorts vídeos historial mezcla"),
    LYRICS(Icons.Rounded.Lyrics, 0xFFE0A100, I18n.L("Letras"), I18n.L("Búsqueda, estilo, traducción, tamaño"), "lrc letras traducir karaoke palabra desenfoque"),
    INTERNET(Icons.Rounded.Public, 0xFFFF7A1A, I18n.L("Internet y YouTube"), I18n.L("Calidad, descargas, yt-dlp"), "youtube enlaces descargar mp3"),
    RECOGNIZE(Icons.Rounded.MusicNote, 0xFFE5484D, I18n.L("Reconocer canciones"), I18n.L("En vídeos, con Shazam"), "shazam qué canción reconocer"),
    REMOTE(Icons.Rounded.Devices, 0xFF19C37D, I18n.L("Control remoto web"), I18n.L("Controla la música desde una tablet u ordenador"), "remoto web tablet ordenador navegador localhost pin qr mando control wifi"),
    DEVICES(Icons.Rounded.Groups, 0xFF3D6BFF, I18n.L("Tus dispositivos y Jam"), I18n.L("Pasar la música a otro dispositivo, escuchar en grupo"), "jam grupo juntos amigos fiesta pasar música vincular móvil ordenador tele cola continuar"),
    VOICE(Icons.Rounded.Mic, 0xFF8E6E53, I18n.L("Asistente de voz"), I18n.L("Órdenes manos libres"), "micrófono cero órdenes voz"),
    HIDDEN(Icons.Rounded.Science, 0xFF5865F2, I18n.L("Funciones ocultas"), I18n.L("Integración con Discord"), "discord rich presence estado oculto rpc"),
    CAR(Icons.Rounded.DirectionsCar, 0xFFE31937, I18n.L("En el coche"), I18n.L("Bluetooth, pantalla del coche, Tesla"), "coche tesla bluetooth carplay android auto pantalla carátula marca de agua"),
    SOUND(Icons.Rounded.GraphicEq, 0xFF1F9D6B, I18n.L("Calidad y sonido"), I18n.L("Hardware, sincronización, ecualizador"), "retraso audio bluetooth calidad decodificación"),
    SUBS(Icons.Rounded.Subtitles, 0xFF7AA51C, I18n.L("Subtítulos"), I18n.L("Tamaño, fondo, idioma preferido"), "subtítulos negrita"),
    LANGUAGE(Icons.Rounded.Language, 0xFF3D6BFF, I18n.L("Idioma de la app"), I18n.L("Idioma y tutorial"), "inglés español idioma tutorial"),
    DATA(Icons.Rounded.DataSaverOn, 0xFF00A86B, I18n.L("Ahorro de datos"), I18n.L("Gastar menos con datos móviles"), "datos móviles consumo megas calidad baja tarifa wifi"),
    NOTIFY(Icons.Rounded.Notifications, 0xFFFF5C8A, I18n.L("Notificaciones"), I18n.L("Versiones, novedades, seguir viendo"), "avisos notificar recordatorio descargas nuevos"),
    UPDATES(Icons.Rounded.SystemUpdate, 0xFF19C37D, I18n.L("Actualizaciones"), I18n.L("Versión y novedades"), "actualizar versión"),
    ABOUT(Icons.Rounded.Info, 0xFF8A8A8A, I18n.L("Acerca de"), I18n.L("Motor, licencias"), "vlc licencias pixelplayer"),
}

/**
 * Lista que recuerda hasta dónde estaba deslizada: al volver de una sección y también si se cierra la app
 * (se guarda en el móvil).
 */
@Composable
private fun rememberRememberedList(key: String): androidx.compose.foundation.lazy.LazyListState {
    val st = rememberSaveable(key, saver = androidx.compose.foundation.lazy.LazyListState.Saver) {
        val saved = Prefs.getString("scroll_$key")?.split(':')
        androidx.compose.foundation.lazy.LazyListState(saved?.getOrNull(0)?.toIntOrNull() ?: 0, saved?.getOrNull(1)?.toIntOrNull() ?: 0)
    }
    LaunchedEffect(st) {
        androidx.compose.runtime.snapshotFlow { st.firstVisibleItemIndex to st.firstVisibleItemScrollOffset }.collectLatest { (i, o) ->
            kotlinx.coroutines.delay(400)
            Prefs.putString("scroll_$key", "$i:$o")
        }
    }
    return st
}

/** Órdenes a Ajustes desde fuera (tocar otra vez la pestaña: volver a la lista). */
object SettingsNav {
    val home = kotlinx.coroutines.flow.MutableStateFlow(0)
    fun toHome() { home.value++ }
}

/** El ajuste que se ha buscado: al abrir su sección, se va hasta él y se ilumina un momento. */
private val LocalSettingFocus = androidx.compose.runtime.compositionLocalOf<String?> { null }

/** Lleva hasta el ajuste buscado y lo ilumina. */
@Composable
private fun Modifier.settingFocus(title0: String): Modifier {
    val focus = LocalSettingFocus.current
    if (focus == null || focus != title0) return this
    val req = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
    val glow = remember { Animatable(0f) }
    LaunchedEffect(focus) {
        kotlinx.coroutines.delay(380) // que termine de entrar la sección
        runCatching { req.bringIntoView() }
        repeat(2) { glow.animateTo(1f, tween(260)); glow.animateTo(0.15f, tween(420)) }
        glow.animateTo(0f, tween(600))
    }
    val c = MaterialTheme.colorScheme.primary
    return this.bringIntoViewRequester(req).drawWithContent { drawContent(); drawRect(c.copy(alpha = 0.22f * glow.value)) }
}

@Composable
fun SettingsTab(bottomPad: Dp) {
    // La sección abierta se recuerda aunque se cierre la app (al volver, sigues en ella).
    var section by rememberSaveable {
        mutableStateOf(Prefs.getString("lastSettings")?.takeIf { n -> n.isNotBlank() && runCatching { Section.valueOf(n) }.isSuccess && (n != "HIDDEN" || Prefs.getString("hidden") == "1") })
    }
    LaunchedEffect(section) { Prefs.putString("lastSettings", section.orEmpty()) }
    // El ajuste buscado (se olvida al salir de la sección).
    var focus by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(section) { if (section == null) focus = null }
    val toHome by SettingsNav.home.collectAsState()
    var seenHome by rememberSaveable { mutableIntStateOf(toHome) }
    LaunchedEffect(toHome) { if (toHome != seenHome) { seenHome = toHome; section = null } }
    // Cada pantalla (la lista y cada sección) conserva su estado y su desplazamiento al ir y volver.
    val holder = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    // Tablet: lista de secciones a la izquierda y la sección abierta a la derecha.
    if (LocalWide.current) {
        val sec = section?.let { runCatching { Section.valueOf(it) }.getOrNull() } ?: Section.LOOK
        Row(Modifier.fillMaxSize()) {
            Box(Modifier.weight(0.42f)) { SettingsHome(bottomPad, selected = sec) { s, f -> focus = f; section = s.name } }
            Box(Modifier.weight(0.58f)) {
                AnimatedContent(sec, transitionSpec = { (fadeIn(tween(220)) + slideInHorizontally(tween(300)) { it / 10 }) togetherWith fadeOut(tween(120)) }, label = "settingsWide") { s ->
                    holder.SaveableStateProvider(s.name) { CompositionLocalProvider(LocalSettingFocus provides focus) { SettingsPage(s, bottomPad, showBack = false) {} } }
                }
            }
        }
        return
    }
    BackHandler(enabled = section != null) { section = null }
    AnimatedContent(
        section,
        transitionSpec = {
            val forward = targetState != null
            (slideInHorizontally(tween(320)) { if (forward) it / 4 else -it / 4 } + fadeIn(tween(220))) togetherWith
                (slideOutHorizontally(tween(320)) { if (forward) -it / 4 else it / 4 } + fadeOut(tween(160)))
        },
        label = "settings",
    ) { name ->
        val sec = name?.let { runCatching { Section.valueOf(it) }.getOrNull() }
        holder.SaveableStateProvider(sec?.name ?: "home") {
            if (sec == null) SettingsHome(bottomPad) { s, f -> focus = f; section = s.name }
            else CompositionLocalProvider(LocalSettingFocus provides focus) { SettingsPage(sec, bottomPad) { section = null } }
        }
    }
}

@Composable
private fun SettingsHome(bottomPad: Dp, selected: Section? = null, onOpen: (Section, String?) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    // Grupos de secciones, para no tener una lista larga sin orden.
    val groups = listOf(
        "Personalizar" to listOf(Section.LOOK, Section.LANGUAGE),
        "Ver vídeos" to listOf(Section.VIDEO, Section.GESTURES, Section.SKIP, Section.SUBS),
        "Escuchar música" to listOf(Section.MUSIC, Section.LYRICS, Section.RECOGNIZE),
        "Sonido e internet" to listOf(Section.SOUND, Section.INTERNET, Section.DEVICES, Section.REMOTE, Section.VOICE),
        "Sistema" to listOf(Section.NOTIFY, Section.UPDATES, Section.ABOUT),
    ) + (if (Prefs.getString("hidden") == "1") listOf("Ocultas" to listOf(Section.HIDDEN)) else emptyList())
    val q = query.trim()
    val shown = if (q.isEmpty()) groups else listOf("Resultados" to Section.entries.filter { it != Section.HIDDEN || Prefs.getString("hidden") == "1" }.filter { sec ->
        listOf(sec.title, sec.summary, sec.keywords).any { I18n.L(it).contains(q, true) || it.contains(q, true) }
    })
    // Cada opción por separado (como el índice de ajustes de Echo Music): toca y se abre su sección.
    val options = if (q.isEmpty()) emptyList() else SETTINGS_INDEX.filter { (t, d, _) ->
        I18n.L(t).contains(q, true) || t.contains(q, true) || (d.isNotEmpty() && (I18n.L(d).contains(q, true) || d.contains(q, true)))
    }.mapNotNull { (t, d, sec) -> runCatching { Section.valueOf(sec) }.getOrNull()?.let { Triple(t, d, it) } }.take(40)
    LazyColumn(Modifier.fillMaxSize(), rememberRememberedList("settingsHome"), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = bottomPad), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        item { ScreenHeader(I18n.L("Ajustes")) }
        item {
            OutlinedTextField(
                query, { query = it }, Modifier.fillMaxWidth().padding(bottom = 6.dp), singleLine = true, shape = RoundedCornerShape(28.dp),
                placeholder = { Text(I18n.L("Buscar un ajuste")) }, leadingIcon = { Icon(Icons.Rounded.Search, null) },
                trailingIcon = { if (query.isNotEmpty()) IconButton({ query = "" }) { Icon(Icons.Rounded.Close, I18n.L("Borrar")) } },
            )
        }
        shown.forEach { (title, secs) ->
            if (secs.isEmpty()) { if (options.isEmpty()) item(key = "empty") { Text(I18n.L("Sin resultados"), Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }; return@forEach }
            item(key = "g:$title") { Text(I18n.L(title), Modifier.padding(start = 8.dp, top = 14.dp, bottom = 6.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary) }
            itemsIndexed(secs, key = { _, sec -> "s:" + sec.name }) { i, sec ->
                val first = i == 0; val last = i == secs.lastIndex
                Row(
                    Modifier.fillMaxWidth().animateItem()
                        .clip(RoundedCornerShape(topStart = if (first) 28.dp else 8.dp, topEnd = if (first) 28.dp else 8.dp, bottomStart = if (last) 28.dp else 8.dp, bottomEnd = if (last) 28.dp else 8.dp))
                        .background(if (sec == selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer).bouncyClick { onOpen(sec, null) }.padding(horizontal = 14.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(Color(sec.tint).copy(alpha = 0.22f)), contentAlignment = Alignment.Center) {
                        Icon(sec.icon, null, tint = Color(sec.tint))
                    }
                    Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                        Text(I18n.L(sec.title), style = MaterialTheme.typography.titleMedium)
                        Text(I18n.L(sec.summary), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (options.isNotEmpty()) {
            item(key = "o:head") { Text(I18n.L("Opciones"), Modifier.padding(start = 8.dp, top = 14.dp, bottom = 6.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary) }
            itemsIndexed(options, key = { _, o -> "o:" + o.third.name + o.first }) { i, (t, d, sec) ->
                val first = i == 0; val last = i == options.lastIndex
                Row(
                    Modifier.fillMaxWidth().animateItem()
                        .clip(RoundedCornerShape(topStart = if (first) 28.dp else 8.dp, topEnd = if (first) 28.dp else 8.dp, bottomStart = if (last) 28.dp else 8.dp, bottomEnd = if (last) 28.dp else 8.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainer).bouncyClick { onOpen(sec, t) }.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(sec.icon, null, Modifier.size(22.dp), tint = Color(sec.tint))
                    Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                        Text(I18n.L(t), style = MaterialTheme.typography.titleSmall)
                        Text(I18n.L(sec.title) + if (d.isNotEmpty()) " · " + I18n.L(d) else "", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun SettingsPage(sec: Section, bottomPad: Dp, showBack: Boolean = true, onBack: () -> Unit) {
    val s by Prefs.settings.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val canDynamic = Build.VERSION.SDK_INT >= 31
    val dynamic = s.dynamicColor && canDynamic
    LazyColumn(Modifier.fillMaxSize(), rememberRememberedList("settings_" + sec.name), contentPadding = PaddingValues(bottom = bottomPad)) {
        item {
            Column(Modifier.statusBarsPadding().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 12.dp)) {
                if (showBack) { ExpressiveIconButton(Icons.AutoMirrored.Rounded.ArrowBack, onBack, description = I18n.L("Atrás")); Gap(14.dp) } else Gap(40.dp)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(48.dp).clip(remember { scallopShape(8, 0.08f) }).background(Color(sec.tint)), contentAlignment = Alignment.Center) { Icon(sec.icon, null, tint = Color.White) }
                    Text(I18n.L(sec.title), Modifier.padding(start = 14.dp), style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
                }
            }
        }
        item {
            Group {
                when (sec) {
                    Section.LOOK -> {
                        ChoiceItem(I18n.L("Tema"), null, listOf(I18n.L("Sistema"), I18n.L("Claro"), I18n.L("Oscuro")), s.themeMode) { v -> Prefs.update { it.copy(themeMode = v) } }
                        ChoiceItem(I18n.L("Tamaño de la interfaz"), I18n.L("Todo un poco más pequeño (cabe más) o más grande"), listOf(I18n.L("Compacta"), I18n.L("Normal"), I18n.L("Amplia")), s.uiDensity) { v -> Prefs.update { it.copy(uiDensity = v) } }
                        SwitchItem(I18n.L("Negro puro"), I18n.L("Fondo totalmente negro en el tema oscuro (pantallas AMOLED)"), s.amoled) { v -> Prefs.update { it.copy(amoled = v) } }
                        SwitchItem(I18n.L("Colores del fondo de pantalla"), if (canDynamic) I18n.L("Material You: la app se tiñe con tu fondo") else I18n.L("Disponible a partir de Android 12"), dynamic, canDynamic) { v -> Prefs.update { it.copy(dynamicColor = v) } }
                        GroupItem {
                            Text(I18n.L("Color de la app"), style = MaterialTheme.typography.titleSmall)
                            Text(if (dynamic) I18n.L("Desactiva los colores del fondo para elegir uno") else I18n.L("Elige el color base de la paleta"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Gap(12.dp)
                            Row(Modifier.horizontalScroll(rememberScrollState()).graphicsLayer { alpha = if (dynamic) 0.4f else 1f }, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                SeedColors.forEach { c -> Swatch(Color(c), !dynamic && s.seed == c, !dynamic) { Prefs.update { it.copy(seed = c) } } }
                            }
                            Gap(14.dp)
                            Row(Modifier.horizontalScroll(rememberScrollState()).graphicsLayer { alpha = if (dynamic) 0.4f else 1f }, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                PaletteStyles.forEachIndexed { i, (name, _) ->
                                    FilterChip(selected = s.paletteStyle == i, enabled = !dynamic, onClick = { Prefs.update { it.copy(paletteStyle = i) } }, label = { Text(name) })
                                }
                            }
                        }
                        AppIconPicker()
                        SwitchItem(I18n.L("Liquid Glass"), I18n.L("Barras y botones flotantes de cristal que dejan ver, desenfocado, lo que hay detrás"), s.liquidGlass) { v -> Prefs.update { it.copy(liquidGlass = v) } }
                        if (s.liquidGlass) SwitchItem(I18n.L("Brillo que sigue al móvil"), I18n.L("El reflejo del cristal se mueve un poco al inclinar el teléfono"), s.glassTilt) { v -> Prefs.update { it.copy(glassTilt = v) } }
                        ChoiceItem(I18n.L("Fondo del reproductor"), null, listOf(I18n.L("Degradado"), I18n.L("Carátula viva")), s.playerBg) { v -> Prefs.update { it.copy(playerBg = v) } }
                        SwitchItem(I18n.L("Colores vivos"), I18n.L("Tonos más intensos y botones que resaltan más"), s.vivid) { v -> Prefs.update { it.copy(vivid = v) } }
                        SeekStylePicker(s.seekStyle)
                        SwitchItem(I18n.L("Colores de la carátula"), I18n.L("El reproductor de música toma los colores del disco"), s.artColors) { v -> Prefs.update { it.copy(artColors = v) } }
                        GroupItem(modifier = Modifier.settingFocus("Al abrir la app")) {
                            Text(I18n.L("Al abrir la app"), style = MaterialTheme.typography.titleSmall)
                            Text(I18n.L("La pantalla que sale nada más abrir ZeroPlayer"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Gap(10.dp)
                            // Valores guardados: 0 vídeos · 1 música · 2 explorar · 3 donde lo dejaste · 4… secciones · 8 Inicio.
                            val starts = listOf(8 to "Inicio", 3 to "Donde lo dejaste", 0 to "Vídeos", 1 to "Música", 2 to "Explorar", 4 to "YouTube Music", 5 to "YouTube", 6 to "TV y radio", 7 to "Almacenamiento")
                            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                starts.forEach { (v, name) -> FilterChip(selected = s.startTab == v, onClick = { Prefs.update { it.copy(startTab = v) } }, label = { Text(I18n.L(name)) }) }
                            }
                        }
                    }
                    Section.VIDEO -> {
                        ChoiceItem(I18n.L("Al salir del vídeo"), I18n.L("Qué pasa si vas al inicio o cambias de app mientras se reproduce"), listOf(I18n.L("Flotante"), I18n.L("Solo sonido"), I18n.L("Pausar")), s.onLeave) { v -> Prefs.update { it.copy(onLeave = v) } }
                        SwitchItem(I18n.L("Girar los vídeos solos"), I18n.L("El vídeo gira al girar el móvil, aunque tengas el giro automático desactivado"), s.autoRotate) { v -> Prefs.update { it.copy(autoRotate = v) } }
                        if (!s.autoRotate) ChoiceItem(I18n.L("Giro de pantalla"), null, listOf(I18n.L("Según el vídeo"), I18n.L("Libre"), I18n.L("Horizontal")), s.orientation) { v -> Prefs.update { it.copy(orientation = v) } }
                        ChoiceItem(I18n.L("Imagen al abrir un vídeo"), null, listOf(I18n.L("Ajustar"), I18n.L("Recortar"), I18n.L("Estirar")), s.defaultScale.coerceIn(0, 2)) { v -> Prefs.update { it.copy(defaultScale = v) } }
                        GroupItem {
                            Text(I18n.L("Velocidad predeterminada"), style = MaterialTheme.typography.titleSmall)
                            Gap(10.dp)
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                SPEEDS.forEachIndexed { i, v -> FilterChip(selected = s.defaultSpeed == i, onClick = { Prefs.update { it.copy(defaultSpeed = i) }; Player.setSpeed(v) }, label = { Text(if (v == 1f) I18n.L("Normal") else "${v}×") }) }
                            }
                        }
                        ChoiceItem(I18n.L("Ocultar los controles"), I18n.L("Tiempo sin tocar la pantalla"), listOf("4 s", "6 s", "10 s"), s.controlsTimeout) { v -> Prefs.update { it.copy(controlsTimeout = v) } }
                        SwitchItem(I18n.L("Mostrar tiempo restante"), I18n.L("En lugar de la duración total"), s.showRemaining) { v -> Prefs.update { it.copy(showRemaining = v) } }
                        SwitchItem(I18n.L("Reanudar vídeos"), I18n.L("Continúa cada vídeo donde lo dejaste"), s.resume) { v -> Prefs.update { it.copy(resume = v) } }
                    }
                    Section.GESTURES -> {
                        // 2.26: atajos con teclado físico.
                        GroupItem(onClick = { dev.xito.player.features.HardKeys.help.value = true }) {
                            Text(I18n.L("Atajos de teclado"), style = MaterialTheme.typography.titleSmall)
                            Text(I18n.L("Con un teclado conectado (Bluetooth o USB) controlas la música y los vídeos con las teclas"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        ChoiceItem(I18n.L("Deslizar de lado"), I18n.L("Qué hace arrastrar el dedo a izquierda o derecha"), listOf(I18n.L("Avanzar"), I18n.L("Cambiar vídeo"), I18n.L("Nada")), s.swipeAction) { v -> Prefs.update { it.copy(swipeAction = v) } }
                        SwitchItem(I18n.L("Brillo deslizando"), I18n.L("Arriba y abajo en la mitad izquierda"), s.gestureBrightness) { v -> Prefs.update { it.copy(gestureBrightness = v) } }
                        SwitchItem(I18n.L("Volumen deslizando"), I18n.L("Arriba y abajo en la mitad derecha"), s.gestureVolume) { v -> Prefs.update { it.copy(gestureVolume = v) } }
                        SwitchItem(I18n.L("Zoom con dos dedos"), I18n.L("Pellizca para acercar y arrastra con dos dedos para mover"), s.pinchZoom) { v -> Prefs.update { it.copy(pinchZoom = v) } }
                        SwitchItem(I18n.L("Doble toque para saltar"), I18n.L("En los lados de la pantalla. Si lo quitas, el doble toque pausa"), s.doubleTapSeek) { v -> Prefs.update { it.copy(doubleTapSeek = v) } }
                        ChoiceItem(I18n.L("Salto con doble toque"), null, listOf("5 s", "10 s", "15 s", "30 s"), listOf(5, 10, 15, 30).indexOf(s.seekStep).coerceAtLeast(0)) { v -> Prefs.update { it.copy(seekStep = listOf(5, 10, 15, 30)[v]) } }
                        SwitchItem(I18n.L("Mantener pulsado para acelerar"), I18n.L("Mientras dejas el dedo en la pantalla"), s.holdSpeed) { v -> Prefs.update { it.copy(holdSpeed = v) } }
                        ChoiceItem(I18n.L("Velocidad al mantener pulsado"), null, listOf("1,5×", "2×", "3×"), s.holdRate) { v -> Prefs.update { it.copy(holdRate = v) } }
                    }
                    Section.SKIP -> {
                        ChoiceItem(I18n.L("Omitir intros"), I18n.L("Se detectan solas comparando episodios, por los capítulos del archivo o marcándolas una vez por serie (menú ⋮ del vídeo)"), listOf(I18n.L("Botón"), I18n.L("Automáticamente"), I18n.L("No")), s.skipIntro) { v -> Prefs.update { it.copy(skipIntro = v) } }
                        SwitchItem(I18n.L("Omitir créditos automáticamente"), I18n.L("Al empezar los créditos pasa ya al siguiente episodio, sin cuenta atrás"), s.skipCredits) { v -> Prefs.update { it.copy(skipCredits = v) } }
                        ChoiceItem(I18n.L("Aviso de siguiente vídeo"), I18n.L("Cuánto antes del final aparece. También sale al llegar a los créditos"), listOf(I18n.L("No"), "10 s", "20 s", "30 s", "60 s"), listOf(0, 10, 20, 30, 60).indexOf(s.nextSeconds).coerceAtLeast(0)) { v -> Prefs.update { it.copy(nextSeconds = listOf(0, 10, 20, 30, 60)[v]) } }
                        SwitchItem(I18n.L("Pasar solo al siguiente"), I18n.L("Al acabar la cuenta atrás de 10 segundos"), s.autoNext) { v -> Prefs.update { it.copy(autoNext = v) } }
                        SwitchItem(I18n.L("SponsorBlock en YouTube"), I18n.L("Salta solos los tramos que marca la comunidad"), s.sponsorBlock) { v -> Prefs.update { it.copy(sponsorBlock = v) } }
                        SwitchItem(I18n.L("Radio al acabar (YouTube Music)"), I18n.L("Cuando se acaba la cola, sigue sonando música parecida"), s.ytmAutoRadio) { v -> Prefs.update { it.copy(ytmAutoRadio = v) } }
                        ChoiceItem(I18n.L("Calidad al enviar a la tele"), I18n.L("Chromecast y otros: más calidad gasta más wifi y batería"), listOf(I18n.L("Ahorro"), I18n.L("Normal"), I18n.L("Alta")), s.castQuality) { v -> Prefs.update { it.copy(castQuality = v) } }
                        GroupItem {
                            Text(I18n.L("Qué saltar"), style = MaterialTheme.typography.titleSmall)
                            Gap(8.dp)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                SponsorBlock.CATEGORIES.forEachIndexed { i, (_, label) ->
                                    val on = s.sbCategories and (1 shl i) != 0
                                    FilterChip(selected = on, enabled = s.sponsorBlock, onClick = { Prefs.update { it.copy(sbCategories = it.sbCategories xor (1 shl i)) } }, label = { Text(I18n.L(label)) })
                                }
                            }
                            Gap(8.dp)
                            Text(I18n.L("Usa datos de SponsorBlock: sponsor.ajay.app"),
                                Modifier.clickable { runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(SponsorBlock.SITE))) } },
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                    Section.MUSIC -> {
                        ChoiceItem(I18n.L("Fundido entre canciones"), I18n.L("Una canción se mezcla con la siguiente al terminar"), listOf(I18n.L("No"), "3 s", "6 s", "10 s"), listOf(0, 3, 6, 10).indexOf(s.crossfade).coerceAtLeast(0)) { v -> Prefs.update { it.copy(crossfade = listOf(0, 3, 6, 10)[v]) } }
                        SwitchItem(I18n.L("Saltar silencios"), I18n.L("Se salta el silencio al principio y al final de las canciones"), s.skipSilence) { v -> Prefs.update { it.copy(skipSilence = v) } }
                        ChoiceItem(I18n.L("Analizador de espectro"), I18n.L("En el reproductor. Toca el analizador para cambiar de estilo"), listOf(I18n.L("No"), I18n.L("Barras"), I18n.L("Ondas")), s.visualizer) { v -> Prefs.update { it.copy(visualizer = v) } }
                        SwitchItem(I18n.L("Recordar la última cola"), I18n.L("Al abrir la app, deja lista la música donde la dejaste"), s.restoreQueue) { v -> Prefs.update { it.copy(restoreQueue = v) } }
                        SwitchItem(I18n.L("Ocultar audios cortos"), I18n.L("No muestra notas de voz ni audios de menos de 30 segundos"), s.hideShort) { v -> Prefs.update { it.copy(hideShort = v) }; scope.launch { dev.xito.player.data.MediaRepo.refresh(context) } }
                        SwitchItem(I18n.L("Letra en lugar de la carátula"), I18n.L("Oculta la carátula del reproductor de música y enseña la letra"), s.hideArt) { v -> Prefs.update { it.copy(hideArt = v) } }
                        run {
                            val ctx = androidx.compose.ui.platform.LocalContext.current
                            val mic = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { ok -> if (ok) Prefs.update { it.copy(coverBeat = true) } }
                            SwitchItem(I18n.L("Carátula al ritmo de la música"), I18n.L("La carátula da un saltito con cada golpe de los graves (usa el permiso de micrófono para oír lo que suena, no graba nada)"), s.coverBeat) { v ->
                                if (v && androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) mic.launch(android.Manifest.permission.RECORD_AUDIO)
                                else Prefs.update { it.copy(coverBeat = v) }
                            }
                        }
                        SwitchItem(I18n.L("Pausar al silenciar"), I18n.L("Si bajas el volumen del todo se pausa, y al subirlo sigue"), s.pauseOnMute) { v -> Prefs.update { it.copy(pauseOnMute = v) } }
                        SwitchItem(I18n.L("Seguir al conectar los auriculares"), I18n.L("Si se pausó al quitarlos, vuelve a sonar al conectarlos (cable o Bluetooth)"), s.resumeOnHeadphones) { v -> Prefs.update { it.copy(resumeOnHeadphones = v) } }
                        SwitchItem(I18n.L("Ocultar vídeos en YouTube Music"), I18n.L("En el inicio, Explorar y la búsqueda solo salen canciones"), s.ytmHideVideos) { v -> Prefs.update { it.copy(ytmHideVideos = v) } }
                        SwitchItem(I18n.L("Ocultar Shorts en YouTube Music"), I18n.L("Quita los vídeos cortos de menos de un minuto"), s.ytmHideShorts) { v -> Prefs.update { it.copy(ytmHideShorts = v) } }
                        // ListenBrainz: historial de lo que escuchas en tu cuenta (como en Echo Music).
                        GroupItem {
                            val lbStatus by dev.xito.player.features.Scrobbler.status.collectAsState()
                            var lbOn by remember { mutableStateOf(Prefs.getString("lbOn") == "1") }
                            var lbToken by remember { mutableStateOf(Prefs.getString("lbToken").orEmpty()) }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(I18n.L("ListenBrainz"), style = MaterialTheme.typography.titleSmall)
                                    Text(I18n.L("Guarda en tu cuenta de listenbrainz.org lo que escuchas (historial y estadísticas). Pega tu token de listenbrainz.org → Configuración."),
                                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                androidx.compose.material3.Switch(lbOn, { v -> lbOn = v; Prefs.putString("lbOn", if (v) "1" else "0"); if (v && lbToken.isNotBlank()) dev.xito.player.features.Scrobbler.check { _, _ -> } })
                            }
                            if (lbOn) {
                                Gap(8.dp)
                                OutlinedTextField(lbToken, { lbToken = it.trim(); Prefs.putString("lbToken", lbToken); if (lbToken.length >= 30) dev.xito.player.features.Scrobbler.check { _, _ -> } },
                                    Modifier.fillMaxWidth(), singleLine = true, shape = RoundedCornerShape(18.dp), label = { Text(I18n.L("Token de ListenBrainz")) },
                                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation())
                                if (lbStatus.isNotBlank()) Text(lbStatus, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                        val blocked by dev.xito.player.features.ArtistBlock.artists.collectAsState()
                        LaunchedEffect(Unit) { dev.xito.player.features.ArtistBlock.list() }
                        GroupItem {
                            Text(I18n.L("Artistas bloqueados"), style = MaterialTheme.typography.titleSmall)
                            Text(if (blocked.isEmpty()) I18n.L("Ninguno. Para bloquear uno: menú ⋮ de una canción → «No recomendar a …»") else I18n.L("No salen en YouTube Music, las radios, las mezclas ni Music Flow. Toca uno para quitarlo."),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (blocked.isNotEmpty()) androidx.compose.foundation.layout.FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                blocked.forEach { a -> androidx.compose.material3.InputChip(true, { dev.xito.player.features.ArtistBlock.unblock(a) }, label = { Text(a) },
                                    trailingIcon = { Icon(Icons.Rounded.Close, I18n.L("Quitar"), Modifier.size(18.dp)) }) }
                            }
                        }
                        val history by dev.xito.player.features.MusicHistory.items.collectAsState()
                        GroupItem({ dev.xito.player.features.MusicHistory.clear() }) {
                            Text(I18n.L("Borrar historial de escucha"), style = MaterialTheme.typography.titleSmall)
                            Text(I18n.L("Se usa para «Tu mezcla» y «Escuchado hace poco». Solo se guarda en este móvil. {0} canciones", history.size.toString()), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Section.LYRICS -> {
                        SwitchItem(I18n.L("Buscar letras en internet"), I18n.L("Letras sincronizadas de LRCLIB y, si no están, de YouTube Music. También lee archivos .lrc junto a la canción"), s.lyricsAuto) { v -> Prefs.update { it.copy(lyricsAuto = v) } }
                        ChoiceItem(I18n.L("Estilo de la letra"), I18n.L("Cómo se sigue la canción en las letras sincronizadas"), listOf(I18n.L("Por líneas"), I18n.L("Palabra a palabra"), I18n.L("Desenfoque")), s.lyricsStyle) { v -> Prefs.update { it.copy(lyricsStyle = v) } }
                        SwitchItem(I18n.L("Traducir letras"), I18n.L("Se traducen en el teléfono a tu idioma. La primera vez descarga el idioma (~30 MB)"), s.lyricsTranslate) { v -> Prefs.update { it.copy(lyricsTranslate = v) } }
                        ChoiceItem(I18n.L("Tamaño de la letra"), null, listOf(I18n.L("Pequeño"), I18n.L("Normal"), I18n.L("Grande")), s.lyricsSize) { v -> Prefs.update { it.copy(lyricsSize = v) } }
                    }
                    Section.INTERNET -> {
                        ChoiceItem(I18n.L("Calidad de vídeo en internet"), I18n.L("YouTube y otras webs. Más calidad gasta más datos"), listOf(I18n.L("Máxima"), "1080p", "720p", "480p"), s.netQuality) { v -> Prefs.update { it.copy(netQuality = v) } }
                        val version by dev.xito.player.features.Resolver.version.collectAsState()
                        var updating by remember { mutableStateOf(false) }
                        GroupItem {
                            Text(I18n.L("Motor de enlaces (yt-dlp)"), style = MaterialTheme.typography.titleSmall)
                            Text(I18n.L("Saca el vídeo de YouTube y de más de mil webs. Se actualiza solo cada día. Versión: {0}", version ?: "—"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Gap(10.dp)
                            val msg by dev.xito.player.features.Resolver.updateMessage.collectAsState()
                            msg?.let { Gap(6.dp); Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
                            Gap(10.dp)
                            ExpressiveTextButton(if (updating) I18n.L("Actualizando…") else I18n.L("Actualizar ahora"), Icons.Rounded.Refresh, {
                                if (!updating) scope.launch { updating = true; dev.xito.player.features.Resolver.update(context, force = true); updating = false }
                            }, Modifier.fillMaxWidth(), primary = false, height = 48.dp)
                            Gap(8.dp)
                            ExpressiveTextButton(I18n.L("Usar la versión diaria (si YouTube falla)"), Icons.Rounded.Refresh, {
                                if (!updating) scope.launch { updating = true; dev.xito.player.features.Resolver.update(context, force = true, nightly = true); updating = false }
                            }, Modifier.fillMaxWidth(), primary = false, height = 48.dp)
                        }
                        GroupItem {
                            Text(I18n.L("Descargas"), style = MaterialTheme.typography.titleSmall)
                            Text(I18n.L("Comparte un enlace con ZeroPlayer desde YouTube o el navegador para reproducirlo o descargarlo. Los vídeos van a Películas/ZeroPlayer y la música a Música/ZeroPlayer."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Section.RECOGNIZE -> {
                        ChoiceItem(I18n.L("Modo"), I18n.L("Reconoce con Shazam unos segundos del sonido para saber qué canción suena"), listOf(I18n.L("No"), I18n.L("A mano"), I18n.L("Automático")), s.recognize) { v -> Prefs.update { it.copy(recognize = v) } }
                        GroupItem {
                            Text(I18n.L("Clave propia de AudD (opcional)"), style = MaterialTheme.typography.titleSmall)
                            Text(I18n.L("Si pones tu clave de audd.io, también se pregunta a AudD cuando Shazam no encuentra la canción."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Gap(8.dp)
                            var token by remember { mutableStateOf(s.auddToken) }
                            OutlinedTextField(token, { token = it.trim(); Prefs.update { st -> st.copy(auddToken = token) } }, Modifier.fillMaxWidth(), singleLine = true, shape = RoundedCornerShape(18.dp), placeholder = { Text("api_token") })
                        }
                    }
                    Section.VOICE -> VoiceSettings()
                    Section.CAR -> CarSettings(s)
                    Section.HIDDEN -> HiddenSettings()
                    Section.REMOTE -> WebRemoteSettings()
                    Section.DEVICES -> {
                        GroupItem { dev.xito.player.ui.components.DevicesContent() }
                        GroupItem(onClick = { dev.xito.player.features.Jam.sheet.value = true }) {
                            Text(I18n.L("Jam"), style = MaterialTheme.typography.titleSmall)
                            Text(I18n.L("Escuchad juntos y añadid canciones"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Section.SOUND -> {
                        SwitchItem(I18n.L("Máxima calidad"), I18n.L("Sin atajos al decodificar y la mejor variante en emisiones por internet. Gasta algo más de batería y datos"), s.maxQuality) { v -> Prefs.update { it.copy(maxQuality = v) }; Player.applyEngineSettings() }
                        SwitchItem(I18n.L("Decodificación por hardware"), I18n.L("Usa el chip de vídeo del teléfono. Si un archivo falla o se ve negro, se reintenta solo por software"), s.hwAccel) { v -> Prefs.update { it.copy(hwAccel = v) } }
                        StepItem(I18n.L("Sincronización de audio"), I18n.L("Retrasa (+) o adelanta (−) el sonido en todos los archivos"), s.audioDelay) { v -> Prefs.update { it.copy(audioDelay = v) } }
                        StepItem(I18n.L("Extra con Bluetooth"), I18n.L("Se suma cuando hay auriculares o altavoz Bluetooth"), s.btDelay) { v -> Prefs.update { it.copy(btDelay = v) } }
                        var eq by remember { mutableStateOf(false) }
                        val eqState by Player.eq.collectAsState()
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.surfaceContainer).clickable { eq = true }.padding(horizontal = 18.dp, vertical = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(I18n.L("Ecualizador"), style = MaterialTheme.typography.titleSmall)
                                Text(if (eqState.enabled) I18n.L("Activado · se guarda entre sesiones") else I18n.L("Desactivado"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Icon(Icons.Rounded.GraphicEq, null, tint = MaterialTheme.colorScheme.primary)
                        }
                        if (eq) EqualizerSheet { eq = false }
                    }
                    Section.SUBS -> {
                        ChoiceItem(I18n.L("Tamaño de los subtítulos"), null, listOf(I18n.L("Pequeño"), I18n.L("Normal"), I18n.L("Grande"), I18n.L("Enorme")), s.subSize) { v -> Prefs.update { it.copy(subSize = v) }; Player.applyEngineSettings() }
                        SwitchItem(I18n.L("Fondo oscuro"), I18n.L("Una franja detrás del texto para leerlo mejor"), s.subBackground) { v -> Prefs.update { it.copy(subBackground = v) }; Player.applyEngineSettings() }
                        SwitchItem(I18n.L("Negrita"), I18n.L("Letras más gruesas"), s.subBold) { v -> Prefs.update { it.copy(subBold = v) }; Player.applyEngineSettings() }
                        ChoiceItem(I18n.L("Idioma preferido"), I18n.L("Para elegir la pista de audio y los subtítulos. Se aplica al siguiente vídeo"), listOf(I18n.L("Automático"), I18n.L("Español"), I18n.L("Inglés")), s.language) { v -> Prefs.update { it.copy(language = v) }; Player.applyEngineSettings() }
                    }
                    Section.LANGUAGE -> {
                        GroupItem {
                            Text(I18n.L("Idioma"), style = MaterialTheme.typography.titleSmall)
                            Text(I18n.L("La app se reinicia para aplicarlo"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Gap(10.dp)
                            val saved = remember { I18n.saved(context) }
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                I18n.languages.forEachIndexed { i, (_, name) ->
                                    FilterChip(selected = saved == i, onClick = { if (saved != i) I18n.change(context, i) }, label = { Text(if (i == 0) I18n.L("Automático") else name) })
                                }
                            }
                        }
                        SwitchItem(I18n.L("Ver el tutorial otra vez"), I18n.L("Al volver a abrir la app"), !s.onboarded) { v -> Prefs.update { it.copy(onboarded = !v) } }
                    }
                    Section.DATA -> {
                        ChoiceItem(I18n.L("Ahorro de datos"), I18n.L("Cuándo gastar menos datos"), listOf(I18n.L("Apagado"), I18n.L("Con datos móviles"), I18n.L("Siempre")), s.dataSaver) { v -> Prefs.update { it.copy(dataSaver = v) } }
                        val on = s.dataSaver != 0
                        GroupItem {
                            val active = remember(s.dataSaver) { dev.xito.player.features.DataSaver.active() }
                            Text(if (active) I18n.L("Ahora mismo está ahorrando datos") else if (on) I18n.L("Ahora mismo no ahorra (estás con wifi)") else I18n.L("Apagado: todo en la calidad que elijas"),
                                style = MaterialTheme.typography.titleSmall, color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                            Text(I18n.L("Con datos móviles se cuentan también las redes limitadas, como compartir internet desde otro móvil."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (on) {
                            ChoiceItem(I18n.L("Calidad máxima"), I18n.L("En YouTube, enlaces y TV en directo. Una hora de vídeo gasta unos 250 MB en 360p, 500 MB en 480p y 1 GB en 720p"), listOf("360p", "480p", "720p"), s.saverQuality) { v -> Prefs.update { it.copy(saverQuality = v) } }
                            SwitchItem(I18n.L("Solo sonido en vídeos de internet"), I18n.L("Como un podcast: casi no gasta datos. No afecta a la TV en directo"), s.saverAudioOnly) { v -> Prefs.update { it.copy(saverAudioOnly = v) } }
                            SwitchItem(I18n.L("Sin imágenes de internet"), I18n.L("No descarga carátulas ni logos de canales (se ven los que ya estaban guardados)"), s.saverImages) { v -> Prefs.update { it.copy(saverImages = v) } }
                            SwitchItem(I18n.L("Sin descargas en segundo plano"), I18n.L("Actualizaciones, motor de YouTube, listas de canales y guía esperan al wifi"), s.saverBackground) { v -> Prefs.update { it.copy(saverBackground = v) } }
                        }
                    }
                    Section.NOTIFY -> {
                        SwitchItem(I18n.L("Versión nueva"), I18n.L("Te avisa cuando sale una actualización, aunque no abras la app"), s.notifyUpdates) { v -> Prefs.update { it.copy(notifyUpdates = v) } }
                        SwitchItem(I18n.L("Vídeos y música nuevos"), I18n.L("Cuando copias o descargas archivos nuevos al teléfono"), s.notifyNewMedia) { v -> Prefs.update { it.copy(notifyNewMedia = v) } }
                        SwitchItem(I18n.L("Sigue viendo"), I18n.L("Recordatorio de un vídeo que dejaste a medias hace más de un día"), s.notifyContinue) { v -> Prefs.update { it.copy(notifyContinue = v) } }
                        SwitchItem(I18n.L("Descargas terminadas"), I18n.L("Aviso al acabar de descargar un vídeo o una canción"), s.notifyDownloads) { v -> Prefs.update { it.copy(notifyDownloads = v) } }
                        GroupItem(onClick = {
                            runCatching {
                                context.startActivity(android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName))
                            }
                        }) {
                            Text(I18n.L("Ajustes de notificaciones de Android"), style = MaterialTheme.typography.titleSmall)
                            Text(I18n.L("Sonido, vibración y permisos de cada tipo de aviso"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Section.UPDATES -> UpdateItem(s.autoUpdate)
                    Section.ABOUT -> {
                        // Tocar 7 veces la versión desbloquea las funciones ocultas.
                        var taps by remember { mutableStateOf(0) }
                        GroupItem(onClick = {
                            taps++
                            if (taps >= 7 && Prefs.getString("hidden") != "1") { Prefs.putString("hidden", "1"); Player.notices.tryEmit(I18n.L("Funciones ocultas desbloqueadas")) }
                        }) {
                            Text(I18n.L("ZeroPlayer {0}", BuildConfig.VERSION_NAME), style = MaterialTheme.typography.titleMedium)
                            // Marca: firework Innovations (antes Xito Development).
                            val darkBg = MaterialTheme.colorScheme.surface.luminance() < 0.5f
                            androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(if (darkBg) dev.xito.player.R.drawable.firework_logo_dark else dev.xito.player.R.drawable.firework_logo_light),
                                "firework Innovations", Modifier.padding(top = 8.dp).height(44.dp))
                        }
                        GroupItem {
                            Text(I18n.L("Motor de reproducción"), style = MaterialTheme.typography.titleSmall)
                            val version = remember { Player.vlcVersion }
                            Text(I18n.L("libVLC {0}, de VideoLAN (licencia LGPL 2.1). ZeroPlayer no es un producto oficial de VideoLAN ni de VLC.", version), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        GroupItem {
                            Text(I18n.L("Diseño"), style = MaterialTheme.typography.titleSmall)
                            Text(I18n.L("Estética inspirada en PixelPlayer"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Gap(8.dp)
                            ExpressiveTextButton("PixelPlayer · GitHub", Icons.AutoMirrored.Rounded.KeyboardArrowRight, {
                                runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://github.com/PixelPlayerHQ/PixelPlayer"))) }
                            }, Modifier.fillMaxWidth(), primary = false, height = 44.dp)
                        }
                        GroupItem {
                            Text(I18n.L("Diagnóstico"), style = MaterialTheme.typography.titleSmall)
                            Text(I18n.L("Si algo falla, envía este registro para saber qué ha pasado. Solo lleva los últimos fallos de la app, sin tus búsquedas, enlaces ni cuentas."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Gap(8.dp)
                            ExpressiveTextButton(I18n.L("Enviar diagnóstico"), Icons.AutoMirrored.Rounded.KeyboardArrowRight, { dev.xito.player.features.Diag.share(context) }, Modifier.fillMaxWidth(), primary = false, height = 44.dp)
                        }
                        GroupItem {
                            Text(I18n.L("Otros componentes"), style = MaterialTheme.typography.titleSmall)
                            Text(I18n.L("yt-dlp (Unlicense), FFmpeg (LGPL), Vosk (Apache 2.0), letras de LRCLIB, SponsorBlock, Google Sans Flex (SIL Open Font 1.1)."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Swatch(color: Color, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val scale by animateFloatAsState(if (selected) 1f else 0.82f, spring(0.5f, 400f), label = "swatch")
    val cookie = remember { scallopShape(8, 0.08f) }
    Box(
        Modifier.size(48.dp).graphicsLayer { scaleX = scale; scaleY = scale }.clip(if (selected) cookie else CircleShape).background(color).clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) Icon(Icons.Rounded.Check, null, tint = Color.White)
    }
}

@Composable
private fun StepItem(title0: String, text0: String, value: Int, onChange: (Int) -> Unit) {
    val title = I18n.L(title0); val text = I18n.L(text0)
    Row(
        Modifier.fillMaxWidth().settingFocus(title0).clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        ExpressiveIconButton(Icons.Rounded.Remove, { onChange((value - 25).coerceAtLeast(-2000)) }, size = 38.dp, iconSize = 20.dp, description = I18n.L("Menos"))
        Text("${value} ms", Modifier.padding(horizontal = 8.dp), style = MaterialTheme.typography.labelLarge)
        ExpressiveIconButton(Icons.Rounded.Add, { onChange((value + 25).coerceAtMost(2000)) }, size = 38.dp, iconSize = 20.dp, description = I18n.L("Más"))
    }
}

@Composable
private fun UpdateItem(auto: Boolean) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by Updater.state.collectAsState()
    GroupItem {
        Text(I18n.L("Versión {0}", BuildConfig.VERSION_NAME), style = MaterialTheme.typography.titleSmall)
        val text = when (val st = state) {
            Updater.State.Idle -> if (Updater.configured) I18n.L("Las actualizaciones llegan desde GitHub") else I18n.L("Esta copia no busca actualizaciones (se activa al compilar con GitHub Actions)")
            Updater.State.Checking -> I18n.L("Comprobando…")
            Updater.State.UpToDate -> I18n.L("Tienes la última versión")
            is Updater.State.Available -> I18n.L("Hay una versión nueva: {0}", st.version)
            is Updater.State.Downloading -> I18n.L("Descargando {0}… {1} %", st.version, (st.progress * 100).toInt())
            is Updater.State.Ready -> I18n.L("Descargada. Si el instalador no se abrió, toca Instalar")
            is Updater.State.Installing -> I18n.L("Instalando {0}…", st.version)
            is Updater.State.Failed -> st.reason
        }
        Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        (state as? Updater.State.Downloading)?.let { Gap(8.dp); WavyProgress(it.progress, playing = true) }
        if (Updater.configured) {
            Gap(10.dp)
            when (val st = state) {
                is Updater.State.Available -> ExpressiveTextButton(I18n.L("Actualizar a {0}", st.version), Icons.Rounded.SystemUpdate, { Updater.startDownload(context) }, Modifier.fillMaxWidth(), height = 48.dp)
                is Updater.State.Ready -> ExpressiveTextButton(I18n.L("Instalar"), Icons.Rounded.SystemUpdate, { Updater.install(context, st.file) }, Modifier.fillMaxWidth(), height = 48.dp)
                is Updater.State.Downloading, is Updater.State.Installing, Updater.State.Checking -> {}
                else -> {
                    ExpressiveTextButton(I18n.L("Buscar actualizaciones"), Icons.Rounded.Refresh, { scope.launch { Updater.check(manual = true) } }, Modifier.fillMaxWidth(), primary = false, height = 48.dp)
                    if (state is Updater.State.Failed) {
                        Gap(8.dp)
                        ExpressiveTextButton(I18n.L("Descargar desde la web"), Icons.Rounded.SystemUpdate, {
                            runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(Updater.webUrl()))) }
                        }, Modifier.fillMaxWidth(), primary = false, height = 48.dp)
                    }
                }
            }
        }
    }
    if (Updater.configured) {
        SwitchItem(I18n.L("Buscar al abrir la app"), I18n.L("Avisa cuando haya una versión nueva"), auto) { v -> Prefs.update { it.copy(autoUpdate = v) } }
        val s by Prefs.settings.collectAsState()
    }
}

/** Estilo de la barra de progreso, con una muestra animada de cada uno. */
@Composable
private fun SeekStylePicker(selected: Int) {
    val context = LocalContext.current
    var pending by remember { mutableStateOf(-1) }
    val mic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { _ -> if (pending >= 0) Prefs.update { it.copy(seekStyle = pending, wavy = pending != 0) }; pending = -1 }
    GroupItem(modifier = Modifier.settingFocus("Estilo de la barra")) {
        Text(I18n.L("Estilo de la barra"), style = MaterialTheme.typography.titleSmall)
        Text(I18n.L("Cómo se mueve la barra de progreso mientras suena. Latido, Barras y Osciloscopio siguen el ritmo de la música, sacado de la propia canción (las de internet, solo sin el ahorro de datos). Si no se puede, escuchan lo que suena con el permiso del micrófono (no se graba nada)"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Gap(12.dp)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            dev.xito.player.ui.components.SeekStyleNames.forEachIndexed { i, name ->
                val on = i == selected
                Column(
                    Modifier.width(116.dp).clip(RoundedCornerShape(16.dp))
                        .background(if (on) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest)
                        .border(2.dp, if (on) MaterialTheme.colorScheme.primary else Color.Transparent, RoundedCornerShape(16.dp))
                        .clickable {
                            val needMic = dev.xito.player.ui.components.seekStyleNeedsAudio(i) &&
                                ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED
                            if (needMic) { pending = i; mic.launch(Manifest.permission.RECORD_AUDIO) } else Prefs.update { it.copy(seekStyle = i, wavy = i != 0) }
                        }
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                ) {
                    dev.xito.player.ui.components.SeekStylePreview(i, Modifier.fillMaxWidth())
                    Gap(8.dp)
                    Text(I18n.L(name), style = MaterialTheme.typography.labelLarge, color = if (on) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface)
                }
            }
        }
    }
}

@Composable
private fun VoiceSettings() {
    val s by Prefs.settings.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val voice by VoiceAssistant.state.collectAsState()
    var hasModel by remember(s.voiceLang) { mutableStateOf(VoiceAssistant.hasModel(context)) }
    val mic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) Prefs.update { it.copy(voice = true) } }
    SwitchItem(I18n.L("Órdenes por voz"), I18n.L("Manos libres en el vídeo y el reproductor de música. Funciona sin internet"), s.voice) { v ->
        if (v && ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) mic.launch(Manifest.permission.RECORD_AUDIO)
        else Prefs.update { it.copy(voice = v) }
        VoiceAssistant.reset()
    }
    GroupItem {
        Text(I18n.L("Idioma de las órdenes"), style = MaterialTheme.typography.titleSmall)
        Gap(8.dp)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            I18n.languages.forEachIndexed { i, (_, name) ->
                FilterChip(selected = s.voiceLang == i, onClick = { Prefs.update { it.copy(voiceLang = i) }; VoiceAssistant.reset() }, label = { Text(if (i == 0) I18n.L("El de la app") else name) })
            }
        }
        Gap(10.dp)
        Text(I18n.L("Palabra de activación: «{0}». Ejemplos:", VoiceAssistant.wakeWord), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(VoiceAssistant.examples.joinToString(" · ") { "«${it}»" }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
        Gap(10.dp)
        when (val v = voice) {
            is VoiceAssistant.State.Downloading -> { Text(I18n.L("Descargando voz… {0} %", (v.progress * 100).toInt()), style = MaterialTheme.typography.bodySmall); Gap(6.dp); WavyProgress(v.progress) }
            else -> if (!hasModel) ExpressiveTextButton(I18n.L("Descargar la voz (~40 MB)"), Icons.Rounded.Download, {
                scope.launch { runCatching { VoiceAssistant.download(context) }; hasModel = VoiceAssistant.hasModel(context); VoiceAssistant.state.value = VoiceAssistant.State.Off }
            }, Modifier.fillMaxWidth(), primary = false, height = 48.dp)
            else Text(I18n.L("Voz descargada y lista"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
        }
    }
    SwitchItem(I18n.L("Escuchar siempre «{0}»", VoiceAssistant.wakeWord), I18n.L("También con la app cerrada o la pantalla apagada (verás una notificación). Gasta algo más de batería"), s.voiceAlways) { v ->
        Prefs.update { it.copy(voiceAlways = v) }
        if (v) dev.xito.player.features.VoiceService.start(context) else dev.xito.player.features.VoiceService.stop(context)
    }
    ChoiceItem(I18n.L("Sensibilidad"), I18n.L("Estricta: casi nunca se equivoca con la tele, pero tienes que hablar claro"), listOf(I18n.L("Estricta"), I18n.L("Normal"), I18n.L("Flexible")), s.voiceSensitivity) { v -> Prefs.update { it.copy(voiceSensitivity = v) } }
    SwitchItem(I18n.L("Ignorar el sonido del vídeo"), I18n.L("Resta del micrófono lo que suena por el altavoz para no confundir la serie con tu voz"), s.voiceEcho) { v -> Prefs.update { it.copy(voiceEcho = v) }; VoiceAssistant.reset() }
    SwitchItem(I18n.L("Bajar el volumen al hablar"), I18n.L("Al oír «{0}» baja el sonido un momento para entenderte mejor", VoiceAssistant.wakeWord), s.voiceDuck) { v -> Prefs.update { it.copy(voiceDuck = v) } }
    VoiceProfiles()
}

/** Voces registradas: el asistente obedece solo a quien esté en la lista. */
@Composable
private fun VoiceProfiles() {
    val s by Prefs.settings.collectAsState()
    val voices by VoiceAssistant.voices.collectAsState()
    var enrolling by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { VoiceAssistant.loadVoices() }
    GroupItem {
        Text(I18n.L("Voces registradas"), style = MaterialTheme.typography.titleSmall)
        Text(
            if (voices.isEmpty()) I18n.L("Registra tu voz (y la de quien quieras) para que solo os haga caso a vosotros, no a la tele")
            else I18n.L("Solo obedece a estas voces"),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Gap(8.dp)
        voices.forEach { v ->
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(34.dp).clip(remember { scallopShape(8, 0.08f) }).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
                    Text(v.name.take(1).uppercase(), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
                }
                Text(v.name, Modifier.weight(1f).padding(horizontal = 12.dp), style = MaterialTheme.typography.bodyLarge)
                androidx.compose.material3.IconButton({ VoiceAssistant.removeVoice(v.name) }) { Icon(Icons.Rounded.Delete, I18n.L("Borrar")) }
            }
        }
        ExpressiveTextButton(I18n.L("Añadir una voz"), Icons.Rounded.Add, { enrolling = true }, Modifier.fillMaxWidth(), primary = false, height = 48.dp)
    }
    if (voices.isNotEmpty()) SwitchItem(I18n.L("Solo las voces registradas"), I18n.L("Si lo apagas, obedece a cualquiera"), s.voiceOnlyMine) { v -> Prefs.update { it.copy(voiceOnlyMine = v) } }
    if (enrolling) EnrollDialog { enrolling = false }
}

/** Registro de una voz: se dicen unas cuantas órdenes y se guarda la huella media de esa voz. */
@Composable
private fun EnrollDialog(onClose: () -> Unit) {
    val context = LocalContext.current
    val phrases = remember { VoiceAssistant.enrollPhrases }
    var name by remember { mutableStateOf("") }
    var step by remember { mutableStateOf(-1) } // -1 nombre · 0..n-1 frases · n terminado
    val samples = remember { mutableStateListOf<FloatArray>() }
    var hint by remember { mutableStateOf<String?>(null) }
    val st by VoiceAssistant.state.collectAsState()
    val settings by Prefs.settings.collectAsState()
    // Mientras está abierto, el asistente escucha y entrega las frases aquí (no las ejecuta).
    if (step in phrases.indices) {
        DisposableEffect(Unit) {
            VoiceAssistant.enrollListener = { text, spk ->
                val want = phrases.getOrNull(step)?.lowercase()
                when {
                    spk == null -> hint = I18n.L("No te he oído bien. Dilo otra vez, un poco más largo")
                    want != null && text != want -> hint = I18n.L("He entendido «{0}». Prueba otra vez", text)
                    else -> { samples += spk; hint = null; step++ }
                }
            }
            VoiceAssistant.reset(); VoiceAssistant.acquire(context)
            onDispose { VoiceAssistant.enrollListener = null; VoiceAssistant.release(); VoiceAssistant.reset() }
        }
    }
    LaunchedEffect(step) { if (step == phrases.size && samples.isNotEmpty()) VoiceAssistant.addVoice(name.trim().ifBlank { I18n.L("Voz {0}", VoiceAssistant.voices.value.size + 1) }, samples.toList()) }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onClose,
        title = { Text(if (step >= phrases.size) I18n.L("¡Voz registrada!") else I18n.L("Registrar una voz")) },
        text = {
            Column {
                when {
                    !settings.voice -> Text(I18n.L("Primero activa las órdenes por voz."))
                    step < 0 -> {
                        Text(I18n.L("Escribe un nombre y luego di en voz alta las frases que aparezcan, con tu voz normal."))
                        Gap(10.dp)
                        androidx.compose.material3.OutlinedTextField(name, { name = it.take(24) }, singleLine = true, label = { Text(I18n.L("Nombre")) })
                    }
                    step < phrases.size -> {
                        Text(I18n.L("Frase {0} de {1}. Di:", step + 1, phrases.size), style = MaterialTheme.typography.bodyMedium)
                        Gap(8.dp)
                        Text("«${phrases[step]}»", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
                        Gap(10.dp)
                        androidx.compose.material3.LinearProgressIndicator({ step / phrases.size.toFloat() }, Modifier.fillMaxWidth())
                        Gap(8.dp)
                        Text(
                            hint ?: when (st) {
                                is VoiceAssistant.State.Downloading -> I18n.L("Descargando voz… {0} %", ((st as VoiceAssistant.State.Downloading).progress * 100).toInt())
                                VoiceAssistant.State.Loading -> I18n.L("Preparando…")
                                is VoiceAssistant.State.Failed -> (st as VoiceAssistant.State.Failed).reason
                                else -> I18n.L("Escuchando…")
                            },
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    else -> Text(I18n.L("A partir de ahora reconoceré a {0}. Puedes añadir más voces.", name.trim().ifBlank { I18n.L("esta voz") }))
                }
            }
        },
        confirmButton = {
            androidx.compose.material3.TextButton({
                when {
                    !settings.voice || step >= phrases.size -> onClose()
                    step < 0 -> { step = 0 }
                    else -> step++ // saltar esta frase
                }
            }) { Text(when { !settings.voice || step >= phrases.size -> I18n.L("Listo"); step < 0 -> I18n.L("Empezar"); else -> I18n.L("Saltar") }) }
        },
        dismissButton = { if (step < phrases.size) androidx.compose.material3.TextButton(onClose) { Text(I18n.L("Cancelar")) } },
    )
}

/** Ajustes del coche: cuándo se considera "coche", la marca de agua y qué pasa al subir. */
@Composable
private fun CarSettings(s: dev.xito.player.data.AppSettings) {
    val context = LocalContext.current
    val car by dev.xito.player.features.CarLink.car.collectAsState()
    var canId by remember { mutableStateOf(dev.xito.player.features.CarLink.canIdentify(context)) }
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> canId = ok; dev.xito.player.features.CarLink.evaluate() }
    GroupItem {
        Text(car?.let { I18n.L("Conectado a {0}", it.name) } ?: I18n.L("Ningún coche conectado ahora"), style = MaterialTheme.typography.titleSmall,
            color = if (car != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
        Text(I18n.L("Al conectarte al coche por Bluetooth, su pantalla recibe el título, el artista, el álbum, la duración y la carátula de lo que suena: canciones, vídeos, radio y TV en directo (con el programa de ahora)."),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    ChoiceItem(I18n.L("Reconocer el coche"), I18n.L("Si tu coche no aparece, elige «Cualquier Bluetooth»"),
        listOf(I18n.L("Automático"), I18n.L("Cualquier Bluetooth"), I18n.L("Apagado")), s.carMode) { v -> Prefs.update { it.copy(carMode = v) }; dev.xito.player.features.CarLink.evaluate() }
    if (!canId && s.carMode == 0) {
        GroupItem(onClick = { if (android.os.Build.VERSION.SDK_INT >= 31) perm.launch(android.Manifest.permission.BLUETOOTH_CONNECT) }) {
            Text(I18n.L("Reconocer mejor el coche"), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            Text(I18n.L("Permite ver si un aparato Bluetooth es un coche aunque su nombre no lo diga"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    SwitchItem(I18n.L("Logo en la carátula"), I18n.L("Un logo pequeño de ZeroPlayer en blanco, abajo a la derecha de la carátula que ve el coche"), s.carWatermark) { v -> Prefs.update { it.copy(carWatermark = v) } }
    SwitchItem(I18n.L("También vídeos"), I18n.L("El coche enseña lo que suena aunque sea un vídeo"), s.carVideoInfo) { v -> Prefs.update { it.copy(carVideoInfo = v) } }
    SwitchItem(I18n.L("Seguir al subir al coche"), I18n.L("Si lo dejaste en pausa, sigue sonando al conectarse"), s.carResume) { v -> Prefs.update { it.copy(carResume = v) } }
    GroupItem {
        Text(I18n.L("¿No sale la carátula?"), style = MaterialTheme.typography.titleSmall)
        Text(I18n.L("Algunos coches solo la piden con Bluetooth AVRCP 1.6. En Android: Opciones para desarrolladores → Versión AVRCP de Bluetooth → 1.6, y vuelve a conectar el coche."),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Control remoto web: encender, código QR, dirección y PIN. */
@Composable
private fun WebRemoteSettings() {
    val R = dev.xito.player.features.WebRemote
    val st by R.status.collectAsState()
    val context = LocalContext.current
    // Las direcciones cambian al cambiar de Wi-Fi o encender el punto de acceso: se vuelven a mirar cada pocos segundos.
    var addrs by remember { mutableStateOf(R.addresses()) }
    LaunchedEffect(st.running) { while (st.running) { addrs = R.addresses(); kotlinx.coroutines.delay(3000) } }
    var pick by rememberSaveable { mutableStateOf(0) }
    var named by rememberSaveable { mutableStateOf(false) }
    fun copy(text: String) {
        val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        cm.setPrimaryClip(android.content.ClipData.newPlainText("ZeroPlayer", text))
    }
    GroupItem {
        Text(I18n.L("Control remoto web"), style = MaterialTheme.typography.titleMedium)
        Text(I18n.L("Abre una página en otro dispositivo de tu Wi-Fi (tablet, ordenador, tele) para ver lo que suena, controlar la reproducción, elegir canciones de tu biblioteca y buscar en YouTube Music."),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    SwitchItem(I18n.L("Activar el control remoto"), I18n.L("Dentro de tu Wi-Fi o del punto de acceso del móvil, con PIN. Sigue funcionando con la app cerrada (verás una notificación)"), st.running) { v ->
        if (v) R.start(context) else R.stop()
    }
    st.error?.let { e -> GroupItem { Text(e, color = MaterialTheme.colorScheme.error) } }
    var autoOff by remember { mutableStateOf(R.autoOff) }
    SwitchItem(I18n.L("Apagar solo tras 10 minutos sin música"), I18n.L("Si no suena nada y nadie usa el mando durante 10 minutos, se apaga para ahorrar batería y datos"), autoOff) { v -> R.autoOff = v; autoOff = v }
    if (st.running) {
        GroupItem {
            if (addrs.isEmpty()) {
                Text(I18n.L("Conéctate a una red Wi-Fi o enciende el punto de acceso del móvil"), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.error)
            } else {
                val a = addrs[pick.coerceIn(0, addrs.lastIndex)]
                val link = if (named) a.named else a.url
                // Varias redes (Wi-Fi y punto de acceso): se elige por cuál entra el otro dispositivo.
                if (addrs.size > 1) {
                    ConnectedButtons(addrs.map { if (it.hotspot) I18n.L("Punto de acceso") else I18n.L("Wi-Fi") }, pick.coerceIn(0, addrs.lastIndex), { pick = it }, Modifier.fillMaxWidth())
                    Gap(12.dp)
                }
                Text(if (a.hotspot) I18n.L("El otro dispositivo (por ejemplo, el coche) debe estar conectado al punto de acceso de este móvil") else I18n.L("Escanea el código con la tablet o escribe la dirección en su navegador"),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Gap(14.dp)
                val qr = remember(link, st.pin) { qrBitmap("$link/?pin=${st.pin}") }
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(220.dp).clip(RoundedCornerShape(24.dp)).background(Color.White).padding(14.dp)) {
                        if (qr != null) androidx.compose.foundation.Image(qr, I18n.L("Código QR"), Modifier.fillMaxSize(), filterQuality = androidx.compose.ui.graphics.FilterQuality.None)
                    }
                }
                Gap(16.dp)
                Text(link, Modifier.fillMaxWidth(), style = if (named) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                Gap(6.dp)
                Text(I18n.L("PIN: {0}", st.pin.chunked(3).joinToString(" ")), Modifier.fillMaxWidth(), style = MaterialTheme.typography.headlineSmall, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                if (st.clients > 0) { Gap(6.dp); Text(I18n.L("Conectado desde {0} dispositivos", st.clients), Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
                Gap(14.dp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ExpressiveTextButton(I18n.L("Copiar dirección"), null, { copy(link) }, Modifier.weight(1f), primary = false)
                    ExpressiveTextButton(I18n.L("Cambiar PIN"), null, { R.resetPin() }, Modifier.weight(1f), primary = false)
                }
            }
        }
        if (addrs.isNotEmpty()) SwitchItem(I18n.L("Dirección para el coche"), I18n.L("Si el navegador del coche (Tesla) no abre la dirección con números, usa esta otra. Necesita internet en el móvil"), named) { named = it }
        GroupItem {
            Text(I18n.L("Consejo"), style = MaterialTheme.typography.titleSmall)
            Text(I18n.L("En la tablet, añade la página a la pantalla de inicio para abrirla como una app. Si cambias el PIN, los dispositivos conectados tendrán que volver a escribirlo."),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Gap(8.dp)
            Text(I18n.L("En un Tesla: Wi-Fi › tu punto de acceso › activa «Permanecer conectado en Drive»; si no, el coche se desconecta al arrancar."),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    // Por internet: para navegadores que no están en la misma red o no abren direcciones locales (el del coche).
    Gap(8.dp)
    SwitchItem(I18n.L("Desde internet (coche, otra red)"), I18n.L("Abre {0} en cualquier navegador, también el del Tesla, y escribe el código. Pasa por internet: gasta pocos datos y no se guarda nada", "zeroplayer.pages.dev/web-player"), st.cloud) { v ->
        if (v) R.startCloud(context) else R.stopCloud()
    }
    if (st.cloud) GroupItem {
        val code = st.cloudCode
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(10.dp).clip(CircleShape).background(if (st.cloudOnline) Color(0xFF19C37D) else MaterialTheme.colorScheme.error))
            Text(when { !st.cloudOnline -> I18n.L("Conectando…"); st.cloudViewer -> I18n.L("Conectado · alguien está usando el mando"); else -> I18n.L("Conectado · esperando") },
                Modifier.padding(start = 8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (code != null) {
            Gap(14.dp)
            val qr = remember(code) { qrBitmap(R.RELAY_PAGE + "?code=" + code) }
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Box(Modifier.size(200.dp).clip(RoundedCornerShape(24.dp)).background(Color.White).padding(14.dp)) {
                    if (qr != null) androidx.compose.foundation.Image(qr, I18n.L("Código QR"), Modifier.fillMaxSize(), filterQuality = androidx.compose.ui.graphics.FilterQuality.None)
                }
            }
            Gap(14.dp)
            Text("zeroplayer.pages.dev/web-player", Modifier.fillMaxWidth(), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            Text(code.chunked(3).joinToString(" "), Modifier.fillMaxWidth(), style = MaterialTheme.typography.displaySmall, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            Gap(12.dp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ExpressiveTextButton(I18n.L("Copiar enlace"), null, { copy(R.RELAY_PAGE + "?code=" + code) }, Modifier.weight(1f), primary = false)
                ExpressiveTextButton(I18n.L("Cambiar código"), null, { R.newCloudCode() }, Modifier.weight(1f), primary = false)
            }
        }
    }
    if (st.cloud) {
        var wake by remember { mutableStateOf(R.allowWake) }
        // Navegadores emparejados: se ven y se pueden quitar.
        var devs by remember { mutableStateOf<List<dev.xito.player.features.WebRemote.Device>?>(null) }
        var reload by remember { mutableStateOf(0) }
        LaunchedEffect(reload, st.cloudOnline) { devs = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { R.devices() } }
        GroupItem {
            Text(I18n.L("Navegadores conectados"), style = MaterialTheme.typography.titleSmall)
            val list = devs
            when {
                list == null -> Text(I18n.L("Cargando…"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                list.isEmpty() -> Text(I18n.L("Ninguno todavía"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                else -> {
                    val fmt = remember { java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT) }
                    list.forEach { d ->
                        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(d.name.ifBlank { I18n.L("Navegador") }, style = MaterialTheme.typography.bodyMedium)
                                Text(I18n.L("Usado: {0}", fmt.format(java.util.Date((if (d.used > 0) d.used else d.created) * 1000))), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            val scope = rememberCoroutineScope()
                            ExpressiveTextButton(I18n.L("Quitar"), null, { scope.launch(kotlinx.coroutines.Dispatchers.IO) { R.revoke(d.id); reload++ } }, primary = false)
                        }
                    }
                    if (list.size > 1) {
                        val scope = rememberCoroutineScope()
                        Gap(8.dp)
                        ExpressiveTextButton(I18n.L("Quitar todos"), null, { scope.launch(kotlinx.coroutines.Dispatchers.IO) { R.revoke("all"); reload++ } }, Modifier.fillMaxWidth(), primary = false)
                    }
                }
            }
        }
        SwitchItem(I18n.L("Encender desde la web"), I18n.L("Si apagas el mando o Android lo cierra, el navegador emparejado puede pedir que se encienda (el móvil lo mira cada 15 minutos)"), wake) { v -> R.allowWake = v; wake = v }
        // Sin esto, muchos móviles cierran el mando al rato con la pantalla apagada.
        val pm = context.getSystemService(android.content.Context.POWER_SERVICE) as android.os.PowerManager
        var exempt by remember { mutableStateOf(pm.isIgnoringBatteryOptimizations(context.packageName)) }
        androidx.lifecycle.compose.LifecycleResumeEffect(Unit) { exempt = pm.isIgnoringBatteryOptimizations(context.packageName); onPauseOrDispose { } }
        if (!exempt) GroupItem {
            Text(I18n.L("Que no se apague solo"), style = MaterialTheme.typography.titleSmall)
            Text(I18n.L("Permite que ZeroPlayer funcione sin restricciones de batería para que el mando siga encendido con la pantalla apagada."),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Gap(10.dp)
            ExpressiveTextButton(I18n.L("Permitir"), null, {
                runCatching {
                    @android.annotation.SuppressLint("BatteryLife")
                    val i = android.content.Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, android.net.Uri.parse("package:" + context.packageName))
                    context.startActivity(i)
                }
            }, Modifier.fillMaxWidth())
        }
    }
}

/** Código QR en blanco y negro (cada módulo, un píxel; se amplía sin suavizar). */
internal fun qrBitmap(text: String): androidx.compose.ui.graphics.ImageBitmap? = runCatching {
    val m = com.google.zxing.qrcode.QRCodeWriter().encode(text, com.google.zxing.BarcodeFormat.QR_CODE, 0, 0, mapOf(com.google.zxing.EncodeHintType.MARGIN to 0))
    val bmp = android.graphics.Bitmap.createBitmap(m.width, m.height, android.graphics.Bitmap.Config.ARGB_8888)
    for (y in 0 until m.height) for (x in 0 until m.width) bmp.setPixel(x, y, if (m.get(x, y)) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
    bmp.asImageBitmap()
}.getOrNull()

/** Funciones ocultas: estado de Discord con tu cuenta (como la integración de Echo Music). */
@Composable
private fun HiddenSettings() {
    val D = dev.xito.player.features.DiscordPresence
    val status by D.status.collectAsState()
    val profile by D.profile.collectAsState()
    var cfg by remember { mutableStateOf(D.config()) }
    var signed by remember { mutableStateOf(D.token != null) }
    var login by remember { mutableStateOf(false) }
    var tokenLogin by remember { mutableStateOf(false) }
    var accepted by remember { mutableStateOf(Prefs.getString("rpcWarned") == "1") }
    fun set(k: String, v: String) { D.set(k, v); cfg = D.config() }
    val textModes = listOf(I18n.L("Título de la canción"), I18n.L("Nombre del artista"), I18n.L("Álbum"), I18n.L("Nombre de la app"), I18n.L("Personalizado"))
    if (!accepted) {
        GroupItem {
            Text(I18n.L("Estado de Discord"), style = MaterialTheme.typography.titleMedium)
            Text(I18n.L("Enseña en tu perfil de Discord lo que escuchas en ZeroPlayer (también YouTube Music), con el tiempo que queda."),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        GroupItem {
            Text(I18n.L("Antes de seguir"), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.error)
            Text(I18n.L("Para esto ZeroPlayer usa la sesión de tu cuenta de Discord, como Echo Music o Kizzy. Discord no lo permite oficialmente y, aunque es raro, podría suspender la cuenta. La sesión se guarda solo en este móvil y solo se usa para el estado."),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Gap(10.dp)
            ExpressiveTextButton(I18n.L("Entendido, continuar"), null, { Prefs.putString("rpcWarned", "1"); accepted = true }, Modifier.fillMaxWidth())
        }
        return
    }
    if (!signed) {
        GroupItem {
            Text(I18n.L("Integración con Discord"), style = MaterialTheme.typography.titleMedium)
            Text(I18n.L("Enseña en tu perfil de Discord lo que escuchas en ZeroPlayer (también YouTube Music), con el tiempo que queda."),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Gap(12.dp)
            ExpressiveTextButton(I18n.L("Entrar con Discord"), Icons.AutoMirrored.Rounded.KeyboardArrowRight, { login = true }, Modifier.fillMaxWidth())
            Gap(6.dp)
            ExpressiveTextButton(I18n.L("Entrar con un token"), null, { tokenLogin = true }, Modifier.fillMaxWidth(), primary = false)
        }
    } else {
        // Perfil: foto, nombre y @usuario.
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(84.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Person, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                profile?.avatar?.let { coil3.compose.AsyncImage(it, null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop) }
            }
            Column(Modifier.weight(1f).padding(start = 18.dp)) {
                Text(profile?.name ?: I18n.L("Cuenta conectada"), style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                profile?.username?.takeIf { it.isNotBlank() }?.let { Text("@$it", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                if (status.isNotBlank()) Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
        }
        Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).height(64.dp).clip(RoundedCornerShape(32.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("RPC", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                androidx.compose.material3.Switch(cfg.enabled, { v -> set("rpcOn", if (v) "1" else "0") })
            }
            androidx.compose.material3.OutlinedButton({ D.signOut(); signed = false }, Modifier.weight(1f).height(64.dp)) { Text(I18n.L("Cerrar sesión")) }
        }

        DiscordLabel(I18n.L("Opciones"))
        GroupItem {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Refresh, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                    Text(I18n.L("Actualizar"), style = MaterialTheme.typography.titleSmall)
                    Text(I18n.L("Vuelve a mandar tu estado a Discord"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                androidx.compose.material3.OutlinedButton({ D.refresh() }) { Text(I18n.L("Actualizar")) }
            }
        }

        DiscordLabel(I18n.L("Ajustes de conexión"))
        val statuses = listOf("online", "idle", "dnd", "invisible")
        PickItem(Icons.Rounded.Circle, I18n.L("Estado de actividad"), listOf(I18n.L("En línea"), I18n.L("Ausente"), I18n.L("No molestar"), I18n.L("Invisible")), statuses.indexOf(cfg.status).coerceAtLeast(0)) { set("rpcStatus", statuses[it]) }
        PickItem(Icons.Rounded.Devices, I18n.L("Plataforma"), listOf("Android", I18n.L("Escritorio"), "Web", "iOS"), cfg.platform, I18n.L("El icono con el que sales conectado en Discord")) { set("rpcPlatform", it.toString()) }

        DiscordLabel(I18n.L("Contenido de la actividad"))
        PickItem(Icons.Rounded.Edit, I18n.L("Nombre de la actividad"), textModes, cfg.nameMode, I18n.L("«Escuchando a …»")) { set("rpcNameMode", it.toString()) }
        if (cfg.nameMode == 4) HiddenField(I18n.L("Nombre ({title}, {artist}, {album}, {app})"), cfg.nameText) { set("rpcName", it.take(60)) }
        PickItem(Icons.Rounded.Edit, I18n.L("Detalles"), textModes, cfg.detailsMode, I18n.L("Primera línea")) { set("rpcDetailsMode", it.toString()) }
        if (cfg.detailsMode == 4) HiddenField(I18n.L("Detalles ({title}, {artist}, {album}, {app})"), cfg.detailsText) { set("rpcDetails", it.take(120)) }
        PickItem(Icons.Rounded.Edit, I18n.L("Estado"), textModes, cfg.stateMode, I18n.L("Segunda línea")) { set("rpcStateMode", it.toString()) }
        if (cfg.stateMode == 4) HiddenField(I18n.L("Estado ({title}, {artist}, {album}, {app})"), cfg.stateText) { set("rpcState", it.take(120)) }
        SwitchItem("Mostrar en pausa", "Sigue saliendo cuando la música está en pausa", cfg.showPaused) { v -> set("rpcPaused", if (v) "1" else "0") }
        val types = listOf(2, 0, 3, 5)
        PickItem(Icons.Rounded.SportsEsports, I18n.L("Tipo de actividad"), listOf(I18n.L("Escuchando"), I18n.L("Jugando"), I18n.L("Viendo"), I18n.L("Compitiendo")), types.indexOf(cfg.type).coerceAtLeast(0)) { set("rpcType", types[it].toString()) }
        SwitchItem("Con YouTube Music, el nombre de la app es «YouTube Music»", "Para el «Nombre de la app» y {app}", cfg.ytmName) { v -> set("rpcYtm", if (v) "1" else "0") }
        SwitchItem("También vídeos", "Saldrá «Viendo …» con los vídeos", cfg.videos) { v -> set("rpcVideos", if (v) "1" else "0") }

        DiscordLabel(I18n.L("Opciones de imagen"))
        PickItem(Icons.Rounded.Image, I18n.L("Imagen grande"), listOf(I18n.L("Carátula"), I18n.L("Logo de ZeroPlayer"), I18n.L("No mostrar")), cfg.large) { set("rpcLarge", it.toString()) }
        PickItem(Icons.Rounded.Image, I18n.L("Imagen pequeña"), listOf(I18n.L("No mostrar"), I18n.L("Logo de ZeroPlayer"), I18n.L("Reproduciendo o en pausa"), I18n.L("Carátula")), cfg.small) { set("rpcSmall", it.toString()) }

        DiscordLabel(I18n.L("Botones"))
        SwitchItem("Botón de la canción", "«Escuchar en YouTube Music» (o «Ver en YouTube») con las canciones de internet", cfg.btnSong) { v -> set("rpcBtnSong", if (v) "1" else "0") }
        SwitchItem("Botón de ZeroPlayer", "«Ir a ZeroPlayer», con la web de la app", cfg.btnApp) { v -> set("rpcBtnApp", if (v) "1" else "0") }

        DiscordLabel(I18n.L("Aplicación de Discord"))
        HiddenField(I18n.L("Application ID"), cfg.appId) { set("rpcAppId", it.filter { c -> c.isDigit() }.take(25)) }
        GroupItem {
            Text(if (cfg.appId.isBlank()) I18n.L("Sin Application ID, Discord no enseña imágenes ni botones (los textos y el tiempo sí). Crea una app gratis en discord.com/developers → New Application y copia su Application ID aquí.")
                 else I18n.L("Las imágenes y los botones van con esta aplicación de Discord."),
                style = MaterialTheme.typography.bodySmall, color = if (cfg.appId.isBlank()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
        }

        Text(I18n.L("Vista previa"), Modifier.padding(start = 8.dp, top = 22.dp, bottom = 10.dp), style = MaterialTheme.typography.headlineSmall)
        DiscordPreviewCard(cfg.appId.isNotBlank())
    }
    Gap(12.dp)
    GroupItem(onClick = { Prefs.putString("hidden", "0") }) {
        Text(I18n.L("Esconder las funciones ocultas"), style = MaterialTheme.typography.titleSmall)
        Text(I18n.L("Vuelve a tocar 7 veces la versión para verlas"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    val onToken: (String) -> Unit = { D.signIn(it); signed = true; login = false; tokenLogin = false; set("rpcOn", "1") }
    // Entrar con Discord: pantalla propia dentro de la app con la web de Discord.
    val context = androidx.compose.ui.platform.LocalContext.current
    val loginLauncher = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) { r ->
        login = false
        r.data?.getStringExtra(dev.xito.player.DiscordLoginActivity.EXTRA_TOKEN)?.takeIf { it.length > 20 }?.let(onToken)
    }
    LaunchedEffect(login) { if (login) loginLauncher.launch(android.content.Intent(context, dev.xito.player.DiscordLoginActivity::class.java)) }
    if (tokenLogin) DiscordTokenDialog(onToken = onToken) { tokenLogin = false }
}

@Composable
private fun DiscordLabel(text: String) {
    Text(text.uppercase(), Modifier.padding(start = 10.dp, top = 18.dp, bottom = 8.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Fila con el valor elegido; al tocarla se abre la lista de opciones. */
@Composable
private fun PickItem(icon: ImageVector, title: String, options: List<String>, selected: Int, text: String? = null, onSelect: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    GroupItem(onClick = { open = true }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Column(Modifier.weight(1f).padding(start = 14.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(options.getOrElse(selected) { options.first() }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                if (text != null) Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    if (open) androidx.compose.material3.AlertDialog(
        onDismissRequest = { open = false },
        title = { Text(title) },
        text = {
            Column {
                options.forEachIndexed { i, o ->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { onSelect(i); open = false }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.material3.RadioButton(i == selected, { onSelect(i); open = false })
                        Text(o, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = { androidx.compose.material3.TextButton({ open = false }) { Text(I18n.L("Cerrar")) } },
    )
}

/** Cómo te verán en Discord ahora mismo. */
@Composable
private fun DiscordPreviewCard(hasApp: Boolean) {
    val p by dev.xito.player.features.DiscordPresence.preview.collectAsState()
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(18.dp)) {
        val x = p
        if (x == null) {
            Text(I18n.L("Ahora no sale nada: pon una canción (o activa «Mostrar en pausa» o «También vídeos»)."), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            return@Column
        }
        Text(if (x.details != x.name) x.typeLabel + " · " + x.name else x.typeLabel, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Gap(12.dp)
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (hasApp && x.largeImage != null) Box(Modifier.size(96.dp)) {
                Artwork(x.largeImage, Modifier.fillMaxSize(), RoundedCornerShape(14.dp))
                if (x.smallImage != null) Box(Modifier.align(Alignment.BottomEnd).offset(6.dp, 6.dp).size(32.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainer).padding(3.dp)) {
                    coil3.compose.AsyncImage(x.smallImage, null, Modifier.fillMaxSize().clip(CircleShape), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                }
            }
            Column(Modifier.weight(1f).padding(start = if (hasApp && x.largeImage != null) 16.dp else 0.dp)) {
                x.details?.let { Text(it, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                x.state?.let { Text(it, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                if (x.start != null && x.end != null) {
                    var now by remember { mutableStateOf(System.currentTimeMillis()) }
                    LaunchedEffect(x) { while (true) { now = System.currentTimeMillis(); kotlinx.coroutines.delay(1000) } }
                    val total = (x.end - x.start).coerceAtLeast(1)
                    val done = (now - x.start).coerceIn(0, total)
                    Gap(8.dp)
                    androidx.compose.material3.LinearProgressIndicator({ done / total.toFloat() }, Modifier.fillMaxWidth().height(4.dp).clip(CircleShape))
                    Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                        Text(formatTime(done), Modifier.weight(1f), style = MaterialTheme.typography.labelSmall)
                        Text(formatTime(total), style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
        if (hasApp) x.buttons.forEach { b ->
            Gap(10.dp)
            Box(Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.secondaryContainer), contentAlignment = Alignment.Center) {
                Text(b, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
            }
        }
    }
}

private fun formatTime(ms: Long): String { val s = ms / 1000; return "%d:%02d".format(s / 60, s % 60) }

@Composable
private fun HiddenField(label: String, value: String, onChange: (String) -> Unit) {
    var text by remember(label) { mutableStateOf(value) }
    OutlinedTextField(text, { text = it; onChange(it) }, Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), label = { Text(label) }, singleLine = true, shape = RoundedCornerShape(18.dp))
}

/** Pegar un token de Discord a mano (como en Echo Music). */
@Composable
private fun DiscordTokenDialog(onToken: (String) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf("") }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(I18n.L("Entrar con un token")) },
        text = {
            Column {
                Text(I18n.L("No lo compartas con nadie: quien lo tenga puede entrar en tu cuenta."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                Gap(10.dp)
                OutlinedTextField(text, { text = it.trim() }, Modifier.fillMaxWidth(), label = { Text("Token") }, singleLine = true,
                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(), shape = RoundedCornerShape(18.dp))
            }
        },
        confirmButton = { androidx.compose.material3.TextButton({ onToken(text.removeSurrounding("\"")) }, enabled = text.length > 20) { Text(I18n.L("Entrar")) } },
        dismissButton = { androidx.compose.material3.TextButton(onDismiss) { Text(I18n.L("Cancelar")) } },
    )
}


/** Elegir el icono de la app en el inicio (Clásico, Mar, Neón…). */
@Composable
private fun AppIconPicker() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var cur by remember { mutableStateOf(dev.xito.player.data.AppIcons.current(ctx)) }
    GroupItem(modifier = Modifier.settingFocus("Icono de la app")) {
        Text(I18n.L("Icono de la app"), style = MaterialTheme.typography.titleSmall)
        Text(I18n.L("Cambia el icono de ZeroPlayer en la pantalla de inicio"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Gap(12.dp)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            dev.xito.player.data.AppIcons.all.forEach { v ->
                val sel = v.id == cur
                val img = remember(v.id) {
                    runCatching { androidx.core.content.ContextCompat.getDrawable(ctx, v.icon)?.let { d ->
                        val b = android.graphics.Bitmap.createBitmap(168, 168, android.graphics.Bitmap.Config.ARGB_8888)
                        val c = android.graphics.Canvas(b); d.setBounds(0, 0, 168, 168); d.draw(c); b.asImageBitmap()
                    } }.getOrNull()
                }
                val ring by androidx.compose.animation.animateColorAsState(if (sel) MaterialTheme.colorScheme.primary else Color.Transparent, label = "iconRing")
                Column(Modifier.width(72.dp).clip(RoundedCornerShape(18.dp)).clickable {
                    if (!sel && dev.xito.player.data.AppIcons.set(ctx, v.id)) {
                        cur = v.id
                        android.widget.Toast.makeText(ctx, I18n.L("Listo: el icono cambiará en unos segundos"), android.widget.Toast.LENGTH_SHORT).show()
                    }
                }.padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(62.dp).border(3.dp, ring, CircleShape).padding(5.dp), contentAlignment = Alignment.Center) {
                        img?.let { androidx.compose.foundation.Image(it, v.name, Modifier.fillMaxSize().clip(CircleShape)) }
                    }
                    Text(I18n.L(v.name), Modifier.padding(top = 4.dp), style = MaterialTheme.typography.labelMedium, maxLines = 1,
                        color = if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                }
            }
        }
    }
}
